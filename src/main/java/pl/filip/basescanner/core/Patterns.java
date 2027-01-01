package pl.filip.basescanner.core;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Uklady blokow typowe dla farm. Wynik to sztuczne identyfikatory "~...". */
public final class Patterns {
    public interface Lookup { String id(int x, int y, int z); }

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final int[][] ALL = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
    private static final List<String> CROPS = List.of("wheat", "carrots", "potatoes", "beetroots", "nether_wart",
            "sugar_cane", "cactus", "farmland", "soul_sand", "torchflower_crop", "pitcher_crop");
    private static final List<String> PLANTS = List.of("bamboo", "sugar_cane", "kelp", "kelp_plant", "pumpkin", "melon");
    private static final List<String> PISTONS = List.of("piston", "sticky_piston");

    /** Bloki, od ktorych zaczyna sie sprawdzanie. */
    public static boolean triggers(String id) {
        return switch (id) {
            case "hopper", "piston", "sticky_piston", "pointed_dripstone", "creaking_heart" -> true;
            default -> isLiving(id);
        };
    }

    /** Wyposazenie, przy ktorym sprawdzamy dach i rozlana wode. */
    private static boolean isLiving(String id) {
        return id.equals("chest") || id.equals("trapped_chest") || id.equals("barrel") || id.equals("crafting_table")
                || id.equals("furnace") || id.equals("blast_furnace") || id.equals("smoker")
                || id.equals("enchanting_table") || id.equals("brewing_stand") || id.equals("ender_chest")
                || id.endsWith("_bed") || id.endsWith("shulker_box") || id.endsWith("anvil");
    }

    /** Woda ujeta w cos takiego to czesc farmy, a nie zalanie. */
    private static boolean isWaterWorks(String id) {
        return id.equals("hopper") || id.equals("farmland") || id.equals("soul_sand") || id.equals("kelp")
                || id.equals("kelp_plant") || id.endsWith("_sign") || id.endsWith("_trapdoor")
                || id.endsWith("glass") || id.endsWith("glass_pane") || id.endsWith("ice") || id.endsWith("_fence_gate");
    }

    private static boolean isAir(String id) {
        return id.equals("air") || id.equals("cave_air");
    }

    private static boolean spilledWater(Lookup world, int x, int y, int z) {
        if (!isWater(world.id(x, y, z))) return false;
        return !isWaterWorks(world.id(x, y - 1, z)) && !near(world, x, y, z, SIDES, Patterns::isWaterWorks);
    }

    private static boolean isWater(String id) {
        return id.equals("water") || id.equals("flowing_water");
    }

    private static boolean solid(Lookup world, int x, int y, int z) {
        String id = world.id(x, y, z);
        return !isAir(id) && !isWater(id);
    }

    /**
     * Woda rozlana po pomieszczeniu: plytka, nie w korycie ani przy elementach farmy.
     * Na otwartym terenie liczy sie tylko plynaca (jeziora to zrodla).
     */
    private static boolean loose(Lookup world, int x, int y, int z) {
        if (!spilledWater(world, x, y, z) || isWater(world.id(x, y - 1, z))) return false;
        if (solid(world, x + 1, y, z) && solid(world, x - 1, y, z)) return false;
        if (solid(world, x, y, z + 1) && solid(world, x, y, z - 1)) return false;
        if (world.id(x, y, z).equals("flowing_water")) return true;
        for (int up = 1; up <= 6; up++) if (solid(world, x, y + up, z)) return true;
        return false;
    }

    /** Pola rozlanej wody w poblizu wyposazenia (do 5 blokow w bok). */
    public static List<int[]> spill(String id, int x, int y, int z, Lookup world) {
        List<int[]> out = new ArrayList<>();
        if (!isLiving(id)) return out;
        for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) for (int dy = -1; dy <= 0; dy++) {
            if (loose(world, x + dx, y + dy, z + dz)) out.add(new int[]{x + dx, y + dy, z + dz});
        }
        return out;
    }

    public static List<String> at(String id, int x, int y, int z, boolean waterlogged, Lookup world) {
        List<String> out = new ArrayList<>(2);
        switch (id) {
            case "hopper" -> {
                if (CROPS.contains(world.id(x, y + 1, z)) || CROPS.contains(world.id(x, y + 2, z))) out.add("~hopper_under_crop");
                if (near(world, x, y, z, ALL, List.of("hopper", "chest", "trapped_chest", "barrel")::contains)) out.add("~hopper_storage");
            }
            case "piston", "sticky_piston" -> {
                if (near(world, x, y, z, ALL, "observer"::equals)) out.add("~observer_piston");
                if (near(world, x, y, z, SIDES, PLANTS::contains) || near(world, x, y + 1, z, SIDES, PLANTS::contains)) {
                    out.add("~piston_plant");
                }
                List<String> drip = List.of("pointed_dripstone", "dripstone_block");
                if (near(world, x, y, z, ALL, drip::contains)) out.add("~piston_drip");
            }
            case "pointed_dripstone" -> {
                // stalaktyt pod blokiem, nad ktorym stoi plyn
                String above = world.id(x, y + 2, z);
                if (PISTONS.stream().noneMatch(world.id(x, y + 1, z)::equals)
                        && (isWater(above) || above.equals("lava"))) out.add("~drip_source");
                for (int down = 1; down <= 10; down++) {
                    String below = world.id(x, y - down, z);
                    if (below.endsWith("cauldron")) { out.add("~drip_cauldron"); break; }
                    if (!below.equals("air") && !below.equals("cave_air")) break;
                }
            }
            case "creaking_heart" -> {
                for (int[] d : SIDES) {
                    if (world.id(x + 2 * d[0], y, z + 2 * d[2]).equals(id) || world.id(x + 3 * d[0], y, z + 3 * d[2]).equals(id)
                            || world.id(x + d[0], y, z + d[2]).equals(id)) {
                        out.add("~heart_row");
                        break;
                    }
                }
            }
            default -> {
                boolean wet = waterlogged || spilledWater(world, x, y + 1, z);
                for (int[] d : SIDES) wet |= spilledWater(world, x + d[0], y, z + d[2]);
                if (wet) out.add("~wet");
                for (int up = 1; up <= 6; up++) {
                    String above = world.id(x, y + up, z);
                    if (!isAir(above) && !isWater(above) && !above.equals("lava")) {
                        out.add("~roofed");
                        break;
                    }
                }
            }
        }
        return out;
    }

    private static boolean near(Lookup world, int x, int y, int z, int[][] sides, Predicate<String> match) {
        for (int[] d : sides) if (match.test(world.id(x + d[0], y + d[1], z + d[2]))) return true;
        return false;
    }
}
