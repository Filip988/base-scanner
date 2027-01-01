package pl.filip.basescanner.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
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
    private static final int RESCAN_TICKS = 100;

    private record Info(String id, int hash, boolean waterlogged) {}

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
    final Settings settings;
    final List<Mark> favorites = new ArrayList<>();
    final List<Mark> logouts = new ArrayList<>();
    private final Set<String> notified = new HashSet<>();
    final Chests chests = new Chests();
    /** Cel prowadzenia (strzalka na ekranie); null = brak. */
    Mark target;
    private int ticks;

    Scanner() {
        signatures = loadSignatures();
        settings = Settings.load(dir.resolve("settings.properties"));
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
            String current = Files.readString(file);
            // stary plik nie zawiera nowych regul: odkladamy go i zapisujemy aktualny
            if (!current.startsWith(builtin.substring(0, builtin.indexOf('\n')).strip())) {
                Files.copy(file, dir.resolve("signatures.old.txt"), StandardCopyOption.REPLACE_EXISTING);
                Files.writeString(file, builtin);
                return Signature.parse(builtin);
            }
            try {
                return Signature.parse(current);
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
        if (level == null || mc.player == null || !settings.scanEnabled) return;
        ticks++;

        if (ticks % RESCAN_TICKS == 0) {
            int px = mc.player.blockPosition().getX() >> 4, pz = mc.player.blockPosition().getZ() >> 4;
            for (int dx = -settings.rescanRadius; dx <= settings.rescanRadius; dx++)
                for (int dz = -settings.rescanRadius; dz <= settings.rescanRadius; dz++) queue.add(ChunkData.key(px + dx, pz + dz));
        }

        long end = System.nanoTime() + settings.scanMillis * 1_000_000L;
        Iterator<Long> it = queue.iterator();
        while (it.hasNext() && System.nanoTime() < end) {
            long key = it.next();
            it.remove();
            scan((int) (key >> 32), (int) key);
        }

        if (ticks % 40 == 0) scanEntities(mc);
        if (ticks % 200 == 0 && settings.notifications) notifyNew(mc);
        if (ticks % 2400 == 0) save();
    }

    // --- skanowanie ---

    private Optional<Info> classify(BlockState state) {
        Optional<Info> cached = cache.get(state);
        if (cached == null) {
            String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            cached = signatures.stream().anyMatch(s -> s.usesBlock(id))
                    ? Optional.of(new Info(id, state.toString().hashCode(), state.toString().contains("waterlogged=true")))
                    : Optional.empty();
            cache.put(state, cached);
        }
        return cached;
    }

    private String blockId(int x, int y, int z) {
        BlockState state = level.getBlockState(new BlockPos(x, y, z));
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return id.equals("water") && !state.getFluidState().isSource() ? "flowing_water" : id;
    }

    private boolean inDripstoneCaves(int x, int y, int z) {
        return level.getBiome(new BlockPos(x, y, z)).unwrapKey()
                .map(key -> key.identifier().getPath().equals("dripstone_caves")).orElse(false);
    }

    private void scan(int cx, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null) return;

        ChunkScan result = new ChunkScan();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            // szybkie odrzucenie calej sekcji po palecie blokow
            if (section.hasOnlyAir() || !section.maybeHas(st -> classify(st).isPresent())) continue;
            int baseY = level.getMinY() + i * 16;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState state = section.getBlockState(x, y, z);
                Optional<Info> info = classify(state);
                if (info.isEmpty()) continue;
                int wx = cx * 16 + x, wy = baseY + y, wz = cz * 16 + z;
                String id = info.get().id();
                result.add(id, wx, wy, wz, info.get().hash(), info.get().waterlogged(), this::blockId);
                if (id.equals("pointed_dripstone") && inDripstoneCaves(wx, wy, wz)) {
                    result.found.computeIfAbsent("~cave_biome", k -> new ChunkData.Stat()).add(wx, wy, wz, 0);
                }
            }
        }
        Map<String, ChunkData.Stat> found = result.found;

        long key = ChunkData.key(cx, cz);
        ChunkData chunkData = data.computeIfAbsent(key, k -> new ChunkData(cx, cz));
        chunkData.update(found, !scannedSinceLoad.add(key));
        terrain(chunkData);
    }

    private void terrain(ChunkData chunkData) {
        boolean nether = dimension.equals("the_nether");
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int n = ChunkData.CELLS, step = 16 / n;
        for (int i = 0; i < n * n; i++) {
            int x = chunkData.cx * 16 + (i % n) * step + 1, z = chunkData.cz * 16 + (i / n) * step + 1;
            int y;
            if (nether) {
                // pod bedrockowym dachem: pierwsze powietrze, potem pierwsza podloga
                y = 100;
                while (y > 5 && !level.getBlockState(pos.set(x, y, z)).isAir()) y--;
                while (y > 5 && level.getBlockState(pos.set(x, y, z)).isAir()) y--;
            } else {
                y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            }
            // szklo i podobne nie maja koloru na mapie, wiec schodzimy nizej
            int color = 0;
            for (int down = 0; down < 64 && color == 0 && y - down >= level.getMinY(); down++) {
                pos.set(x, y - down, z);
                color = level.getBlockState(pos).getMapColor(level, pos).col;
            }
            // brak koloru (dane jeszcze nie dotarly) nie kasuje tego, co juz mamy
            if (color != 0) {
                chunkData.terrain[i] = color;
                chunkData.heights[i] = (short) y;
            }
        }
    }

    /** Okienko w rogu dla kazdego nowego mocnego wyniku w poblizu. */
    private void notifyNew(Minecraft mc) {
        int px = mc.player.blockPosition().getX() >> 4, pz = mc.player.blockPosition().getZ() >> 4;
        List<ChunkData> near = new ArrayList<>();
        for (int dx = -12; dx <= 12; dx++) for (int dz = -12; dz <= 12; dz++) {
            ChunkData c = data.get(ChunkData.key(px + dx, pz + dz));
            if (c != null) near.add(c);
        }
        for (Finding f : Detector.detect(near, signatures, dimension)) {
            if (f.signature().structure || f.confidence() < settings.notifyConfidence
                    || settings.hiddenTypes.contains(f.signature().key)
                    || settings.mutedTypes.contains(f.signature().key)
                    || (settings.hideBroken && f.status() == Finding.Status.BROKEN)
                    || f.isIgnored(ignored) || notified.stream().anyMatch(f::matchesId)) continue;
            notified.add(f.id());
            Hud.toast(f.signature().name + " " + f.confidence() + "%",
                    "X " + f.x() + "  Z " + f.z() + "  " + f.statusName(), f.signature().color);
        }
    }

    // --- prowadzenie i ocena ---

    void guideTo(String dim, String name, int color, int x, int y, int z) {
        target = new Mark(dim, "target", name, color, x, y, z, 0, System.currentTimeMillis());
    }

    /** Dopisuje ocene trafienia do pliku, ktory mozna wyslac autorowi (bez adresu serwera i wspolrzednych). */
    void feedback(Finding f, boolean correct) {
        StringJoiner counts = new StringJoiner(",");
        f.counts().forEach((id, n) -> counts.add(id + "=" + n));
        String line = String.join("\t", correct ? "TRAFIONE" : "BLAD", f.signature().key, "" + f.confidence(),
                "" + f.activity(), f.status().name(), counts.toString()) + "\n";
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("oceny.tsv"), line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOG.warn("Nie mozna zapisac oceny", e);
        }
    }

    void saveChests() {
        if (worldDir == null) return;
        try {
            chests.save(worldDir.resolve("chests.tsv"));
        } catch (IOException e) {
            LOG.warn("Nie mozna zapisac skrzyn", e);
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
        favorites.clear();
        logouts.clear();
        notified.clear();
        chests.clear();
        target = null;
        if (next == null) { worldDir = null; return; }

        String server = "nieznany";
        if (mc.getSingleplayerServer() != null) server = "sp-" + mc.getSingleplayerServer().getWorldData().getLevelName();
        else if (mc.getCurrentServer() != null) server = mc.getCurrentServer().ip;
        worldDir = dir.resolve("data").resolve(server.replaceAll("[^A-Za-z0-9._-]", "_"));
        dimension = next.dimension().identifier().getPath();
        data = load(dimension);
        favorites.addAll(Mark.load(worldDir.resolve("favorites.tsv")));
        logouts.addAll(Mark.load(worldDir.resolve("logouts.tsv")));
        chests.load(worldDir.resolve("chests.tsv"));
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

    /** Przywraca nic nie psujac: dodaje do ulubionych tylko, jesli jeszcze go tam nie ma. */
    void addFavorite(String dim, Finding f) {
        if (favoriteOf(dim, f) == null) toggleFavorite(dim, f);
    }

    void logDebug(Finding f) {
        LOG.info("spot {} {}% {} xyz={} {} {} | {} | {}", f.signature().key, f.confidence(), f.status(),
                f.x(), f.y(), f.z(), String.join("; ", f.debug()), String.join("; ", f.reasons()));
    }

    Mark favoriteOf(String dim, Finding f) {
        for (Mark m : favorites) if (m.sameSpot(dim, f.signature().key, f.x(), f.z())) return m;
        return null;
    }

    void toggleFavorite(String dim, Finding f) {
        Mark existing = favoriteOf(dim, f);
        if (existing != null) favorites.remove(existing);
        else favorites.add(new Mark(dim, f.signature().key, f.signature().name, f.signature().color,
                f.x(), f.y(), f.z(), f.confidence(), System.currentTimeMillis()));
        saveMarks();
    }

    void saveMarks() {
        if (worldDir == null) return;
        try {
            Mark.save(worldDir.resolve("favorites.tsv"), favorites);
            Mark.save(worldDir.resolve("logouts.tsv"), logouts);
        } catch (IOException e) {
            LOG.warn("Nie mozna zapisac punktow", e);
        }
    }

    void saveSettings() {
        try {
            settings.save(dir.resolve("settings.properties"));
        } catch (IOException e) {
            LOG.warn("Nie mozna zapisac ustawien", e);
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
