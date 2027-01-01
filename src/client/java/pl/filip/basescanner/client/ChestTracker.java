package pl.filip.basescanner.client;

import java.util.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import pl.filip.basescanner.core.Chests;

/** Zapamietuje zawartosc skrzyn, ktore gracz sam otworzyl. Niczego nie otwiera. */
final class ChestTracker {
    private final Scanner scanner;
    private long tick, usedAt = -100;
    private BlockPos used;
    private Screen open;
    private Chests.Chest snapshot;

    ChestTracker(Scanner scanner) {
        this.scanner = scanner;
    }

    void used(BlockPos pos) {
        used = pos.immutable();
        usedAt = tick;
    }

    private static String blockId(Minecraft mc, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(pos).getBlock()).getPath();
    }

    /** Ile miejsc ma dany pojemnik; pusta lista = nie pojemnik. */
    private static List<Integer> sizes(String id) {
        if (id.equals("chest") || id.equals("trapped_chest") || id.endsWith("_chest") && !id.equals("ender_chest")) {
            return List.of(27, 54);
        }
        if (id.equals("barrel") || id.endsWith("shulker_box")) return List.of(27);
        if (id.equals("hopper")) return List.of(5);
        if (id.equals("dispenser") || id.equals("dropper")) return List.of(9);
        return List.of();
    }

    void tick(Minecraft mc) {
        tick++;
        if (mc.level == null || mc.player == null) {
            open = null;
            snapshot = null;
            return;
        }
        Screen screen = mc.gui.screen();
        if (snapshot != null && screen != open) {
            scanner.chests.put(snapshot);
            scanner.saveChests();
            snapshot = null;
        }
        if (!(screen instanceof AbstractContainerScreen<?> container) || screen instanceof InventoryScreen) {
            open = null;
            return;
        }
        // tylko okno otwarte tuz po kliknieciu w pojemnik
        if (screen != open && (used == null || tick - usedAt > 40)) return;
        open = screen;

        BlockPos pos = used;
        String id = blockId(mc, pos);
        List<ItemStack> stacks = new ArrayList<>();
        int size = 0;
        for (Slot slot : container.getMenu().slots) {
            if (slot.container instanceof Inventory) continue;
            size++;
            if (!slot.getItem().isEmpty()) stacks.add(slot.getItem());
        }
        if (!sizes(id).contains(size)) return;

        // podwojna skrzynia: zawsze ten sam klucz, ktorakolwiek polowke otworzysz
        if (size == 54) {
            for (BlockPos other : List.of(pos.north(), pos.west())) {
                if (blockId(mc, other).equals(id)) pos = other;
            }
        }
        Map<String, Chests.Item> items = new LinkedHashMap<>();
        for (ItemStack stack : stacks) {
            String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            String name = stack.getHoverName().getString();
            items.merge(item + "/" + name, new Chests.Item(item, name, stack.getCount()),
                    (a, b) -> new Chests.Item(a.id(), a.name(), a.count() + b.count()));
        }
        snapshot = new Chests.Chest(scanner.dimension, pos.getX(), pos.getY(), pos.getZ(),
                System.currentTimeMillis(), new ArrayList<>(items.values()));
    }
}
