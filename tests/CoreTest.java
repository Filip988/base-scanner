import java.nio.file.*;
import java.util.*;
import pl.filip.basescanner.core.*;

public class CoreTest {
    static int failures = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "OK    " : "BŁĄD  ") + what);
        if (!ok) failures++;
    }

    static Finding spot(Signature s, int x, int confidence, int score) {
        return new Finding(s, x, 64, 0, confidence, -1, Finding.Status.UNKNOWN, List.of(), score, java.util.Map.of(), List.of());
    }

    static ChunkData chunk(int cx, int cz, Object... idCount) {
        ChunkData c = new ChunkData(cx, cz);
        for (int i = 0; i < idCount.length; i += 2) {
            String id = (String) idCount[i];
            int n = (Integer) idCount[i + 1];
            if (id.startsWith("@")) { c.entities.put(id.substring(1), n); c.peakEntities.put(id.substring(1), n); continue; }
            ChunkData.Stat s = new ChunkData.Stat();
            for (int k = 0; k < n; k++) s.add(cx * 16 + 8, 64, cz * 16 + 8, 1);
            c.blocks.put(id, s);
            c.peak.put(id, n);
        }
        return c;
    }

    static List<Finding> run(java.util.Collection<ChunkData> chunks, List<Signature> sigs) {
        return Detector.detect(chunks, sigs, "overworld");
    }

    static Finding find(List<Finding> all, String key) {
        return all.stream().filter(f -> f.signature().key.equals(key)).findFirst().orElse(null);
    }

    public static void main(String[] args) throws Exception {
        List<Signature> sigs = Signature.parse(Files.readString(Path.of("src/main/resources/signatures.txt")));
        check(sigs.size() == 23 && sigs.stream().filter(x -> x.structure).count() == 11, "wczytano 23 sygnatury (" + sigs.size() + ")");

        var base = run(List.of(
                chunk(0, 0, "chest", 20, "red_bed", 2, "crafting_table", 1, "furnace", 4),
                chunk(1, 0, "shulker_box", 3, "red_shulker_box", 3, "ender_chest", 1, "enchanting_table", 1)), sigs);
        Finding b = find(base, "base");
        check(b != null && b.confidence() >= 60, "duża baza >= 60%: " + (b == null ? "brak" : b.confidence()));
        check(base.stream().filter(f -> f.signature().key.equals("base")).count() == 1, "sąsiednie chunki to jedna baza");

        Finding village = find(run(List.of(
                chunk(0, 0, "chest", 2, "white_bed", 3, "bell", 1, "@villager", 6)), sigs), "base");
        check(village == null || village.confidence() < 25, "wioska nie udaje bazy");

        check(find(run(List.of(chunk(0, 0, "creaking_heart", 2, "resin_clump", 4)), sigs), "resin") == null,
                "naturalny pale garden to nie farma");
        Finding wild = find(run(List.of(chunk(0, 0, "creaking_heart", 8, "resin_clump", 10)), sigs), "resin");
        check(wild == null || wild.confidence() <= 35, "bez śladów budowania max 35%");
        Finding resin = find(run(List.of(
                chunk(0, 0, "creaking_heart", 24, "hopper", 8, "piston", 12, "resin_clump", 10)), sigs), "resin");
        check(resin != null && resin.confidence() >= 70, "farma żywicy >= 70%");

        check(find(run(List.of(chunk(0, 0, "pointed_dripstone", 300, "dripstone_block", 500)), sigs),
                "dripstone") == null, "sama jaskinia dripstone to nie farma");
        Finding sniffer = find(run(List.of(
                chunk(0, 0, "@sniffer", 10, "hopper", 12, "grass_block", 100, "glass", 40)), sigs), "sniffer");
        check(sniffer != null && sniffer.confidence() >= 70, "farma snifferów >= 70%");
        Finding frog = find(run(List.of(
                chunk(0, 0, "@frog", 4, "@magma_cube", 5, "hopper", 10, "glass", 60)), sigs), "froglight");
        check(frog != null && frog.confidence() >= 60, "farma froglightów >= 60%");
        check(find(run(List.of(chunk(0, 0, "bamboo", 400)), sigs), "bamboo") == null,
                "las bambusowy to nie farma");

        ChunkData c = chunk(0, 0, "bamboo", 100, "piston", 20, "observer", 8, "hopper", 6);
        check(find(run(List.of(c), sigs), "bamboo").activity() == -1, "nowy obiekt: brak danych o działaniu");
        for (int i = 0; i < 8; i++) {
            ChunkData next = chunk(0, 0, "bamboo", 100 + (i % 2) * 5, "piston", 20, "observer", 8, "hopper", 6);
            c.update(next.blocks, true);
        }
        check(find(run(List.of(c), sigs), "bamboo").activity() >= 50, "zmiany = działa");

        Path tmp = Files.createTempDirectory("bs").resolve("d.dat");
        Store.save(tmp, List.of(c));
        ChunkData back = Store.load(tmp).get(ChunkData.key(0, 0));
        check(back.blocks.get("piston").count == 20 && back.observations == 0
                && back.changes.isEmpty(), "zapis i odczyt");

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
        check(old.observations == 0 && old.terrain[0] == 100 && old.terrain[9] == 100 && old.terrain[63] == 115,
                "dane z wersji 0.1.0 się wczytują");

        Settings st = new Settings();
        st.minConfidence = 50;
        Signature bs = sigs.get(0);
        Finding near = spot(bs, 10, 55, 100);
        Finding far = spot(bs, 2000, 90, 900);
        Finding weak = spot(bs, 0, 40, 400);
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

        // zniszczenia: baza, ktora stracila skrzynie
        ChunkData looted = chunk(0, 0, "chest", 30, "crafting_table", 1, "furnace", 6, "red_bed", 2, "shulker_box", 5);
        looted.update(new java.util.HashMap<>(chunk(0, 0, "chest", 2, "furnace", 1).blocks), true);
        Finding broken = find(run(List.of(looted), sigs), "base");
        check(broken != null && broken.status() == Finding.Status.BROKEN, "ograbiona baza = zniszczona");
        looted.update(new java.util.HashMap<>(), true);
        broken = find(run(List.of(looted), sigs), "base");
        check(broken != null && broken.status() == Finding.Status.BROKEN && broken.confidence() > 40,
                "całkiem rozwalona baza nadal widoczna");
        Finding intact = find(run(List.of(chunk(0, 0, "chest", 30, "crafting_table", 1, "furnace", 6)), sigs), "base");
        check(intact.status() == Finding.Status.UNKNOWN, "cała baza bez obserwacji: nie wiadomo");

        ChunkData idle = chunk(0, 0, "chest", 30, "crafting_table", 1, "furnace", 6);
        for (int i = 0; i < 30; i++) idle.update(new java.util.HashMap<>(idle.blocks), true);
        check(find(run(List.of(idle), sigs), "base").status() == Finding.Status.DORMANT, "długo bez zmian = uśpiona");

        var village2 = run(List.of(chunk(0, 0, "bell", 1, "dirt_path", 60, "white_bed", 8, "hay_bale", 10)), sigs);
        check(find(village2, "struct_village") != null, "wioska rozpoznana jako struktura");
        Settings ss = new Settings();
        check(ss.structures(village2, 0, 0).isEmpty(), "struktury domyślnie wyłączone");
        ss.showStructures = true;
        ss.minConfidence = 0;
        check(ss.structures(village2, 0, 0).size() == 1 && ss.apply(village2, Set.of(), 0, 0).stream()
                .noneMatch(f -> f.signature().structure), "struktury osobno od spotów");

        // uklady blokow
        var world = new java.util.HashMap<String, String>();
        world.put("0,1,0", "wheat");
        world.put("1,0,0", "chest");
        Patterns.Lookup look = (x, y, z) -> world.getOrDefault(x + "," + y + "," + z, "air");
        check(Patterns.at("hopper", 0, 0, 0, false, look).equals(List.of("~hopper_under_crop", "~hopper_storage")), "hopper pod uprawą");
        world.clear();
        world.put("0,2,0", "water");
        world.put("0,1,0", "dripstone_block");
        world.put("0,-3,0", "cauldron");
        check(Patterns.at("pointed_dripstone", 0, 0, 0, false, look).equals(List.of("~drip_source", "~drip_cauldron")), "farma dripstone: układ");
        world.clear();
        world.put("0,0,1", "observer");
        world.put("1,1,0", "bamboo");
        check(Patterns.at("piston", 0, 0, 0, false, look).equals(List.of("~observer_piston", "~piston_plant")), "tłok z observerem przy bambusie");

        Chests chests = new Chests();
        chests.put(new Chests.Chest("overworld", 1, 2, 3, 5L, List.of(new Chests.Item("diamond", "Diament", 12),
                new Chests.Item("dirt", "Ziemia", 64))));
        chests.put(new Chests.Chest("overworld", 9, 2, 3, 6L, List.of(new Chests.Item("diamond", "Diament", 30))));
        Path cf = Files.createTempDirectory("bs").resolve("chests.tsv");
        chests.save(cf);
        Chests again = new Chests();
        again.load(cf);
        var found = again.search("diam", "overworld");
        check(found.size() == 2 && found.get(0).count() == 30 && found.get(1).count() == 12, "wyszukiwanie w skrzyniach");
        check(again.search("ziemia", "overworld").size() == 1 && again.search("diam", "the_end").isEmpty(), "filtr nazwy i wymiaru");

        Mark noted = mark.renamed("Moja", "uwaga na lawę");
        Mark.save(mf, List.of(noted));
        check(Mark.load(mf).get(0).note().equals("uwaga na lawę"), "notatka przy ulubionym");

        var many = new ArrayList<ChunkData>();
        for (int i = 0; i < 20000; i++) many.add(chunk(i % 200 * 2, i / 200 * 2, "chest", 2, "crafting_table", 1));
        long t = System.nanoTime();
        run(many, sigs);
        long ms = (System.nanoTime() - t) / 1_000_000;
        check(ms < 3000, "20 000 chunków w " + ms + " ms");

        if (failures > 0) System.exit(1);
    }
}
