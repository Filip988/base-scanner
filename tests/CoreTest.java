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

        c.terrain[63] = 0x123456; c.heights[63] = -30;
        Store.save(tmp, List.of(c));
        back = Store.load(tmp).get(ChunkData.key(0, 0));
        check(back.terrain[63] == 0x123456 && back.heights[63] == -30, "zapis terenu 8x8");

        Path v1 = tmp.resolveSibling("v1.dat");
        try (var out = new java.io.DataOutputStream(new java.util.zip.GZIPOutputStream(Files.newOutputStream(v1)))) {
            out.writeInt(1); out.writeInt(1); out.writeInt(2); out.writeInt(3); out.writeInt(7);
            for (int i = 0; i < 16; i++) out.writeInt(100 + i);
            out.writeInt(0); out.writeInt(0); out.writeInt(0);
        }
        ChunkData old = Store.load(v1).get(ChunkData.key(2, 3));
        check(old.observations == 7 && old.terrain[0] == 100 && old.terrain[9] == 100 && old.terrain[63] == 115,
                "dane z wersji 0.1.0 się wczytują");

        Settings st = new Settings();
        st.minConfidence = 50;
        Signature bs = sigs.get(0);
        Finding near = new Finding(bs, 10, 64, 0, 55, -1, List.of(), 100);
        Finding far = new Finding(bs, 2000, 64, 0, 90, -1, List.of(), 900);
        Finding weak = new Finding(bs, 0, 64, 0, 40, -1, List.of(), 400);
        var input = List.of(near, far, weak);
        check(st.apply(input, Set.of(), 0, 0).equals(List.of(far, near)), "filtr pewności i sortowanie");
        st.maxDistance = 500;
        check(st.apply(input, Set.of(), 0, 0).equals(List.of(near)), "filtr dystansu");
        check(st.apply(input, Set.of(), Double.NaN, Double.NaN).size() == 2, "inny wymiar: bez filtra dystansu");
        st.maxDistance = Settings.DISTANCE_UNLIMITED;
        st.sort = Settings.Sort.ODLEGLOSC;
        check(st.apply(input, Set.of(), 0, 0).get(0).equals(near), "sortowanie po odległości");
        st.hiddenTypes.add("base");
        check(st.apply(input, Set.of(), 0, 0).isEmpty(), "ukryty typ");
        Path sf = tmp.resolveSibling("s.properties");
        st.save(sf);
        Settings loaded = Settings.load(sf);
        check(loaded.minConfidence == 50 && loaded.sort == Settings.Sort.ODLEGLOSC
                && loaded.hiddenTypes.equals(st.hiddenTypes), "zapis ustawień");

        Mark mark = new Mark("overworld", "base", "Baza\tx", 0xFF0000, 10, 64, -20, 80, 123L);
        Path mf = tmp.resolveSibling("m.tsv");
        Mark.save(mf, List.of(mark));
        Mark read = Mark.load(mf).get(0);
        check(read.name().equals("Baza x") && read.z() == -20 && read.time() == 123L, "zapis ulubionych i logoutów");
        check(read.sameSpot("overworld", "base", 30, -20) && !read.sameSpot("the_nether", "base", 10, -20),
                "ulubiony rozpoznaje swój spot");

        var many = new ArrayList<ChunkData>();
        for (int i = 0; i < 20000; i++) many.add(chunk(i % 200 * 2, i / 200 * 2, "chest", 2, "crafting_table", 1));
        long t = System.nanoTime();
        Detector.detect(many, sigs);
        long ms = (System.nanoTime() - t) / 1_000_000;
        check(ms < 3000, "20 000 chunków w " + ms + " ms");

        if (failures > 0) System.exit(1);
    }
}
