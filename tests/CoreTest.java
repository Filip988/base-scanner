import java.nio.file.*;
import java.util.*;
import pl.filip.basescanner.core.*;

public class CoreTest {
    static int failures = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "OK    " : "BŁĄD  ") + what);
        if (!ok) failures++;
    }

    static ChunkData chunk(int cx, int cz, Object... idCount) {
        ChunkData c = new ChunkData(cx, cz);
        for (int i = 0; i < idCount.length; i += 2) {
            String id = (String) idCount[i];
            int n = (Integer) idCount[i + 1];
            if (id.startsWith("@")) { c.entities.put(id.substring(1), n); continue; }
            ChunkData.Stat s = new ChunkData.Stat();
            for (int k = 0; k < n; k++) s.add(cx * 16 + 8, 64, cz * 16 + 8, 1);
            c.blocks.put(id, s);
        }
        return c;
    }

    static Finding find(List<Finding> all, String key) {
        return all.stream().filter(f -> f.signature().key.equals(key)).findFirst().orElse(null);
    }

    public static void main(String[] args) throws Exception {
        List<Signature> sigs = Signature.parse(Files.readString(Path.of("src/main/resources/signatures.txt")));
        check(sigs.size() == 12, "wczytano 12 sygnatur (" + sigs.size() + ")");

        var base = Detector.detect(List.of(
                chunk(0, 0, "chest", 20, "red_bed", 2, "crafting_table", 1, "furnace", 4),
                chunk(1, 0, "shulker_box", 3, "red_shulker_box", 3, "ender_chest", 1, "enchanting_table", 1)), sigs);
        Finding b = find(base, "base");
        check(b != null && b.confidence() >= 60, "duża baza >= 60%: " + (b == null ? "brak" : b.confidence()));
        check(base.stream().filter(f -> f.signature().key.equals("base")).count() == 1, "sąsiednie chunki to jedna baza");

        Finding village = find(Detector.detect(List.of(
                chunk(0, 0, "chest", 2, "white_bed", 3, "bell", 1, "@villager", 6)), sigs), "base");
        check(village == null || village.confidence() < 25, "wioska nie udaje bazy");

        check(find(Detector.detect(List.of(chunk(0, 0, "creaking_heart", 2, "resin_clump", 4)), sigs), "resin") == null,
                "naturalny pale garden to nie farma");
        Finding wild = find(Detector.detect(List.of(chunk(0, 0, "creaking_heart", 8, "resin_clump", 10)), sigs), "resin");
        check(wild == null || wild.confidence() <= 35, "bez śladów budowania max 35%");
        Finding resin = find(Detector.detect(List.of(
                chunk(0, 0, "creaking_heart", 24, "hopper", 8, "piston", 12, "resin_clump", 10)), sigs), "resin");
        check(resin != null && resin.confidence() >= 70, "farma żywicy >= 70%");

        check(find(Detector.detect(List.of(chunk(0, 0, "pointed_dripstone", 300, "dripstone_block", 500)), sigs),
                "dripstone").confidence() <= 35, "jaskinia dripstone niska");
        Finding sniffer = find(Detector.detect(List.of(
                chunk(0, 0, "@sniffer", 10, "hopper", 12, "grass_block", 100, "glass", 40)), sigs), "sniffer");
        check(sniffer != null && sniffer.confidence() >= 70, "farma snifferów >= 70%");
        Finding frog = find(Detector.detect(List.of(
                chunk(0, 0, "@frog", 4, "@magma_cube", 5, "hopper", 10, "glass", 60)), sigs), "froglight");
        check(frog != null && frog.confidence() >= 60, "farma froglightów >= 60%");
        check(find(Detector.detect(List.of(chunk(0, 0, "bamboo", 400)), sigs), "bamboo") == null,
                "las bambusowy to nie farma");

        ChunkData c = chunk(0, 0, "bamboo", 100, "piston", 20, "observer", 8, "hopper", 6);
        check(find(Detector.detect(List.of(c), sigs), "bamboo").activity() == -1, "nowy obiekt: brak danych o działaniu");
        for (int i = 0; i < 8; i++) {
            ChunkData next = chunk(0, 0, "bamboo", 100 + (i % 2) * 5, "piston", 20, "observer", 8, "hopper", 6);
            c.update(next.blocks, true);
        }
        check(find(Detector.detect(List.of(c), sigs), "bamboo").activity() >= 50, "zmiany = działa");

        Path tmp = Files.createTempDirectory("bs").resolve("d.dat");
        Store.save(tmp, List.of(c));
        ChunkData back = Store.load(tmp).get(ChunkData.key(0, 0));
        check(back.blocks.get("piston").count == 20 && back.observations == c.observations
                && back.changes.equals(c.changes), "zapis i odczyt");

        var many = new ArrayList<ChunkData>();
        for (int i = 0; i < 20000; i++) many.add(chunk(i % 200 * 2, i / 200 * 2, "chest", 2, "crafting_table", 1));
        long t = System.nanoTime();
        Detector.detect(many, sigs);
        long ms = (System.nanoTime() - t) / 1_000_000;
        check(ms < 3000, "20 000 chunków w " + ms + " ms");

        if (failures > 0) System.exit(1);
    }
}
