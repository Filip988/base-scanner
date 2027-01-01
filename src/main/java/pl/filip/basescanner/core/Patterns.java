package pl.filip.basescanner.core;

import java.util.ArrayList;
import java.util.List;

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
            default -> false;
        };
    }

    public static List<String> at(String id, int x, int y, int z, Lookup world) {
        List<String> out = new ArrayList<>(2);
        switch (id) {
            case "hopper" -> {
                if (CROPS.contains(world.id(x, y + 1, z)) || CROPS.contains(world.id(x, y + 2, z))) out.add("~hopper_under_crop");
                if (near(world, x, y, z, ALL, List.of("hopper", "chest", "trapped_chest", "barrel"))) out.add("~hopper_storage");
            }
            case "piston", "sticky_piston" -> {
                if (near(world, x, y, z, ALL, List.of("observer"))) out.add("~observer_piston");
                if (near(world, x, y, z, SIDES, PLANTS) || near(world, x, y + 1, z, SIDES, PLANTS)) out.add("~piston_plant");
            }
            case "pointed_dripstone" -> {
                // stalaktyt pod blokiem, nad ktorym stoi plyn
                String above = world.id(x, y + 2, z);
                if (PISTONS.stream().noneMatch(world.id(x, y + 1, z)::equals)
                        && (above.equals("water") || above.equals("lava"))) out.add("~drip_source");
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
            default -> { }
        }
        return out;
    }

    private static boolean near(Lookup world, int x, int y, int z, int[][] sides, List<String> ids) {
        for (int[] d : sides) if (ids.contains(world.id(x + d[0], y + d[1], z + d[2]))) return true;
        return false;
    }
}
