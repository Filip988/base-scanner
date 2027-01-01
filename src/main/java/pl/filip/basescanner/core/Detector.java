package pl.filip.basescanner.core;

import java.util.*;

/** Laczy sasiednie chunki z poszlakami w obiekty i je ocenia. */
public final class Detector {
    private static final int MAX_RADIUS = 3;
    private static final int MIN_CONFIDENCE = 15;
    private static final int NOT_BUILT_CAP = 35;
    /** Po tylu skanach (ok. 5 s kazdy) mozna cos powiedziec o dzialaniu. */
    private static final int MIN_OBSERVATIONS = 6;

    public static List<Finding> detect(Collection<ChunkData> chunks, List<Signature> signatures) {
        List<Finding> out = new ArrayList<>();
        for (Signature sig : signatures) detectOne(chunks, sig, out);
        out.sort(Comparator.comparingInt(Finding::spotScore).reversed());
        return out;
    }

    private static int evidence(ChunkData c, Signature s) {
        int n = 0;
        for (Signature.Require r : s.requires) n += count(c, r.ids());
        for (Signature.Signal sig : s.signals) {
            // pospolite bloki (ziemia, szklo) same nie tworza obiektu
            if (sig.entity()) n += 10 * entities(c, sig.ids());
        }
        return n;
    }

    private static void detectOne(Collection<ChunkData> chunks, Signature sig, List<Finding> out) {
        Map<Long, ChunkData> pool = new HashMap<>();
        List<ChunkData> seeds = new ArrayList<>();
        for (ChunkData c : chunks) {
            if (evidence(c, sig) > 0) { pool.put(ChunkData.key(c.cx, c.cz), c); seeds.add(c); }
        }
        seeds.sort(Comparator.comparingInt((ChunkData c) -> evidence(c, sig)).reversed()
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

    private static int count(ChunkData c, List<String> ids) {
        int n = 0;
        for (String id : ids) if (id.startsWith("@")) n += c.entities.getOrDefault(id.substring(1), 0);
        for (var e : c.blocks.entrySet()) if (Signature.matches(ids, e.getKey())) n += e.getValue().count;
        return n;
    }

    private static int entities(ChunkData c, List<String> ids) {
        int n = 0;
        for (var e : c.entities.entrySet()) if (Signature.matches(ids, e.getKey())) n += e.getValue();
        return n;
    }

    private static int total(List<ChunkData> cluster, List<String> ids) {
        int n = 0;
        for (ChunkData c : cluster) n += count(c, ids);
        return n;
    }

    static Finding score(List<ChunkData> cluster, Signature sig) {
        for (Signature.Require r : sig.requires) if (total(cluster, r.ids()) < r.min()) return null;

        List<String> reasons = new ArrayList<>();
        double score = 0;
        for (Signature.Signal s : sig.signals) {
            int n = 0;
            for (ChunkData c : cluster) n += s.entity() ? entities(c, s.ids()) : count(c, s.ids());
            if (n < s.min()) continue;
            // sam prog daje 40% wagi, "pelne" daje 100%
            double frac = s.full() <= s.min() ? 1 : Math.min(1, (n - s.min()) / (double) (s.full() - s.min()));
            int pts = (int) Math.round(s.weight() * (0.4 + 0.6 * frac));
            score += pts;
            reasons.add("+" + pts + "  " + label(s.ids()) + ": " + n);
        }
        for (Signature.Rule p : sig.penalties) {
            int n = total(cluster, p.ids());
            if (n >= p.min()) {
                score -= p.value();
                reasons.add("-" + p.value() + "  naturalna struktura? (" + label(p.ids()) + ")");
            }
        }
        if (!sig.built.isEmpty() && total(cluster, sig.built) == 0 && score > NOT_BUILT_CAP) {
            score = NOT_BUILT_CAP;
            reasons.add("limit " + NOT_BUILT_CAP + "%: brak śladów budowania");
        }
        int confidence = (int) Math.max(0, Math.min(99, Math.round(score)));
        if (confidence < MIN_CONFIDENCE) return null;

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

        int activity = activity(cluster, sig, reasons);
        int spot = confidence * 10 + Math.max(0, activity) * 3
                + Math.min(300, total(cluster, List.of("*shulker_box")) * 20
                + total(cluster, List.of("chest", "barrel", "beacon")) * 3);
        return new Finding(sig, x, y, z, confidence, activity, reasons, spot);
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
        if (items > 0) {
            result += Math.min(19, items * 2);
            reasons.add("działa: leżące itemy: " + items);
        }
        if (result == 0) reasons.add("brak zaobserwowanej pracy");
        return Math.min(99, result);
    }

    private static String label(List<String> ids) {
        String first = ids.get(0).replace("*_", "").replace("*", "");
        return ids.size() > 1 ? first + " itp." : first;
    }
}
