package pl.filip.basescanner.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Zapis danych jednego wymiaru (binarny, skompresowany). */
public final class Store {
    private static final int VERSION = 3;

    public static void save(Path file, Collection<ChunkData> chunks) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(tmp))))) {
            out.writeInt(VERSION);
            out.writeInt(chunks.size());
            for (ChunkData c : chunks) {
                out.writeInt(c.cx);
                out.writeInt(c.cz);
                out.writeInt(c.observations);
                for (int t : c.terrain) out.writeInt(t);
                for (short h : c.heights) out.writeShort(h);
                out.writeInt(c.blocks.size());
                for (var e : c.blocks.entrySet()) {
                    out.writeUTF(e.getKey());
                    ChunkData.Stat s = e.getValue();
                    out.writeInt(s.count);
                    out.writeLong(s.stateHash);
                    out.writeLong(s.sumX);
                    out.writeLong(s.sumY);
                    out.writeLong(s.sumZ);
                }
                writeMap(out, c.entities);
                writeMap(out, c.changes);
                writeMap(out, c.peak);
                writeMap(out, c.peakEntities);
            }
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    public static Map<Long, ChunkData> load(Path file) throws IOException {
        Map<Long, ChunkData> result = new HashMap<>();
        if (!Files.exists(file)) return result;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(Files.newInputStream(file))))) {
            int version = in.readInt();
            if (version < 1 || version > VERSION) throw new IOException("nieznana wersja danych " + version);
            int n = in.readInt();
            for (int i = 0; i < n; i++) {
                ChunkData c = new ChunkData(in.readInt(), in.readInt());
                c.observations = in.readInt();
                if (version == 1) {
                    // stary format 4x4 -> 8x8
                    for (int t = 0; t < 16; t++) {
                        int color = in.readInt(), x = (t % 4) * 2, z = (t / 4) * 2;
                        for (int dz = 0; dz < 2; dz++) for (int dx = 0; dx < 2; dx++) c.terrain[(z + dz) * 8 + x + dx] = color;
                    }
                } else {
                    for (int t = 0; t < c.terrain.length; t++) c.terrain[t] = in.readInt();
                    for (int t = 0; t < c.heights.length; t++) c.heights[t] = in.readShort();
                }
                int blocks = in.readInt();
                for (int b = 0; b < blocks; b++) {
                    String id = in.readUTF();
                    ChunkData.Stat s = new ChunkData.Stat();
                    s.count = in.readInt();
                    s.stateHash = in.readLong();
                    s.sumX = in.readLong();
                    s.sumY = in.readLong();
                    s.sumZ = in.readLong();
                    c.blocks.put(id, s);
                }
                readMap(in, c.entities);
                readMap(in, c.changes);
                // aktywnosc to stan biezacej sesji, nie historia
                c.changes.clear();
                c.observations = 0;
                if (version >= 3) {
                    readMap(in, c.peak);
                    readMap(in, c.peakEntities);
                } else {
                    c.blocks.forEach((id, s) -> c.peak.put(id, s.count));
                    c.peakEntities.putAll(c.entities);
                }
                result.put(ChunkData.key(c.cx, c.cz), c);
            }
        }
        return result;
    }

    private static void writeMap(DataOutputStream out, Map<String, Integer> map) throws IOException {
        out.writeInt(map.size());
        for (var e : map.entrySet()) { out.writeUTF(e.getKey()); out.writeInt(e.getValue()); }
    }

    private static void readMap(DataInputStream in, Map<String, Integer> map) throws IOException {
        int n = in.readInt();
        for (int i = 0; i < n; i++) map.put(in.readUTF(), in.readInt());
    }
}
