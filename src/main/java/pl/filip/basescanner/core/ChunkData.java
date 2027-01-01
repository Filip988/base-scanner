package pl.filip.basescanner.core;

import java.util.*;

/** To, co zapamietalismy o jednym chunku. */
public final class ChunkData {
    public static final class Stat {
        public int count;
        public long stateHash;
        public long sumX, sumY, sumZ;

        public void add(int x, int y, int z, int hash) {
            count++; stateHash += hash; sumX += x; sumY += y; sumZ += z;
        }
    }

    public final int cx, cz;
    public Map<String, Stat> blocks = new HashMap<>();
    public final Map<String, Integer> entities = new HashMap<>();
    /** Najwiecej, ile kiedykolwiek widzielismy - do wykrywania zniszczen. */
    public final Map<String, Integer> peak = new HashMap<>();
    public final Map<String, Integer> peakEntities = new HashMap<>();
    /** Ile razy zaobserwowalismy zmiane danego bloku. */
    public final Map<String, Integer> changes = new HashMap<>();
    /** Kiedy ostatnio cos sie zmienilo (ms); 0 = nigdy w tej sesji. Nie zapisywane. */
    public long lastChange;
    private boolean entitiesSeen;
    /** Ile kolejnych skanow (czyli ile czasu) obserwowalismy chunk. */
    public int observations;
    public static final int CELLS = 8;
    /** Kolory terenu 8x8 (RGB), 0 = brak. */
    public final int[] terrain = new int[CELLS * CELLS];
    /** Wysokosci tych samych punktow, do cieniowania. */
    public final short[] heights = new short[CELLS * CELLS];

    public ChunkData(int cx, int cz) { this.cx = cx; this.cz = cz; }

    /** Podmienia wynik skanu i liczy zmiany wzgledem poprzedniego. */
    public void update(Map<String, Stat> fresh, boolean sameSession) {
        if (sameSession) {
            Set<String> ids = new HashSet<>(blocks.keySet());
            ids.addAll(fresh.keySet());
            for (String id : ids) {
                Stat a = blocks.get(id), b = fresh.get(id);
                // "#id" = zmienila sie liczba blokow, "id" = tylko ich stan
                boolean count = a == null || b == null || a.count != b.count;
                if (count || a.stateHash != b.stateHash) {
                    changes.merge(count ? "#" + id : id, 1, Integer::sum);
                    lastChange = System.currentTimeMillis();
                }
            }
            observations++;
        }
        blocks = fresh;
        fresh.forEach((id, s) -> peak.merge(id, s.count, Math::max));
    }

    /** Moby widac tylko z bliska: z daleka nie kasujemy tego, co juz widzielismy. */
    public void updateEntities(Map<String, Integer> fresh, boolean close) {
        if (close) {
            // lezace itemy, ktorych przybywa lub ubywa, to slad pracy
            if (entitiesSeen && !entities.getOrDefault("item", 0).equals(fresh.getOrDefault("item", 0))) {
                changes.merge("@item", 1, Integer::sum);
                lastChange = System.currentTimeMillis();
            }
            entitiesSeen = true;
            entities.clear();
        }
        fresh.forEach((id, n) -> entities.merge(id, n, Math::max));
        fresh.forEach((id, n) -> peakEntities.merge(id, n, Math::max));
    }

    public static long key(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL); }
}
