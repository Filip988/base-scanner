package pl.filip.basescanner.client;

import java.util.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;

import pl.filip.basescanner.core.Mark;

/** Pamieta, gdzie ostatnio byli widziani gracze, i tworzy logout spoty po ich wyjsciu. */
final class Players {
    /** Gracz musial byc widziany najwyzej 3 s przed zniknieciem z listy. */
    private static final int RECENT_TICKS = 60;

    private record Seen(String name, String dimension, int x, int y, int z, long tick) {}

    private final Scanner scanner;
    private final Map<UUID, Seen> seen = new HashMap<>();
    private ClientLevel level;
    private long tick;

    Players(Scanner scanner) {
        this.scanner = scanner;
    }

    void tick(Minecraft mc) {
        tick++;
        if (mc.level != level) {
            level = mc.level;
            seen.clear();
        }
        if (level == null || mc.player == null || mc.getConnection() == null) return;
        Collection<UUID> online = mc.getConnection().getOnlinePlayerIds();
        // pusta lub niepelna lista (np. przy rozlaczaniu) nic nie znaczy
        if (!online.contains(mc.player.getUUID())) return;

        for (Player p : level.players()) {
            if (p == mc.player || !online.contains(p.getUUID())) continue;
            seen.put(p.getUUID(), new Seen(p.getGameProfile().name(), scanner.dimension,
                    p.blockPosition().getX(), p.blockPosition().getY(), p.blockPosition().getZ(), tick));
        }

        boolean changed = scanner.logouts.removeIf(m -> online.stream().anyMatch(id -> id.toString().equals(m.key())));
        Iterator<Map.Entry<UUID, Seen>> it = seen.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (online.contains(entry.getKey())) continue;
            Seen s = entry.getValue();
            if (tick - s.tick() <= RECENT_TICKS) {
                String id = entry.getKey().toString();
                scanner.logouts.removeIf(m -> m.key().equals(id));
                scanner.logouts.add(new Mark(s.dimension(), id, s.name(), 0xFF5555, s.x(), s.y(), s.z(), 0,
                        System.currentTimeMillis()));
                changed = true;
            }
            it.remove();
        }
        if (changed) scanner.saveMarks();
    }
}
