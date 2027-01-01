package pl.filip.basescanner.client;

import java.util.*;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.player.Player;

import pl.filip.basescanner.core.*;

/** Mapa: filtry po lewej, mapa w srodku, ranking i ulubione po prawej. */
final class MapScreen extends UiScreen {
    private static final int LEFT = 124, RIGHT = 142, ROW = 27;
    private static final String[] DIMENSIONS = {"overworld", "the_nether", "the_end"};
    private static final String[] DIMENSION_NAMES = {"Ziemia", "Nether", "End"};

    private static boolean favoritesTab, structuresTab;

    private final Scanner scanner;
    private final Settings settings;
    private String viewDim;
    private Map<Long, ChunkData> viewData;
    private List<Finding> all = List.of(), shown = List.of(), structures = List.of();
    private Finding selected;
    private Mark selectedMark;
    /** Zaznaczone prawym przyciskiem (identyfikatory spotow / ulubione). */
    private final Set<String> markedSpots = new LinkedHashSet<>();
    private final Set<Mark> markedFavorites = new LinkedHashSet<>();
    private Finding hoveredRow, lastHoveredRow;
    private boolean detailsCollapsed;
    private double centerX, centerZ;
    private boolean dragging, centered;
    private int listScroll;
    private long lastDetect;

    MapScreen(Scanner scanner) {
        super("Base Scanner");
        this.scanner = scanner;
        this.settings = scanner.settings;
        this.viewDim = scanner.dimension;
        this.viewData = scanner.data;
    }

    @Override
    protected boolean closesWithToggleKey() {
        return true;
    }

    @Override
    protected void closeAll() {
        scanner.saveSettings();
        super.closeAll();
    }

    @Override
    public void onClose() {
        scanner.saveSettings();
        super.onClose();
    }

    private boolean here() {
        return viewDim.equals(scanner.dimension) && minecraft.player != null;
    }

    private void refresh() {
        if (System.currentTimeMillis() - lastDetect >= 3000) {
            lastDetect = System.currentTimeMillis();
            if (viewDim.equals(scanner.dimension)) viewData = scanner.data;
            all = Detector.detect(viewData.values(), scanner.signatures, viewDim);
            // karta ma pokazywac swiezy wynik tego samego obiektu
            if (selected != null) {
                String id = selected.id();
                selected = all.stream().filter(f -> f.matchesId(id)).findFirst().orElse(selected);
            }
        }
        double px = here() ? minecraft.player.getX() : Double.NaN, pz = here() ? minecraft.player.getZ() : Double.NaN;
        shown = settings.apply(all, scanner.ignored, px, pz);
        structures = settings.structures(all, px, pz);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        beginFrame(mx, my);
        if (!centered && minecraft.player != null) {
            centerOnPlayer();
            centered = true;
        }
        refresh();
        drawMap(g);
        hoveredRow = null;
        drawFilters(g);
        drawList(g);
        lastHoveredRow = hoveredRow;
        if (selected != null || selectedMark != null) drawDetails(g);
    }

    private void centerOnPlayer() {
        centerX = minecraft.player.getX();
        centerZ = minecraft.player.getZ();
    }

    private int screenX(double worldX) {
        return (int) Math.floor(LEFT + (width - LEFT - RIGHT) / 2.0 + (worldX - centerX) * settings.zoom);
    }

    private int screenY(double worldZ) {
        return (int) Math.floor(height / 2.0 + (worldZ - centerZ) * settings.zoom);
    }

    // --- mapa ---

    private int cellColor(ChunkData c, int x, int z) {
        int n = ChunkData.CELLS, color = c.terrain[z * n + x];
        if (color == 0) return 0;
        // lekko przygaszone kolory, zeby znaczniki sie wybijaly
        double light = 0.78;
        if (settings.shading) {
            int other = z > 0 ? z - 1 : z + 1;
            int diff = c.heights[z * n + x] - c.heights[other * n + x];
            if (z == 0) diff = -diff;
            light += Math.max(-0.16, Math.min(0.16, diff * 0.05));
        }
        int r = (int) (((color >> 16) & 255) * light), gr = (int) (((color >> 8) & 255) * light);
        int b = (int) ((color & 255) * light);
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }

    private void drawTerrain(GuiGraphicsExtractor g) {
        double chunkPx = 16 * settings.zoom;
        // mniej szczegolow przy oddaleniu, zeby nie bylo zaciec
        int cells = chunkPx >= 24 ? 8 : chunkPx >= 12 ? 4 : chunkPx >= 7 ? 2 : 1;
        int block = 16 / cells, skip = ChunkData.CELLS / cells;
        for (ChunkData c : viewData.values()) {
            int sx = screenX(c.cx * 16), sy = screenY(c.cz * 16);
            if (sx > width - RIGHT || sy > height || sx + chunkPx < LEFT || sy + chunkPx < 0) continue;
            for (int z = 0; z < cells; z++) {
                int y0 = screenY(c.cz * 16 + z * block), y1 = screenY(c.cz * 16 + (z + 1) * block);
                // sasiednie pola w tym samym kolorze laczymy w jeden prostokat
                int start = 0, color = cellColor(c, 0, z * skip);
                for (int x = 1; x <= cells; x++) {
                    int next = x < cells ? cellColor(c, x * skip, z * skip) : 1;
                    if (next == color) continue;
                    if (color != 0) g.fill(screenX(c.cx * 16 + start * block), y0, screenX(c.cx * 16 + x * block), y1, color);
                    start = x;
                    color = next;
                }
            }
        }
    }

    private void drawGrid(GuiGraphicsExtractor g) {
        int step = settings.zoom >= 1 ? 64 : settings.zoom >= 0.3 ? 256 : 1024;
        double halfW = (width - LEFT - RIGHT) / 2.0 / settings.zoom, halfH = height / 2.0 / settings.zoom;
        for (long x = Math.floorDiv((long) (centerX - halfW), step) * step; x <= centerX + halfW; x += step) {
            g.fill(screenX(x), 0, screenX(x) + 1, height, 0x30FFFFFF);
        }
        for (long z = Math.floorDiv((long) (centerZ - halfH), step) * step; z <= centerZ + halfH; z += step) {
            g.fill(LEFT, screenY(z), width - RIGHT, screenY(z) + 1, 0x30FFFFFF);
        }
    }

    private boolean onMap(int sx, int sy) {
        return sx > LEFT - 8 && sx < width - RIGHT + 8 && sy > -8 && sy < height + 8;
    }

    private void marker(GuiGraphicsExtractor g, int sx, int sy, int r, int color, boolean highlight) {
        g.fill(sx - r - 1, sy - r - 1, sx + r + 1, sy + r + 1, highlight ? 0xFFFFFFFF : 0xFF000000);
        g.fill(sx - r, sy - r, sx + r, sy + r, 0xFF000000 | color);
    }

    private void drawMap(GuiGraphicsExtractor g) {
        int x0 = LEFT, x1 = width - RIGHT;
        g.fill(x0, 0, x1, height, 0xFF0D0F15);
        g.enableScissor(x0, 0, x1, height);
        drawTerrain(g);
        if (settings.grid) drawGrid(g);

        String tooltip = null;
        // struktury: romby z litera, pod spotami
        for (Finding f : structures) {
            int sx = screenX(f.x()), sy = screenY(f.z());
            if (!onMap(sx, sy)) continue;
            boolean active = f.equals(selected);
            diamond(g, sx, sy, active ? 8 : 7, active ? 0xFFFFFFFF : 0xFF000000);
            diamond(g, sx, sy, active ? 6 : 5, 0xFF000000 | f.signature().color);
            String letter = f.signature().name.substring(0, 1);
            g.text(font, letter, sx - font.width(letter) / 2, sy - 4, 0xFF000000, false);
            clickable(sx - 7, sy - 7, 14, 14, () -> select(f));
            if (over(sx - 7, sy - 7, 14, 14)) tooltip = f.signature().name + " " + f.confidence() + "%";
        }
        // najlepsze rysujemy na koncu, zeby byly na wierzchu
        for (int i = shown.size() - 1; i >= 0; i--) {
            Finding f = shown.get(i);
            int sx = screenX(f.x()), sy = screenY(f.z());
            if (!onMap(sx, sy)) continue;
            marker(g, sx, sy, f.equals(selected) ? 4 : 3, f.signature().color, f.equals(selected));
            if (f.status() == Finding.Status.BROKEN) {
                for (int k = -3; k <= 2; k++) g.fill(sx + k, sy + k, sx + k + 1, sy + k + 1, 0xFF000000);
            }
            if (settings.labels && settings.zoom >= 0.5) g.text(font, f.confidence() + "%", sx + 6, sy - 4, TEXT, true);
            clickable(sx - 5, sy - 5, 10, 10, () -> select(f));
            if (over(sx - 5, sy - 5, 10, 10)) tooltip = f.signature().name + " " + f.confidence() + "%";
        }
        // ulubione widac zawsze, niezaleznie od filtrow
        for (Mark m : scanner.favorites) {
            if (!m.dimension().equals(viewDim)) continue;
            int sx = screenX(m.x()), sy = screenY(m.z());
            if (!onMap(sx, sy)) continue;
            marker(g, sx, sy, 5, 0xFFD23F, m.equals(selectedMark));
            g.text(font, "★", sx - 3, sy - 4, 0xFF000000, false);
            clickable(sx - 6, sy - 6, 12, 12, () -> select(m));
            if (over(sx - 6, sy - 6, 12, 12)) tooltip = "★ " + m.name() + " " + m.value() + "%";
        }
        if (settings.showLogouts) {
            for (Mark m : scanner.logouts) {
                if (!m.dimension().equals(viewDim)) continue;
                int sx = screenX(m.x()), sy = screenY(m.z());
                if (!onMap(sx, sy)) continue;
                g.fill(sx - 5, sy - 5, sx + 5, sy + 5, 0xC0000000);
                g.text(font, "x", sx - 2, sy - 5, 0xFFFF5555, false);
                if (settings.playerNames) g.text(font, m.name(), sx + 7, sy - 4, 0xFFFF8888, true);
                clickable(sx - 5, sy - 5, 10, 10, () -> select(m));
                if (over(sx - 5, sy - 5, 10, 10)) tooltip = "Logout: " + m.name() + ", " + ago(m.time());
            }
        }
        if (settings.showPlayers && here()) {
            for (Player p : minecraft.level.players()) {
                if (p == minecraft.player) continue;
                int sx = screenX(p.getX()), sy = screenY(p.getZ());
                if (!onMap(sx, sy)) continue;
                marker(g, sx, sy, 2, 0xFF8A3D, false);
                String name = p.getGameProfile().name();
                if (settings.playerNames) g.text(font, name, sx + 5, sy - 4, 0xFFFFB37A, true);
                if (over(sx - 4, sy - 4, 8, 8)) tooltip = name + " (Y " + p.blockPosition().getY() + ")";
            }
        }
        for (Finding f : shown) {
            if (isMarked(f)) ring(g, screenX(f.x()), screenY(f.z()), 7, 0xFFFFFFFF);
        }
        if (lastHoveredRow != null) ring(g, screenX(lastHoveredRow.x()), screenY(lastHoveredRow.z()), 10, 0xFF00E5FF);
        Mark target = scanner.target;
        if (target != null && target.dimension().equals(viewDim)) {
            int sx = screenX(target.x()), sy = screenY(target.z());
            if (here()) line(g, screenX(minecraft.player.getX()), screenY(minecraft.player.getZ()), sx, sy, 0xC000E5FF);
            diamond(g, sx, sy, 4, 0xFF00E5FF);
        }
        if (here()) drawSelf(g);
        g.disableScissor();
        drawOverlay(g, tooltip);
    }

    /** Strzalka w kierunku patrzenia z pulsujacym pierscieniem. */
    private void drawSelf(GuiGraphicsExtractor g) {
        int sx = screenX(minecraft.player.getX()), sy = screenY(minecraft.player.getZ());
        double phase = (System.currentTimeMillis() % 1500) / 1500.0;
        int r = 8 + (int) (phase * 10), alpha = (int) (220 * (1 - phase));
        int ring = alpha << 24 | 0x00E5FF;
        g.fill(sx - r, sy - r, sx + r, sy - r + 1, ring);
        g.fill(sx - r, sy + r - 1, sx + r, sy + r, ring);
        g.fill(sx - r, sy - r + 1, sx - r + 1, sy + r - 1, ring);
        g.fill(sx + r - 1, sy - r + 1, sx + r, sy + r - 1, ring);

        g.pose().pushMatrix();
        g.pose().translate((float) sx, (float) sy);
        g.pose().rotate((float) Math.toRadians(minecraft.player.getYRot() + 180));
        // czarny obrys, potem jasny srodek; kazdy wiersz trojkata jest szerszy
        for (int row = -9; row <= 7; row++) {
            int half = (row + 9) / 2;
            g.fill(-half - 1, row, half + 1, row + 1, 0xFF000000);
        }
        for (int row = -7; row <= 5; row++) {
            int half = (row + 7) / 2;
            g.fill(-half, row, half, row + 1, 0xFF00E5FF);
        }
        g.pose().popMatrix();
    }

    private void ring(GuiGraphicsExtractor g, int cx, int cy, int r, int color) {
        if (!onMap(cx, cy) || cx - r < LEFT || cx + r > width - RIGHT) return;
        g.fill(cx - r, cy - r, cx + r, cy - r + 1, color);
        g.fill(cx - r, cy + r - 1, cx + r, cy + r, color);
        g.fill(cx - r, cy - r, cx - r + 1, cy + r, color);
        g.fill(cx + r - 1, cy - r, cx + r, cy + r, color);
    }

    private boolean isMarked(Finding f) {
        return markedSpots.stream().anyMatch(f::matchesId);
    }

    private void toggleMark(Finding f) {
        if (!markedSpots.removeIf(f::matchesId)) markedSpots.add(f.id());
    }

    /** Srodkuje tak, zeby punktu nie zaslaniala karta szczegolow. */
    private void centerOn(int x, int z) {
        centerX = x;
        centerZ = z + (detailsCollapsed ? 0 : height / 5.0 / settings.zoom);
    }

    private void diamond(GuiGraphicsExtractor g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int half = r - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
    }

    /** Linia przerywana. */
    private void line(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
        double length = Math.hypot(x1 - x0, y1 - y0);
        for (double d = 0; d < Math.min(length, 2000); d += 5) {
            int x = (int) (x0 + (x1 - x0) * d / length), y = (int) (y0 + (y1 - y0) * d / length);
            g.fill(x, y, x + 2, y + 2, color);
        }
    }

    private void drawOverlay(GuiGraphicsExtractor g, String tooltip) {
        int x0 = LEFT, x1 = width - RIGHT;
        if (over(x0, 0, x1 - x0, height)) {
            int wx = (int) Math.floor(centerX + (mouseX - (x0 + x1) / 2.0) / settings.zoom);
            int wz = (int) Math.floor(centerZ + (mouseY - height / 2.0) / settings.zoom);
            String coords = "X " + wx + "  Z " + wz;
            g.fill(x0 + 2, 2, x0 + 8 + font.width(coords), 14, 0xB0000000);
            g.text(font, coords, x0 + 5, 4, TEXT, false);
        }
        // kompas i podzialka
        g.text(font, "N", x1 - 12, 5, 0xFFFF6B6B, true);
        g.text(font, "▲", x1 - 12, 14, TEXT, true);
        int blocks = 16;
        while (blocks * settings.zoom < 40) blocks *= 2;
        int length = (int) (blocks * settings.zoom);
        g.fill(x1 - 8 - length, height - 8, x1 - 8, height - 6, TEXT);
        g.text(font, blocks + " m", x1 - 8 - length, height - 19, TEXT, true);
        if (viewData.isEmpty()) g.text(font, "Brak danych - pochodź po świecie", x0 + 6, height - 30, DIM, true);
        if (scanner.target != null) {
            button(g, x0 + 6, height - 16, 86, "Zakończ trasę", false, () -> scanner.target = null);
        }
        if (tooltip != null) {
            int w = font.width(tooltip) + 8;
            int tx = Math.min(mouseX + 8, x1 - w), ty = Math.max(16, mouseY - 14);
            g.fill(tx, ty, tx + w, ty + 12, PANEL);
            g.text(font, tooltip, tx + 4, ty + 2, TEXT, false);
        }
    }

    // --- lewy panel ---

    private void drawFilters(GuiGraphicsExtractor g) {
        g.fill(0, 0, LEFT, height, PANEL);
        g.fill(LEFT - 1, 0, LEFT, height, CARD);
        g.fill(0, 0, LEFT - 1, 12, CARD);
        g.fill(0, 12, LEFT - 1, 13, ACCENT);
        label(g, "BASE SCANNER", 6, 2, LEFT - 10, ACCENT);
        int w = LEFT - 9, half = (w - 2) / 2, y = 15;
        button(g, 4, y, half, "Spoty", !structuresTab, () -> structuresTab = false);
        button(g, 6 + half, y, half, "Struktury", structuresTab, () -> structuresTab = true);
        y += 14;
        int rowHeight = height < 262 ? 9 : 11;
        if (structuresTab) {
            button(g, 4, y, w, settings.showStructures ? "Pokazywane: TAK" : "Pokazywane: NIE", settings.showStructures,
                    () -> settings.showStructures = !settings.showStructures);
            y += 14;
        }
        for (Signature s : scanner.signatures) {
            if (s.structure != structuresTab || s.dimension != null && structuresTab && !s.dimension.equals(viewDim)) {
                continue;
            }
            boolean on = !settings.hiddenTypes.contains(s.key);
            if (over(0, y, LEFT - 1, rowHeight)) g.fill(0, y, LEFT - 1, y + rowHeight, HOVER);
            int color = on ? 0xFF000000 | s.color : CARD;
            if (structuresTab) diamond(g, 8, y + 4, 4, color);
            else g.fill(5, y + 1, 11, y + 7, color);
            label(g, s.label(), 16, y, LEFT - 19, on ? TEXT : DIM);
            clickable(0, y, LEFT - 1, rowHeight, () -> {
                if (!settings.hiddenTypes.remove(s.key)) settings.hiddenTypes.add(s.key);
            });
            y += rowHeight;
        }
        y += 2;
        if (!structuresTab) {
            slider(g, 4, y, w, "Pewność od " + settings.minConfidence + "%", settings.minConfidence / 99.0,
                    v -> settings.minConfidence = (int) Math.round(v * 99));
            y += 19;
        }
        int max = Settings.DISTANCE_UNLIMITED;
        String distance = settings.maxDistance >= max ? "bez limitu" : "do " + settings.maxDistance + " m";
        // skala kwadratowa: dokladniej dla malych odleglosci
        slider(g, 4, y, w, "Dystans " + distance, Math.sqrt((settings.maxDistance - 100.0) / (max - 100)),
                v -> settings.maxDistance = v >= 0.999 ? max : 100 + (int) Math.round(v * v * (max - 100) / 50) * 50);
        y += 19;
        if (!structuresTab) {
            String sort = switch (settings.sort) {
                case OCENA -> "najlepsze";
                case ODLEGLOSC -> "najbliższe";
                case PEWNOSC -> "pewność";
            };
            button(g, 4, y, w, "Sortuj: " + sort, false, () -> {
                settings.sort = Settings.Sort.values()[(settings.sort.ordinal() + 1) % 3];
                listScroll = 0;
            });
            y += 13;
            button(g, 4, y, w, "Ukryj zniszczone", settings.hideBroken, () -> settings.hideBroken = !settings.hideBroken);
            y += 13;
        }
        button(g, 4, y, half, "Gracze", settings.showPlayers, () -> settings.showPlayers = !settings.showPlayers);
        button(g, 6 + half, y, half, "Logouty", settings.showLogouts, () -> settings.showLogouts = !settings.showLogouts);
        y += 13;
        int dim = Math.max(0, Arrays.asList(DIMENSIONS).indexOf(viewDim));
        button(g, 4, y, half, DIMENSION_NAMES[dim], false, () -> showDimension(DIMENSIONS[(dim + 1) % 3]));
        button(g, 6 + half, y, half, "Na mnie", false, () -> {
            if (!viewDim.equals(scanner.dimension)) showDimension(scanner.dimension);
            if (minecraft.player != null) centerOnPlayer();
        });
        y += 13;
        button(g, 4, y, half, "Skrzynie", false, () -> minecraft.gui.setScreen(new SearchScreen(this, scanner)));
        button(g, 6 + half, y, half, "Opcje", false, () -> minecraft.gui.setScreen(new SettingsScreen(this, scanner)));
    }

    private void showDimension(String dim) {
        viewDim = dim;
        viewData = dim.equals(scanner.dimension) ? scanner.data : scanner.load(dim);
        selected = null;
        selectedMark = null;
        markedSpots.clear();
        markedFavorites.clear();
        listScroll = 0;
        lastDetect = 0;
    }

    // --- prawy panel ---

    private void drawList(GuiGraphicsExtractor g) {
        int x = width - RIGHT;
        g.fill(x, 0, width, height, PANEL);
        g.fill(x, 0, x + 1, height, CARD);
        List<Mark> favorites = scanner.favorites.stream().filter(m -> m.dimension().equals(viewDim)).toList();
        int half = (RIGHT - 10) / 2;
        button(g, x + 4, 3, half, "Spoty " + shown.size(), !favoritesTab, () -> {
            favoritesTab = false;
            listScroll = 0;
        });
        button(g, x + 6 + half, 3, half, "★ " + favorites.size(), favoritesTab, () -> {
            favoritesTab = true;
            listScroll = 0;
        });

        markedFavorites.retainAll(favorites);
        List<Finding> marked = shown.stream().filter(this::isMarked).toList();
        int count = favoritesTab ? markedFavorites.size() : marked.size();
        int bar = count == 0 ? 0 : favoritesTab ? 30 : 44;
        int size = favoritesTab ? favorites.size() : shown.size();
        int rows = Math.max(1, (height - 20 - bar) / ROW);
        listScroll = Math.max(0, Math.min(listScroll, size - rows));
        for (int i = listScroll; i < Math.min(size, listScroll + rows); i++) {
            int y = 19 + (i - listScroll) * ROW;
            if (favoritesTab) {
                Mark m = favorites.get(i);
                boolean ticked = markedFavorites.contains(m);
                row(g, y, m.color(), (ticked ? "✔ " : "★ ") + m.name().replace("Farma ", "") + " " + m.value() + "%",
                        distance(m.x(), m.z()), ticked || m.equals(selectedMark), () -> {
                            select(m);
                            centerOn(m.x(), m.z());
                        }, () -> {
                            if (!markedFavorites.remove(m)) markedFavorites.add(m);
                        });
            } else {
                Finding f = shown.get(i);
                boolean ticked = isMarked(f);
                String star = ticked ? "✔ " : scanner.favoriteOf(viewDim, f) != null ? "★ " : (i + 1) + ". ";
                String state = f.status() == Finding.Status.UNKNOWN ? "" : " · " + f.statusName();
                row(g, y, f.signature().color, star + f.signature().label() + " " + f.confidence() + "%",
                        distance(f.x(), f.z()) + state, ticked || f.equals(selected), () -> {
                            select(f);
                            centerOn(f.x(), f.z());
                        }, () -> toggleMark(f));
                if (over(x, y, RIGHT, ROW - 2)) hoveredRow = f;
                // pasek pewnosci i kropka statusu
                g.fill(x + 10, y + 22, x + 10 + (RIGHT - 24) * f.confidence() / 100, y + 23, 0xFF000000 | f.signature().color);
                g.fill(width - 10, y + 3, width - 7, y + 6, statusColor(f.status()));
            }
        }
        if (size == 0) {
            label(g, favoritesTab ? "Brak ulubionych" : "Nic nie pasuje", x + 8, 24, RIGHT - 12, DIM);
            label(g, favoritesTab ? "Kliknij spot i ★" : "Zmień filtry", x + 8, 35, RIGHT - 12, DIM);
        }
        if (bar > 0) drawBulk(g, marked, count, height - bar);
    }

    /** Operacje na wszystkich zaznaczonych. */
    private void drawBulk(GuiGraphicsExtractor g, List<Finding> marked, int count, int y) {
        int x = width - RIGHT + 4, w = RIGHT - 8, half = (w - 2) / 2;
        g.fill(x - 3, y, width, height, PANEL);
        g.fill(x, y, x + w, y + 1, ACCENT);
        button(g, x, y + 3, w, "Odznacz (" + count + ")", false, () -> {
            markedSpots.clear();
            markedFavorites.clear();
        });
        if (favoritesTab) {
            confirmButton(g, x, y + 16, w, "Usuń zaznaczone", () -> {
                scanner.favorites.removeAll(markedFavorites);
                scanner.saveMarks();
                markedFavorites.clear();
                selectedMark = null;
            });
            return;
        }
        button(g, x, y + 16, half, "Ukryj", false, () -> {
            marked.forEach(f -> scanner.ignore(f.id()));
            markedSpots.clear();
            selected = null;
        });
        button(g, x + half + 2, y + 16, half, "★ Dodaj", false, () -> {
            marked.forEach(f -> scanner.addFavorite(viewDim, f));
            markedSpots.clear();
        });
        button(g, x, y + 29, half, "Trafione", false, () -> {
            marked.forEach(f -> scanner.feedback(f, true));
            Hud.toast("Zapisano oceny", "Trafione: " + marked.size(), 0x55D98F);
            markedSpots.clear();
        });
        confirmButton(g, x + half + 2, y + 29, half, "Błąd", () -> {
            marked.forEach(f -> {
                scanner.feedback(f, false);
                scanner.ignore(f.id());
            });
            markedSpots.clear();
            selected = null;
        });
    }

    private static int statusColor(Finding.Status status) {
        return switch (status) {
            case ACTIVE -> 0xFF55D98F;
            case DORMANT -> 0xFFFFD23F;
            case BROKEN -> 0xFFFF5C5C;
            case UNKNOWN -> 0xFF5A6072;
        };
    }

    private void row(GuiGraphicsExtractor g, int y, int color, String title, String sub, boolean active, Runnable action,
                     Runnable secondary) {
        int x = width - RIGHT;
        card(g, x + 4, y, RIGHT - 8, ROW - 2, active ? HOVER : over(x, y, RIGHT, ROW - 2) ? 0xFF2A3040 : CARD);
        g.fill(x + 4, y, x + 7, y + ROW - 2, 0xFF000000 | color);
        label(g, title, x + 10, y + 2, RIGHT - 22, TEXT);
        label(g, sub, x + 10, y + 12, RIGHT - 16, DIM);
        clickable(x, y, RIGHT, ROW - 2, action, secondary);
    }

    private String distance(int x, int z) {
        if (!here()) return x + " " + z;
        return (int) Math.hypot(x - minecraft.player.getX(), z - minecraft.player.getZ()) + " m";
    }

    private static String ago(long time) {
        long minutes = Math.max(0, (System.currentTimeMillis() - time) / 60_000);
        if (minutes < 60) return minutes + " min temu";
        if (minutes < 2880) return minutes / 60 + " godz. temu";
        return minutes / 1440 + " dni temu";
    }

    // --- szczegoly ---

    private void select(Finding f) {
        selected = f;
        selectedMark = null;
        detailsCollapsed = false;
        if (settings.debug) scanner.logDebug(f);
    }

    private void select(Mark m) {
        selectedMark = m;
        selected = null;
        detailsCollapsed = false;
    }

    private void drawDetails(GuiGraphicsExtractor g) {
        Finding f = selected;
        Mark m = selectedMark;
        boolean logout = m != null && scanner.logouts.contains(m);
        if (m != null && !logout && !scanner.favorites.contains(m)) {
            selectedMark = null;
            return;
        }
        boolean spot = f != null && !f.signature().structure;
        int lines = f == null ? 0 : Math.min(f.reasons().size(), 7);
        if (m != null && !m.note().isEmpty()) lines = 1;
        List<String> debug = settings.debug && f != null ? f.debug() : List.of();
        int x = LEFT + 6, w = width - LEFT - RIGHT - 12, h = 66 + (lines + debug.size()) * 10;
        int y = Math.max(16, height - h - 20);
        int color = f != null ? f.signature().color : m.color();
        int cx = f != null ? f.x() : m.x(), cz = f != null ? f.z() : m.z();
        if (detailsCollapsed) {
            // pasek u dolu, zeby nie zaslaniac mapy
            y = height - 34;
            card(g, x, y, w, 15, PANEL);
            g.fill(x + 1, y, x + w - 1, y + 2, 0xFF000000 | color);
            label(g, f != null ? f.signature().label() + " " + f.confidence() + "%" : m.name(), x + 5, y + 4, w - 70, TEXT);
            button(g, x + w - 62, y + 2, 28, "▲", false, () -> detailsCollapsed = false);
            button(g, x + w - 32, y + 2, 28, "x", false, () -> {
                selected = null;
                selectedMark = null;
            });
            return;
        }
        card(g, x, y, w, h, PANEL);
        g.fill(x + 1, y, x + w - 1, y + 2, 0xFF000000 | color);
        clickable(x, y, w, h, () -> {});

        int px = f != null ? f.x() : m.x(), py = f != null ? f.y() : m.y(), pz = f != null ? f.z() : m.z();
        String title = f != null ? f.signature().name : logout ? "Logout: " + m.name() : "★ " + m.name();
        label(g, title, x + 5, y + 6, w - 52, 0xFF000000 | color);
        label(g, "XYZ " + px + " " + py + " " + pz + "  (" + distance(px, pz) + ")", x + 5, y + 16, w - 8, TEXT);
        if (f != null) {
            String info = "Pewność " + f.confidence() + "%";
            label(g, info, x + 5, y + 26, w - 8, TEXT);
            if (spot) label(g, "  " + f.statusName(), x + 5 + font.width(info), y + 26, w - 8 - font.width(info),
                    statusColor(f.status()));
            for (int i = 0; i < lines; i++) label(g, f.reasons().get(i), x + 5, y + 38 + i * 10, w - 8, DIM);
            for (int i = 0; i < debug.size(); i++) label(g, debug.get(i), x + 5, y + 38 + (lines + i) * 10, w - 8, ACCENT);
        } else {
            label(g, logout ? "Wylogował się " + ago(m.time()) : "Zapisano " + ago(m.time()) + " przy " + m.value() + "%",
                    x + 5, y + 26, w - 8, TEXT);
            if (lines == 1) label(g, m.note(), x + 5, y + 38, w - 8, DIM);
        }

        // dwa rzedy po trzy przyciski
        int bw = (w - 14) / 3, row1 = y + h - 27, row2 = y + h - 14;
        int c1 = x + 4, c2 = x + 7 + bw, c3 = x + 10 + 2 * bw;
        String targetName = f != null ? f.signature().name : m.name();
        button(g, c1, row1, bw, "Prowadź", false, () -> {
            scanner.guideTo(viewDim, targetName, color, px, py, pz);
            scanner.saveSettings();
            minecraft.gui.setScreen(null);
        });
        button(g, c2, row1, bw, "Kopiuj", false,
                () -> minecraft.keyboardHandler.setClipboard(px + " " + py + " " + pz));
        if (spot) {
            boolean favorite = scanner.favoriteOf(viewDim, f) != null;
            button(g, c3, row1, bw, favorite ? "★ Usuń" : "★ Ulub.", favorite, () -> scanner.toggleFavorite(viewDim, f));
            button(g, c1, row2, bw, "Trafione", false, () -> {
                scanner.feedback(f, true);
                Hud.toast("Zapisano ocenę", "Trafione: " + f.signature().name, 0x55D98F);
                selected = null;
            });
            button(g, c2, row2, bw, "Błąd", false, () -> {
                scanner.feedback(f, false);
                scanner.ignore(f.id());
                lastDetect = 0;
                selected = null;
            });
            button(g, c3, row2, bw, "Ukryj", false, () -> {
                scanner.ignore(f.id());
                selected = null;
            });
        } else if (m != null) {
            button(g, c3, row1, bw, "Usuń", false, () -> {
                scanner.favorites.remove(m);
                scanner.logouts.remove(m);
                scanner.saveMarks();
                selectedMark = null;
            });
            if (!logout) button(g, c1, row2, bw, "Edytuj", false,
                    () -> minecraft.gui.setScreen(new NoteScreen(this, scanner, m)));
        }
        button(g, x + w - 44, y + 5, 12, "◎", false, () -> centerOn(cx, cz));
        button(g, x + w - 30, y + 5, 12, "▼", false, () -> detailsCollapsed = true);
        button(g, x + w - 16, y + 5, 12, "x", false, () -> {
            selected = null;
            selectedMark = null;
        });
    }

    // --- mysz ---

    @Override
    protected void clickedElsewhere(double x, double y) {
        dragging = x > LEFT && x < width - RIGHT;
    }

    @Override
    protected void draggedElsewhere(double dx, double dy) {
        if (dragging) {
            centerX -= dx / settings.zoom;
            centerZ -= dy / settings.zoom;
        }
    }

    @Override
    protected void released() {
        dragging = false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x > width - RIGHT) {
            listScroll -= (int) Math.signum(vertical);
        } else if (x > LEFT) {
            settings.zoom = Math.max(0.125, Math.min(4, settings.zoom * (vertical > 0 ? 1.25 : 0.8)));
        }
        return true;
    }
}
