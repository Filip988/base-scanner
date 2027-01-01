package pl.filip.basescanner.core;

import java.util.HashMap;
import java.util.Map;

/** Zbiera wynik skanu jednego chunka: bloki i rozpoznane uklady. Bez zaleznosci od gry. */
public final class ChunkScan {
    public final Map<String, ChunkData.Stat> found = new HashMap<>();

    public void add(String id, int x, int y, int z, int stateHash, boolean waterlogged, Patterns.Lookup world) {
        stat(id).add(x, y, z, stateHash);
        if (!Patterns.triggers(id)) return;
        for (String pattern : Patterns.at(id, x, y, z, waterlogged, world)) stat(pattern).add(x, y, z, 0);
    }

    private ChunkData.Stat stat(String id) {
        return found.computeIfAbsent(id, k -> new ChunkData.Stat());
    }
}
