package pl.filip.basescanner.core;

import java.util.*;

/** Laczy sasiednie chunki z poszlakami w obiekty i je ocenia. */
public final class Detector {
    private static final int MAX_RADIUS = 3;
    private static final int MIN_CONFIDENCE = 15;
    private static final int NOT_BUILT_CAP = 35;
    /** Po tylu skanach (ok. 5 s kazdy) mozna cos powiedziec o dzialaniu. */
    private static final int MIN_OBSERVATIONS = 6;
    /** Po tylu skanach bez zmian uznajemy, ze nic nie pracuje. */
    private static final int IDLE_OBSERVATIONS = 24;
    /** Bloki, ktorych znikniecie oznacza zniszczenia. */
    private static final List<String> IMPORTANT = List.of("chest", "trapped_chest", "barrel", "*shulker_box",
            "hopper", "piston", "sticky_piston", "observer", "dispenser", "*_bed", "furnace", "composter",
            "cauldron", "lava_cauldron", "water_cauldron", "creaking_heart");
    private static final List<String> PLAYER_ONLY = List.of("*shulker_box", "ender_chest", "beacon", "enchanting_table");

    public static List<Finding> detect(Collection<ChunkData> chunks, List<Signature> signatures, String dimension) {
        List<Finding> out = new ArrayList<>();
        for (Signature sig : signatures) {
            if (sig.dimension == null || sig.dimension.equals(dimension)) detectOne(chunks, sig, out);
        }
        out.sort(Comparator.comparingInt(Finding::spotScore).reversed());
        return out;
    }

    private static int evidence(ChunkData c, Signature s) {
        int n = 0;
        for (Signature.Require r : s.requires) n += Math.max(count(c, r.ids(), false), count(c, r.ids(), true));
        for (Signature.Signal sig : s.signals) {
            // pospolite bloki (ziemia, szklo) same nie tworza obiektu
            if (sig.entity()) n += 10 * Math.max(entities(c, sig.ids(), false), entities(c, sig.ids(), true));
        }
        return n;
    }

    private static void detectOne(Collection<ChunkData> chunks, Signature sig, List<Finding> out) {
        Map<Long, ChunkData> pool = new HashMap<>();
        List<ChunkData> seeds = new ArrayList<>();
        for (ChunkData c : chunks) {
            if (evidence(c, sig) > 0) { pool.put(ChunkData.key(c.cx, c.cz), c); seeds.add(c); }
        }
        if (seeds.isEmpty()) return;
        Map<ChunkData, Integer> strength = new IdentityHashMap<>();
        for (ChunkData c : seeds) strength.put(c, evidence(c, sig));
        seeds.sort(Comparator.comparingInt((ChunkData c) -> strength.get(c)).reversed()
                .thenComparingInt(c -> c.cx).thenComparingInt(c -> c.cz));
        for (ChunkData seed : seeds) {
            if (!pool.containsKey(ChunkData.key(seed.cx, seed.cz))) continue;
            List<ChunkData> cluster = new ArrayList<>();
            Deque<ChunkData> queue = new ArrayDeque<>();
            queue.add(pool.remove(ChunkData.key(seed.cx, seed.cz)));
            while (!queue.isEmpty()) {
                ChunkData c = queue.poll();
                cluster.add(c);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    int nx = c.cx + dx, nz = c.cz + dz;
                    if (Math.abs(nx - seed.cx) > MAX_RADIUS || Math.abs(nz - seed.cz) > MAX_RADIUS) continue;
                    ChunkData n = pool.remove(ChunkData.key(nx, nz));
                    if (n != null) queue.add(n);
                }
            }
            Finding f = score(cluster, sig);
            if (f != null) out.add(f);
        }
    }

    private static int count(ChunkData c, List<String> ids, boolean peak) {
        int n = 0;
        for (String id : ids) {
            if (id.startsWith("@")) n += (peak ? c.peakEntities : c.entities).getOrDefault(id.substring(1), 0);
        }
        if (peak) {
            for (var e : c.peak.entrySet()) if (Signature.matches(ids, e.getKey())) n += e.getValue();
        } else {
            for (var e : c.blocks.entrySet()) if (Signature.matches(ids, e.getKey())) n += e.getValue().count;
        }
        return n;
    }

    private static int entities(ChunkData c, List<String> ids, boolean peak) {
        int n = 0;
        for (var e : (peak ? c.peakEntities : c.entities).entrySet()) {
            if (Signature.matches(ids, e.getKey())) n += e.getValue();
        }
        return n;
    }

    private static int total(List<ChunkData> cluster, List<String> ids, boolean peak) {
        int n = 0;
        for (ChunkData c : cluster) n += count(c, ids, peak);
        return n;
    }

    /** Punktacja na stanie obecnym albo najlepszym kiedykolwiek widzianym; -1 = brak obiektu. */
    private static int points(List<ChunkData> cluster, Signature sig, boolean peak, List<String> reasons) {
        for (Signature.Require r : sig.requires) if (total(cluster, r.ids(), peak) < r.min()) return -1;

        double score = 0;
        for (Signature.Signal s : sig.signals) {
            int n = 0;
            for (ChunkData c : cluster) n += s.entity() ? entities(c, s.ids(), peak) : count(c, s.ids(), peak);
            if (n < s.min()) continue;
            // sam prog daje 40% wagi, "pelne" daje 100%
            double frac = s.full() <= s.min() ? 1 : Math.min(1, (n - s.min()) / (double) (s.full() - s.min()));
            int pts = (int) Math.round(s.weight() * (0.4 + 0.6 * frac));
            score += pts;
            reasons.add("+" + pts + "  " + label(s.ids()) + ": " + n);
        }
        // skrzynie gracza w wiosce albo mineshafcie nadal sie licza
        boolean player = total(cluster, PLAYER_ONLY, peak) > 0;
        for (Signature.Rule p : sig.penalties) {
            if (total(cluster, p.ids(), peak) >= p.min()) {
                int value = player ? p.value() / 2 : p.value();
                score -= value;
                reasons.add("-" + value + "  naturalna struktura? (" + label(p.ids()) + ")");
            }
        }
        if (!sig.built.isEmpty() && total(cluster, sig.built, peak) == 0 && score > NOT_BUILT_CAP) {
            score = NOT_BUILT_CAP;
            reasons.add("limit " + NOT_BUILT_CAP + "%: brak śladów budowania");
        }
        return (int) Math.max(0, Math.min(99, Math.round(score)));
    }

    /** Lista tego, co zniknelo lub swiadczy o zniszczeniu; pusta = brak oznak. */
    private static List<String> damage(List<ChunkData> cluster, Signature sig) {
        List<String> out = new ArrayList<>();
        Map<String, Integer> lost = new TreeMap<>();
        int before = 0, gone = 0;
        Set<String> ids = new HashSet<>();
        for (ChunkData c : cluster) ids.addAll(c.peak.keySet());
        for (String id : ids) {
            if (!Signature.matches(IMPORTANT, id) || !sig.usesBlock(id)) continue;
            int max = total(cluster, List.of(id), true), now = total(cluster, List.of(id), false);
            before += max;
            if (max > now) { gone += max - now; lost.put(id, max - now); }
        }
        if (before >= 5 && gone >= 3 && gone * 10 >= before * 4) {
            lost.forEach((id, n) -> out.add("zniknęło: " + n + "x " + id));
        }
        for (String mob : sig.residents) {
            if (total(cluster, List.of("@" + mob), true) >= 2 && total(cluster, List.of("@" + mob), false) == 0) {
                out.add("zniknęły moby: " + mob);
            }
        }
        if (sig.grief != null) {
            int n = total(cluster, sig.grief.ids(), false);
            if (n >= sig.grief.min()) out.add("ślady zniszczeń (ogień/TNT): " + n);
        }
        return out;
    }

    static Finding score(List<ChunkData> cluster, Signature sig) {
        List<String> reasons = new ArrayList<>();
        int confidence = points(cluster, sig, false, reasons);
        List<String> damage = sig.structure ? List.of() : damage(cluster, sig);
        if (confidence < MIN_CONFIDENCE) {
            // obiekt mogl zostac rozwalony: sprawdzamy, czym byl wczesniej
            if (damage.isEmpty()) return null;
            reasons.clear();
            confidence = points(cluster, sig, true, reasons);
            if (confidence < MIN_CONFIDENCE) return null;
            reasons.add(0, "ocena sprzed zniszczeń:");
        }

        // pozycja: srodek blokow wymaganych / budowanych
        long sx = 0, sy = 0, sz = 0, n = 0;
        for (ChunkData c : cluster) {
            for (var e : c.blocks.entrySet()) {
                boolean key = sig.requires.stream().anyMatch(r -> Signature.matches(r.ids(), e.getKey()))
                        || Signature.matches(sig.built, e.getKey());
                if (!key) continue;
                ChunkData.Stat s = e.getValue();
                sx += s.sumX; sy += s.sumY; sz += s.sumZ; n += s.count;
            }
        }
        ChunkData first = cluster.get(0);
        int x = n > 0 ? (int) Math.floorDiv(sx, n) : first.cx * 16 + 8;
        int y = n > 0 ? (int) Math.floorDiv(sy, n) : 64;
        int z = n > 0 ? (int) Math.floorDiv(sz, n) : first.cz * 16 + 8;

        int activity = -1;
        Finding.Status status = Finding.Status.UNKNOWN;
        if (!sig.structure) {
            activity = activity(cluster, sig, reasons);
            int observations = cluster.stream().mapToInt(c -> c.observations).max().orElse(0);
            if (!damage.isEmpty()) status = Finding.Status.BROKEN;
            else if (activity >= 20) status = Finding.Status.ACTIVE;
            else if (activity == 0 && observations >= IDLE_OBSERVATIONS) status = Finding.Status.IDLE;
            reasons.addAll(0, damage);
        }

        Map<String, Integer> counts = new TreeMap<>();
        for (ChunkData c : cluster) {
            c.blocks.forEach((id, s) -> counts.merge(id, s.count, Integer::sum));
            c.entities.forEach((id, v) -> counts.merge("@" + id, v, Integer::sum));
        }
        int spot = confidence * 10 + Math.max(0, activity) * 3
                + Math.min(300, total(cluster, List.of("*shulker_box"), false) * 20
                + total(cluster, List.of("chest", "barrel", "beacon"), false) * 3)
                - (status == Finding.Status.BROKEN ? 300 : 0);
        return new Finding(sig, x, y, z, confidence, activity, status, reasons, spot, counts);
    }

    private static int activity(List<ChunkData> cluster, Signature sig, List<String> reasons) {
        int observations = 0, changes = 0;
        Set<String> changed = new TreeSet<>();
        for (ChunkData c : cluster) {
            observations = Math.max(observations, c.observations);
            for (var e : c.changes.entrySet()) {
                if (Signature.matches(sig.active, e.getKey())) { changes += e.getValue(); changed.add(e.getKey()); }
            }
        }
        if (changes == 0 && observations < MIN_OBSERVATIONS) return -1;
        int result = Math.min(80, changes * 12);
        if (!changed.isEmpty()) reasons.add("działa: zmieniają się " + String.join(", ", changed));
        int items = 0;
        for (ChunkData c : cluster) items += c.entities.getOrDefault("item", 0);
        if (items > 0 && changes > 0) {
            result += Math.min(19, items * 2);
            reasons.add("działa: leżące itemy: " + items);
        }
        if (result == 0) reasons.add("brak zaobserwowanej pracy");
        return Math.min(99, result);
    }

    private static String label(List<String> ids) {
        String first = ids.get(0);
        first = switch (first) {
            case "~hopper_under_crop" -> "hoppery pod uprawą";
            case "~hopper_storage" -> "hoppery do skrzyń";
            case "~observer_piston" -> "tłoki z observerami";
            case "~piston_plant" -> "tłoki przy roślinach";
            case "~drip_source" -> "dripstone z płynem nad";
            case "~drip_cauldron" -> "dripstone nad kotłem";
            case "~heart_row" -> "creaking hearty w rzędach";
            default -> first.replace("*_", "").replace("*", "");
        };
        return ids.size() > 1 ? first + " itp." : first;
    }
}
