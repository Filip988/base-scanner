package pl.filip.basescanner.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import pl.filip.basescanner.core.*;

/** Skanuje po kawalku to, co gra i tak ma zaladowane. Wszystko na watku klienta. */
final class Scanner {
    private static final Logger LOG = LoggerFactory.getLogger("basescanner");
    private static final long BUDGET_NANOS = 3_000_000;
    private static final int RESCAN_TICKS = 100;
    private static final int RESCAN_RADIUS = 6;

    private record Info(String id, int hash) {}

    private final Path dir = FabricLoader.getInstance().getConfigDir().resolve("basescanner");
    final List<Signature> signatures;
    private final Map<BlockState, Optional<Info>> cache = new IdentityHashMap<>();
    private final LinkedHashSet<Long> queue = new LinkedHashSet<>();
    private final Set<Long> scannedSinceLoad = new HashSet<>();

    Map<Long, ChunkData> data = new HashMap<>();
    final Set<String> ignored = new HashSet<>();
    private ClientLevel level;
    private Path worldDir;
    String dimension = "overworld";
    boolean enabled = true;
    private int ticks;

    Scanner() {
        signatures = loadSignatures();
    }

    private List<Signature> loadSignatures() {
        try (InputStream in = Scanner.class.getResourceAsStream("/signatures.txt")) {
            String builtin = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Path file = dir.resolve("signatures.txt");
            if (!Files.exists(file)) {
                Files.createDirectories(dir);
                Files.writeString(file, builtin);
                return Signature.parse(builtin);
            }
            try {
                return Signature.parse(Files.readString(file));
            } catch (RuntimeException e) {
                LOG.error("Blad w {}, uzywam wbudowanych sygnatur", file, e);
                return Signature.parse(builtin);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Nie mozna wczytac sygnatur", e);
        }
    }

    // --- zdarzenia ---

    void onChunkLoad(ClientLevel chunkLevel, int cx, int cz) {
        switchLevel(Minecraft.getInstance(), chunkLevel);
        queue.add(ChunkData.key(cx, cz));
    }

    void onChunkUnload(int cx, int cz) {
        queue.remove(ChunkData.key(cx, cz));
        scannedSinceLoad.remove(ChunkData.key(cx, cz));
    }

    void tick(Minecraft mc) {
        if (mc.level != level) switchLevel(mc, mc.level);
        if (level == null || mc.player == null || !enabled) return;
        ticks++;

        if (ticks % RESCAN_TICKS == 0) {
            int px = mc.player.blockPosition().getX() >> 4, pz = mc.player.blockPosition().getZ() >> 4;
            for (int dx = -RESCAN_RADIUS; dx <= RESCAN_RADIUS; dx++)
                for (int dz = -RESCAN_RADIUS; dz <= RESCAN_RADIUS; dz++) queue.add(ChunkData.key(px + dx, pz + dz));
        }

        long end = System.nanoTime() + BUDGET_NANOS;
        Iterator<Long> it = queue.iterator();
        while (it.hasNext() && System.nanoTime() < end) {
            long key = it.next();
            it.remove();
            scan((int) (key >> 32), (int) key);
        }

        if (ticks % 40 == 0) scanEntities(mc);
        if (ticks % 2400 == 0) save();
    }

    // --- skanowanie ---

    private Optional<Info> classify(BlockState state) {
        Optional<Info> cached = cache.get(state);
        if (cached == null) {
            String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            cached = signatures.stream().anyMatch(s -> s.usesBlock(id))
                    ? Optional.of(new Info(id, state.toString().hashCode())) : Optional.empty();
            cache.put(state, cached);
        }
        return cached;
    }

    private void scan(int cx, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null) return;

        Map<String, ChunkData.Stat> found = new HashMap<>();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            // szybkie odrzucenie calej sekcji po palecie blokow
            if (section.hasOnlyAir() || !section.maybeHas(s -> classify(s).isPresent())) continue;
            int baseY = level.getMinY() + i * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                Optional<Info> info = classify(section.getBlockState(x, y, z));
                if (info.isPresent()) {
                    found.computeIfAbsent(info.get().id(), k -> new ChunkData.Stat())
                            .add(cx * 16 + x, baseY + y, cz * 16 + z, info.get().hash());
                }
            }
        }

        long key = ChunkData.key(cx, cz);
        ChunkData chunkData = data.computeIfAbsent(key, k -> new ChunkData(cx, cz));
        chunkData.update(found, !scannedSinceLoad.add(key));
        terrain(chunkData);
    }

    private void terrain(ChunkData chunkData) {
        boolean nether = dimension.equals("the_nether");
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 16; i++) {
            int x = chunkData.cx * 16 + (i % 4) * 4 + 2, z = chunkData.cz * 16 + (i / 4) * 4 + 2;
            int y;
            if (nether) {
                // pod bedrockowym dachem: pierwsze powietrze, potem pierwsza podloga
                y = 100;
                while (y > 5 && !level.getBlockState(pos.set(x, y, z)).isAir()) y--;
                while (y > 5 && level.getBlockState(pos.set(x, y, z)).isAir()) y--;
            } else {
                y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            }
            pos.set(x, y, z);
            chunkData.terrain[i] = level.getBlockState(pos).getMapColor(level, pos).col;
        }
    }

    private void scanEntities(Minecraft mc) {
        Map<Long, Map<String, Integer>> byChunk = new HashMap<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity == mc.player) continue;
            String id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
            if (id.equals("player")) continue;
            BlockPos p = entity.blockPosition();
            byChunk.computeIfAbsent(ChunkData.key(p.getX() >> 4, p.getZ() >> 4), k -> new HashMap<>())
                    .merge(id, 1, Integer::sum);
        }
        BlockPos me = mc.player.blockPosition();
        for (long key : scannedSinceLoad) {
            ChunkData c = data.get(key);
            if (c == null) continue;
            boolean close = Math.abs((me.getX() >> 4) - c.cx) <= 2 && Math.abs((me.getZ() >> 4) - c.cz) <= 2;
            c.updateEntities(byChunk.getOrDefault(key, Map.of()), close);
        }
    }

    // --- zapis ---

    private void switchLevel(Minecraft mc, ClientLevel next) {
        if (next == level) return;
        save();
        level = next;
        queue.clear();
        scannedSinceLoad.clear();
        data = new HashMap<>();
        ignored.clear();
        if (next == null) { worldDir = null; return; }

        String server = "nieznany";
        if (mc.getSingleplayerServer() != null) server = "sp-" + mc.getSingleplayerServer().getWorldData().getLevelName();
        else if (mc.getCurrentServer() != null) server = mc.getCurrentServer().ip;
        worldDir = dir.resolve("data").resolve(server.replaceAll("[^A-Za-z0-9._-]", "_"));
        dimension = next.dimension().identifier().getPath();
        data = load(dimension);
        try {
            Path file = worldDir.resolve("ignored.txt");
            if (Files.exists(file)) ignored.addAll(Files.readAllLines(file));
        } catch (IOException e) {
            LOG.warn("Nie mozna wczytac listy ukrytych", e);
        }
    }

    Map<Long, ChunkData> load(String dim) {
        if (worldDir == null) return new HashMap<>();
        try {
            return Store.load(worldDir.resolve(dim + ".dat"));
        } catch (IOException | RuntimeException e) {
            LOG.error("Nie mozna wczytac danych {}", dim, e);
            // nie nadpisujemy uszkodzonego pliku
            try {
                Path file = worldDir.resolve(dim + ".dat");
                Files.move(file, file.resolveSibling(dim + ".dat.uszkodzony"));
            } catch (IOException ignoredError) {
                LOG.warn("Nie mozna odlozyc uszkodzonego pliku", ignoredError);
            }
            return new HashMap<>();
        }
    }

    void save() {
        if (worldDir == null || data.isEmpty()) return;
        try {
            Store.save(worldDir.resolve(dimension + ".dat"), data.values());
        } catch (IOException e) {
            LOG.error("Nie mozna zapisac danych", e);
        }
    }

    void ignore(String findingId) {
        ignored.add(findingId);
        if (worldDir == null) return;
        try {
            Files.createDirectories(worldDir);
            Files.write(worldDir.resolve("ignored.txt"), ignored);
        } catch (IOException e) {
            LOG.warn("Nie mozna zapisac listy ukrytych", e);
        }
    }

    void unignoreAll() {
        ignored.clear();
        if (worldDir == null) return;
        try {
            Files.deleteIfExists(worldDir.resolve("ignored.txt"));
        } catch (IOException e) {
            LOG.warn("Nie mozna usunac listy ukrytych", e);
        }
    }
}
