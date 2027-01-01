package pl.filip.basescanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.client.KeyMapping;

public class BaseScannerClient implements ClientModInitializer {
    /** Klawisz otwierajacy i zamykajacy mape. */
    static KeyMapping openKey;

    @Override
    public void onInitializeClient() {
        Scanner scanner = new Scanner();
        Players players = new Players(scanner);
        ChestTracker chestTracker = new ChestTracker(scanner);
        Hud hud = new Hud(scanner);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("basescanner", "hud"), hud::draw);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide()) chestTracker.used(hit.getBlockPos());
            return InteractionResult.PASS;
        });
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.basescanner.open",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_K, KeyMapping.Category.MISC));

        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) ->
                scanner.onChunkLoad(level, chunk.getPos().x(), chunk.getPos().z()));
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) ->
                scanner.onChunkUnload(chunk.getPos().x(), chunk.getPos().z()));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            scanner.tick(mc);
            players.tick(mc);
            chestTracker.tick(mc);
            hud.tick(mc);
            WorldMarkers.tick(mc, scanner);
            while (openKey.consumeClick()) {
                if (mc.level != null && mc.gui.screen() == null) mc.gui.setScreen(new MapScreen(scanner));
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            scanner.save();
            scanner.saveSettings();
        });
    }
}
