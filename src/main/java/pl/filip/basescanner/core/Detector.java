package pl.filip.basescanner.core;

import java.util.*;

/** Laczy sasiednie chunki z poszlakami w obiekty i je ocenia. */
public final class Detector {
    /** Bazy: rdzenie laczymy przez max 2 puste chunki, klaster do 8 chunkow od srodka. */
    private static final int BASE_LINK = 3, BASE_RADIUS = 8;
    /** Farmy: tylko sasiadujace chunki. */
    private static final int FARM_LINK = 1, FARM_RADIUS = 2, STRUCTURE_RADIUS = 3;
    /** Od takiej wagi kotwic chunk jest "rdzeniem" bazy. */
    private static final int CORE_WEIGHT = 4;
    private static final int GAP_PENALTY = 3, MAX_GAP_PENALTY = 9;
    /** Zmiany starsze niz to nie swiadcza o dzialaniu. */
    private static final long FRESH_MILLIS = 15 * 60_000;
    /** Bloki wyposazenia liczone przy ocenie zalania. */
    private static final List<String> LIVING = List.of("chest", "trapped_chest", "barrel", "*shulker_box",
            "ender_chest", "*_bed", "crafting_table", "furnace", "blast_furnace", "smoker", "enchanting_table",
            "brewing_stand", "anvil", "*_anvil");
    private static final int MIN_CONFIDENCE = 15;
    private static final int NOT_BUILT_CAP = 35;
    /** Po tylu skanach (ok. 5 s kazdy) mozna cos powiedziec o dzialaniu. */
    private static final int MIN_OBSERVATIONS = 6;
    /** Po tylu skanach bez zmian uznajemy, ze nic nie pracuje. */
    private static final int DORMANT_OBSERVATIONS = 24;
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
        // jedna budowla = jedna farma: dripstone w farmie froglightow to tylko jej czesc
        List<Finding> all = List.copyOf(out);
        out.removeIf(f -> all.stream().anyMatch(o -> f.signature().yieldsTo.contains(o.signature().key)
                && Math.hypot(o.x() - f.x(), o.z() - f.z()) < 48 && Math.abs(o.y() - f.y()) < 32));
        out.sort(Comparator.comparingInt(Finding::spotScore).reversed());
        return out;
    }

    /** Czy chunk moze zaczac obiekt. */
    private static int seedStrength(ChunkData c, Signature s) {
        if (s.requireAnchor > 0) return Math.max(anchorWeight(c, s, false), anchorWeight(c, s, true));
        int n = 0;
        for (Signature.Require r : s.requires) n += Math.max(count(c, r.ids(), false), count(c, r.ids(), true));
        return n;
    }

    /** Czy chunk moze do obiektu dolaczyc (np. hoppery farmy za granica chunka). */
    private static boolean supports(ChunkData c, Signature s) {
        return !s.structure && s.requireAnchor == 0 && count(c, s.built, true) > 0;
    }

    private static int anchorWeight(ChunkData c, Signature s, boolean peak) {
        int n = 0;
        for (Signature.Rule r : s.anchors) n += r.value() * count(c, r.ids(), peak);
        return n;
    }

    private static boolean isCore(ChunkData c, Signature s) {
        return Math.max(anchorWeight(c, s, false), anchorWeight(c, s, true)) >= CORE_WEIGHT;
    }

    private static void detectOne(Collection<ChunkData> chunks, Signature sig, List<Finding> out) {
        Map<Long, ChunkData> pool = new HashMap<>();
        List<ChunkData> seeds = new ArrayList<>();
        Map<ChunkData, Integer> strength = new IdentityHashMap<>();
        for (ChunkData c : chunks) {
            int n = seedStrength(c, sig);
            if (n > 0) { seeds.add(c); strength.put(c, n); }
            if (n > 0 || supports(c, sig)) pool.put(ChunkData.key(c.cx, c.cz), c);
        }
        if (seeds.isEmpty()) return;
        seeds.sort(Comparator.comparingInt((ChunkData c) -> strength.get(c)).reversed()
                .thenComparingInt(c -> c.cx).thenComparingInt(c -> c.cz));

        boolean base = sig.profile.equals("base");
        int link = base ? BASE_LINK : FARM_LINK;
        int radius = base ? BASE_RADIUS : sig.structure ? STRUCTURE_RADIUS : FARM_RADIUS;
        for (ChunkData seed : seeds) {
            if (pool.remove(ChunkData.key(seed.cx, seed.cz)) == null) continue;
            List<ChunkData> cluster = new ArrayList<>();
            Deque<ChunkData> queue = new ArrayDeque<>();
            queue.add(seed);
            int gaps = 0;
            while (!queue.isEmpty()) {
                ChunkData c = queue.poll();
                cluster.add(c);
                // najpierw sasiedzi, potem dalsze rdzenie
                for (int distance = 1; distance <= link; distance++) {
                    // przez przerwe przechodzimy tylko miedzy rdzeniami
                    if (distance > 1 && !isCore(c, sig)) break;
                    for (int dx = -distance; dx <= distance; dx++) for (int dz = -distance; dz <= distance; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != distance) continue;
                        int nx = c.cx + dx, nz = c.cz + dz;
                        if (Math.abs(nx - seed.cx) > radius || Math.abs(nz - seed.cz) > radius) continue;
                        ChunkData n = pool.get(ChunkData.key(nx, nz));
                        if (n == null || distance > 1 && !isCore(n, sig)) continue;
                        pool.remove(ChunkData.key(nx, nz));
                        queue.add(n);
                        if (distance > 1 && !touches(n, cluster, queue)) gaps++;
                    }
                }
            }
            Finding f = score(cluster, sig, Math.min(MAX_GAP_PENALTY, gaps * GAP_PENALTY));
            if (f != null) out.add(f);
        }
    }

    private static boolean touches(ChunkData c, List<ChunkData> done, Deque<ChunkData> waiting) {
        for (Collection<ChunkData> group : List.of(done, waiting)) {
            for (ChunkData o : group) {
                if (o != c && Math.abs(o.cx - c.cx) <= 1 && Math.abs(o.cz - c.cz) <= 1) return true;
            }
        }
        return false;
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
        if (sig.requireAnchor > 0) {
            int weight = 0, kinds = 0;
            for (Signature.Rule r : sig.anchors) {
                int n = total(cluster, r.ids(), peak);
                weight += r.value() * n;
                if (n > 0) kinds++;
            }
            if (weight < sig.requireAnchor) return -1;
            int[] best = null;
            for (int[] combo : sig.combos) if (kinds >= combo[0] && (best == null || combo[1] > best[1])) best = combo;
            if (best != null) {
                score += best[1];
                reasons.add("+" + best[1] + "  różne wyposażenie: " + kinds + " rodzajów");
            }
        }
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

    static Finding score(List<ChunkData> cluster, Signature sig, int gapPenalty) {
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
        if (gapPenalty > 0) {
            confidence -= gapPenalty;
            reasons.add("-" + gapPenalty + "  puste przerwy między częściami");
        }

        int activity = -1;
        Finding.Status status = Finding.Status.UNKNOWN;
        if (!sig.structure) {
            activity = activity(cluster, sig, !damage.isEmpty(), reasons);
            boolean active = activity >= 20;
            int living = total(cluster, LIVING, false), wet = total(cluster, List.of("~wet"), false);
            int spilled = total(cluster, List.of("~spill"), false);
            boolean flooded = sig.floodPercent > 0 && wet >= 2 && wet * 100 >= living * sig.floodPercent
                    || sig.spill > 0 && spilled >= sig.spill;
            // przy zalaniu same drzwi nie dowodza, ze ktos tu mieszka
            if (flooded && !machineWork(cluster)) active = false;
            int observations = cluster.stream().mapToInt(c -> c.observations).max().orElse(0);
            if (active) {
                // praca ma pierwszenstwo przed woda i ubytkami
                status = Finding.Status.ACTIVE;
                if (wet > 0) reasons.add("info: woda w środku (farma wodna?)");
            } else if (flooded || !damage.isEmpty()) {
                status = Finding.Status.BROKEN;
                if (flooded) {
                    confidence -= sig.floodPenalty;
                    reasons.add(0, "-" + sig.floodPenalty + "  rozlana woda: " + spilled + " pól, mokre wyposażenie " + wet + "/" + living);
                }
            } else if (observations >= DORMANT_OBSERVATIONS) {
                status = Finding.Status.DORMANT;
            }
            reasons.addAll(0, damage);
        }
        // ruina ma byc widoczna jako ruina, a nie znikac z mapy
        if (status == Finding.Status.BROKEN) confidence = Math.max(MIN_CONFIDENCE, confidence);
        confidence = Math.max(0, Math.min(99, confidence));
        if (confidence < MIN_CONFIDENCE) return null;

        int[] raw = centroid(cluster, id -> sig.usesBlock(id));
        List<String> debug = new ArrayList<>();
        int[] at = position(cluster, sig, raw, debug);
        debug.add("chunków: " + cluster.size() + ", surowa średnia: " + raw[0] + " " + raw[1] + " " + raw[2]);

        Map<String, Integer> counts = new TreeMap<>();
        for (ChunkData c : cluster) {
            c.blocks.forEach((id, st) -> counts.merge(id, st.count, Integer::sum));
            c.entities.forEach((id, v) -> counts.merge("@" + id, v, Integer::sum));
        }
        int spot = confidence * 10 + Math.max(0, activity) * 3
                + Math.min(300, total(cluster, List.of("*shulker_box"), false) * 20
                + total(cluster, List.of("chest", "barrel", "beacon"), false) * 3)
                - (status == Finding.Status.BROKEN ? 300 : 0);
        return new Finding(sig, at[0], at[1], at[2], confidence, activity, status, reasons, spot, counts, debug);
    }

    private static boolean machineWork(List<ChunkData> cluster) {
        long now = System.currentTimeMillis();
        return cluster.stream().filter(c -> now - c.lastChange <= FRESH_MILLIS).anyMatch(c -> c.changes.keySet()
                .stream().anyMatch(id -> id.equals("furnace") || id.equals("blast_furnace") || id.equals("smoker")
                        || id.equals("hopper")));
    }

    /** Srodek pasujacych blokow; bez nich srodek pierwszego chunka. */
    private static int[] centroid(List<ChunkData> chunks, java.util.function.Predicate<String> match) {
        long sx = 0, sy = 0, sz = 0, n = 0;
        for (ChunkData c : chunks) {
            for (var e : c.blocks.entrySet()) {
                if (!match.test(e.getKey())) continue;
                ChunkData.Stat st = e.getValue();
                sx += st.sumX; sy += st.sumY; sz += st.sumZ; n += st.count;
            }
        }
        ChunkData first = chunks.get(0);
        if (n == 0) return new int[]{first.cx * 16 + 8, 64, first.cz * 16 + 8};
        return new int[]{(int) Math.floorDiv(sx, n), (int) Math.floorDiv(sy, n), (int) Math.floorDiv(sz, n)};
    }

    /**
     * Pozycja z kotwic: bierzemy najsilniejszy chunk i jego sasiadow, liczymy srodek wazony.
     * Dalsze kotwice i bloki jaskin nie sciagaja punktu.
     */
    private static int[] position(List<ChunkData> cluster, Signature sig, int[] fallback, List<String> debug) {
        ChunkData best = null;
        int bestWeight = 0;
        for (ChunkData c : cluster) {
            int w = anchorWeight(c, sig, false);
            if (w > bestWeight) { best = c; bestWeight = w; }
        }
        if (best == null) {
            debug.add("pozycja: brak kotwic, środek wymaganych bloków");
            return centroid(cluster, id -> sig.requires.stream().anyMatch(r -> Signature.matches(r.ids(), id))
                    || Signature.matches(sig.built, id));
        }
        double sx = 0, sy = 0, sz = 0, total = 0;
        for (ChunkData c : cluster) {
            if (Math.abs(c.cx - best.cx) > 1 || Math.abs(c.cz - best.cz) > 1) continue;
            for (var e : c.blocks.entrySet()) {
                int weight = 0;
                for (Signature.Rule r : sig.anchors) {
                    if (Signature.matches(r.ids(), e.getKey())) weight = Math.max(weight, r.value());
                }
                if (weight == 0) continue;
                ChunkData.Stat st = e.getValue();
                sx += (double) st.sumX * weight; sy += (double) st.sumY * weight; sz += (double) st.sumZ * weight;
                total += (double) st.count * weight;
            }
        }
        debug.add("pozycja: kotwice przy chunku " + best.cx + "," + best.cz + " (waga " + bestWeight + ")");
        return new int[]{(int) Math.floor(sx / total), (int) Math.floor(sy / total), (int) Math.floor(sz / total)};
    }

    private static int activity(List<ChunkData> cluster, Signature sig, boolean damaged, List<String> reasons) {
        // w bazie i przy ubytkach znikanie blokow to rozbiorka, nie praca
        boolean countsMatter = !damaged && !sig.profile.equals("base");
        int observations = 0, changes = 0, itemChanges = 0;
        Set<String> changed = new TreeSet<>();
        long now = System.currentTimeMillis();
        for (ChunkData c : cluster) {
            observations = Math.max(observations, c.observations);
            if (now - c.lastChange > FRESH_MILLIS) continue;
            for (var e : c.changes.entrySet()) {
                String id = e.getKey();
                if (id.equals("@item")) { itemChanges += e.getValue(); continue; }
                if (id.startsWith("#")) {
                    if (!countsMatter) continue;
                    id = id.substring(1);
                }
                if (Signature.matches(sig.active, id)) { changes += e.getValue(); changed.add(id); }
            }
        }
        if (changes == 0 && itemChanges == 0 && observations < MIN_OBSERVATIONS) return -1;
        int result = Math.min(80, changes * 12) + Math.min(19, itemChanges * 7);
        if (!changed.isEmpty()) reasons.add("działa: zmieniają się " + String.join(", ", changed));
        if (itemChanges > 0) reasons.add("działa: ruch itemów (" + itemChanges + ")");
        if (result == 0) reasons.add("brak świeżej pracy");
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
            case "~piston_drip" -> "tłoki przy dripstone";
            case "~roofed" -> "wyposażenie pod dachem";
            case "~cave_biome" -> "biom dripstone caves";
            case "~heart_row" -> "creaking hearty w rzędach";
            default -> first.replace("*_", "").replace("*", "");
        };
        return ids.size() > 1 ? first + " itp." : first;
    }
}
