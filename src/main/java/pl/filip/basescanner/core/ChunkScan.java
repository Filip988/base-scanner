package pl.filip.basescanner.core;

import java.util.HashMap;
import java.util.Map;

/** Zbiera wynik skanu jednego chunka: bloki i rozpoznane uklady. Bez zaleznosci od gry. */
public final class ChunkScan {
    public final Map<String, ChunkData.Stat> found = new HashMap<>();

    private final java.util.Set<java.util.List<Integer>> spilled = new java.util.HashSet<>();

    private final java.util.Set<java.util.List<Integer>> checked = new java.util.HashSet<>();

    public void add(String id, int x, int y, int z, int stateHash, boolean waterlogged, Patterns.Lookup world) {
        stat(id).add(x, y, z, stateHash);
        if (!Patterns.triggers(id)) return;
        for (String pattern : Patterns.at(id, x, y, z, waterlogged, world)) stat(pattern).add(x, y, z, 0);
        // kazde pole wody liczymy raz, nawet gdy stoi przy kilku skrzyniach
        // sasiednie skrzynie widza te sama wode: w duzym magazynie sprawdzamy ja raz na kratke 4x4
        if (!checked.add(java.util.List.of(x >> 2, y, z >> 2))) return;
        for (int[] w : Patterns.spill(id, x, y, z, world)) {
            if (spilled.add(java.util.List.of(w[0], w[1], w[2]))) stat("~spill").add(w[0], w[1], w[2], 0);
        }
    }

    private ChunkData.Stat stat(String id) {
        return found.computeIfAbsent(id, k -> new ChunkData.Stat());
    }
}
