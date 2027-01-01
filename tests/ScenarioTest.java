import java.nio.file.*;
import java.util.*;
import pl.filip.basescanner.core.*;

/** Scenariusze z gry na sztucznym swiecie, przez ten sam kod skanu co w modzie. */
public class ScenarioTest {
    static int failures;
    static List<Signature> sigs;

    static final class World {
        final Map<List<Integer>, String> blocks = new HashMap<>();
        final Map<Long, ChunkData> chunks = new HashMap<>();

        World set(int x, int y, int z, String id) { blocks.put(List.of(x, y, z), id); return this; }

        World fill(int x0, int y0, int z0, int x1, int y1, int z1, String id) {
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) set(x, y, z, id);
            return this;
        }

        String id(int x, int y, int z) { return blocks.getOrDefault(List.of(x, y, z), "air"); }

        /** Jeden skan wszystkich chunkow; flip = stan pracujacych blokow. */
        World scan(boolean sameSession, int flip) {
            Map<Long, ChunkScan> scans = new HashMap<>();
            for (var e : blocks.entrySet()) {
                int x = e.getKey().get(0), y = e.getKey().get(1), z = e.getKey().get(2);
                String id = e.getValue();
                if (sigs.stream().noneMatch(s -> s.usesBlock(id))) continue;
                int hash = id.hashCode() + (id.equals("furnace") || id.equals("hopper") ? flip : 0);
                scans.computeIfAbsent(ChunkData.key(x >> 4, z >> 4), k -> new ChunkScan())
                        .add(id, x, y, z, hash, false, this::id);
            }
            scans.forEach((key, scan) -> chunks.computeIfAbsent(key, k -> new ChunkData((int) (key >> 32), (int) (long) key))
                    .update(scan.found, sameSession));
            return this;
        }

        World watch(boolean working) {
            for (int i = 1; i <= 30; i++) scan(true, working ? i % 2 : 0);
            return this;
        }

        List<Finding> detect(String key) {
            return Detector.detect(chunks.values(), sigs, "overworld").stream()
                    .filter(f -> f.signature().key.equals(key)).toList();
        }
    }

    static void check(boolean ok, String what, List<Finding> found) {
        System.out.println((ok ? "OK    " : "BŁĄD  ") + what);
        if (!ok) {
            failures++;
            for (Finding f : found) System.out.println("        " + f.signature().key + " " + f.confidence() + "% "
                    + f.status() + " " + f.x() + " " + f.y() + " " + f.z() + " " + f.reasons());
        }
    }

    /** Mala baza: 2 skrzynie, lozko, crafting, piec, pochodnie, drzwi, dach. */
    static World compactBase() {
        return new World().set(2, 64, 2, "chest").set(3, 64, 2, "chest").fill(5, 64, 2, 5, 64, 3, "red_bed")
                .set(7, 64, 2, "crafting_table").set(8, 64, 2, "furnace").set(4, 65, 5, "torch").set(6, 65, 5, "torch")
                .set(2, 64, 8, "oak_door").fill(1, 68, 1, 9, 68, 9, "oak_planks");
    }

    public static void main(String[] args) throws Exception {
        sigs = Signature.parse(Files.readString(Path.of("src/main/resources/signatures.txt")));

        var r = compactBase().scan(false, 0).detect("base");
        check(r.size() == 1 && r.get(0).confidence() >= 45, "mała baza >= 45% już przy pierwszej wizycie", r);
        r = compactBase().scan(false, 0).watch(true).detect("base");
        check(r.get(0).status() == Finding.Status.ACTIVE, "żywa baza = aktywna", r);
        r = compactBase().scan(false, 0).watch(false).detect("base");
        check(r.get(0).status() == Finding.Status.DORMANT, "cicha, cała baza = uśpiona", r);

        World spread = compactBase();
        spread.fill(40, 64, 2, 41, 64, 2, "barrel").set(42, 64, 2, "enchanting_table").set(44, 64, 2, "anvil");
        spread.set(2, 64, 50, "furnace").set(3, 64, 50, "furnace").set(4, 64, 50, "furnace");
        r = spread.scan(false, 0).detect("base");
        check(r.size() == 1, "baza z częściami co 2-3 chunki to jeden spot (" + r.size() + ")", r);
        World two = compactBase();
        two.set(200, 64, 2, "chest").set(201, 64, 2, "chest").set(202, 64, 2, "crafting_table");
        r = two.scan(false, 0).detect("base");
        check(r.size() == 2, "dwie odległe bazy zostają osobno", r);

        World waterFarm = compactBase();
        waterFarm.fill(1, 64, 10, 9, 64, 10, "water").fill(1, 63, 10, 9, 63, 10, "hopper")
                .fill(1, 64, 11, 9, 64, 11, "oak_sign");
        r = waterFarm.scan(false, 0).detect("base");
        check(r.get(0).confidence() >= 45 && r.get(0).status() != Finding.Status.BROKEN,
                "baza z farmą wodną w kanale bez kary", r);
        World wetActive = compactBase();
        for (int x : new int[]{2, 3, 7, 8}) wetActive.set(x, 64, 3, "water");
        r = wetActive.scan(false, 0).watch(true).detect("base");
        check(r.get(0).status() == Finding.Status.ACTIVE, "woda przy sprzęcie, ale baza pracuje = aktywna", r);

        World ruin = new World();
        ruin.fill(0, 63, 0, 12, 63, 12, "stone_bricks").fill(0, 68, 0, 12, 68, 12, "stone_bricks")
                .fill(1, 64, 1, 11, 64, 11, "water").fill(0, 64, 0, 12, 66, 0, "mossy_stone_bricks");
        ruin.set(2, 64, 2, "chest").set(4, 64, 2, "chest").set(6, 64, 2, "crafting_table").set(8, 64, 2, "crafting_table")
                .set(3, 64, 8, "furnace");
        r = ruin.scan(false, 0).watch(false).detect("base");
        check(r.isEmpty() || r.get(0).confidence() < 50 && r.get(0).status() == Finding.Status.BROKEN,
                "zalana ruina < 50% i nie jest aktywna", r);

        World stale = compactBase().scan(false, 0).watch(true);
        for (ChunkData c : stale.chunks.values()) c.lastChange -= 3_600_000;
        r = stale.detect("base");
        check(r.get(0).status() != Finding.Status.ACTIVE, "praca sprzed godziny to już nie aktywność", r);

        World taken = compactBase().scan(false, 0);
        taken.fill(2, 64, 2, 8, 64, 3, "air");
        taken.chunks.values().forEach(c -> c.update(new HashMap<>(), true));
        taken.watch(false);
        r = taken.detect("base");
        check(r.size() == 1 && r.get(0).status() == Finding.Status.BROKEN, "rozebrana baza = uszkodzona, nie aktywna", r);

        // grief: woda rozlana po calej bazie, nie dotyka bezposrednio wiekszosci sprzetu
        World griefed = compactBase().fill(1, 63, 1, 9, 63, 9, "stone").fill(1, 64, 4, 9, 64, 7, "flowing_water");
        r = griefed.scan(false, 0).detect("base");
        check(r.size() == 1 && r.get(0).status() == Finding.Status.BROKEN, "zalana w ramach griefu = ruina", r);
        World open = new World().fill(0, 63, 0, 12, 63, 12, "stone").set(2, 64, 2, "chest").set(3, 64, 2, "chest")
                .set(5, 64, 2, "crafting_table").set(8, 64, 2, "furnace").fill(1, 64, 3, 9, 64, 6, "flowing_water");
        r = open.scan(false, 0).detect("base");
        check(r.size() == 1 && r.get(0).status() == Finding.Status.BROKEN, "rozlana woda bez dachu też", r);
        World lake = compactBase().fill(1, 63, 11, 9, 64, 14, "water");
        r = lake.scan(false, 0).detect("base");
        check(r.get(0).status() != Finding.Status.BROKEN, "jezioro obok domu to nie ruina", r);

        // farmy z dripstone w srodku
        for (String other : new String[]{"spawner", "froglight"}) {
            World mixed = new World();
            for (int x = 0; x < 10; x++) {
                mixed.set(x, 70, 0, "pointed_dripstone").set(x, 71, 0, "dripstone_block").set(x, 72, 0, "water")
                        .set(x, 66, 0, "cauldron").set(x, 65, 0, "hopper").set(x, 64, 2, "glass");
            }
            if (other.equals("spawner")) mixed.set(4, 68, 4, "spawner").fill(0, 64, 5, 9, 64, 6, "glass");
            mixed.scan(false, 0);
            if (other.equals("froglight")) {
                mixed.chunks.get(ChunkData.key(0, 0)).updateEntities(Map.of("frog", 4, "magma_cube", 5), true);
            }
            r = Detector.detect(mixed.chunks.values(), sigs, "overworld");
            check(r.stream().anyMatch(f -> f.signature().key.equals(other))
                    && r.stream().noneMatch(f -> f.signature().key.equals("dripstone")),
                    other + " z dripstone nie jest farmą dripstone", r);
        }
        World spikes = new World();
        for (int x = 0; x < 10; x++) {
            spikes.set(x, 64, 0, "pointed_dripstone").set(x, 63, 0, "dripstone_block").set(x, 63, 1, "piston")
                    .set(x, 62, 1, "hopper");
        }
        r = spikes.scan(false, 0).detect("dripstone");
        check(r.isEmpty(), "kolce dripstone do zabijania mobów to nie farma dripstone", r);

        World cave = new World();
        for (int x = 0; x < 48; x += 2) for (int z = 0; z < 48; z += 3) {
            cave.set(x, 30, z, "pointed_dripstone").set(x, 31, z, "dripstone_block").set(x, 32, z, "water");
        }
        cave.set(10, 20, 10, "hopper");
        r = cave.scan(false, 0).detect("dripstone");
        check(r.isEmpty(), "jaskinia dripstone z jednym hopperem to nie farma", r);

        // farma tuz obok jaskini
        for (int x = 70; x < 82; x++) {
            cave.set(x, 70, 20, "pointed_dripstone").set(x, 71, 20, "dripstone_block").set(x, 72, 20, "water")
                    .set(x, 66, 20, "cauldron").set(x, 65, 20, "hopper");
        }
        r = cave.scan(false, 0).detect("dripstone");
        check(r.size() == 1 && r.get(0).confidence() >= 50 && Math.abs(r.get(0).x() - 76) <= 4
                && Math.abs(r.get(0).z() - 20) <= 2 && Math.abs(r.get(0).y() - 68) <= 4,
                "farma obok jaskini: XYZ na mechanizmie, nie w jaskini", r);

        World border = new World();
        for (int x = 10; x < 22; x++) {
            border.set(x, 70, 5, "pointed_dripstone").set(x, 71, 5, "dripstone_block").set(x, 72, 5, "water")
                    .set(x, 66, 5, "cauldron");
        }
        r = border.scan(false, 0).detect("dripstone");
        check(r.size() == 1 && Math.abs(r.get(0).x() - 16) <= 3, "farma na granicy chunków to jeden spot", r);

        World village = new World();
        village.set(8, 64, 8, "bell").set(2, 64, 2, "chest").fill(3, 64, 3, 3, 64, 4, "white_bed")
                .fill(20, 64, 3, 20, 64, 4, "white_bed").set(21, 64, 8, "composter").set(40, 64, 3, "chest")
                .set(41, 64, 3, "furnace").fill(0, 63, 10, 30, 63, 10, "dirt_path");
        r = village.scan(false, 0).detect("base");
        check(r.isEmpty() || r.get(0).confidence() < 35, "wioska poniżej domyślnego progu 35%", r);

        World mine = new World();
        mine.fill(0, 20, 0, 30, 20, 0, "rail").fill(0, 21, 1, 12, 21, 1, "cobweb").fill(0, 20, 2, 12, 20, 2, "oak_fence")
                .set(5, 20, 5, "torch").set(9, 20, 5, "spawner");
        r = mine.scan(false, 0).detect("base");
        check(r.isEmpty(), "mineshaft to nie baza", r);

        Finding f = compactBase().scan(false, 0).detect("base").get(0);
        check(f.isIgnored(Set.of("base@1,0")) && !f.isIgnored(Set.of("base@5,0", "kelp@0,0")),
                "ukrycie działa mimo przesunięcia o chunk", List.of(f));

        if (failures > 0) System.exit(1);
    }
}
