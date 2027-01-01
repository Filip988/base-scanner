package pl.filip.basescanner.client;

import java.util.*;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import pl.filip.basescanner.core.*;

/** Mapa: filtry po lewej, mapa w srodku, ranking po prawej. */
final class MapScreen extends Screen {
    private static final int LEFT = 100, RIGHT = 136, ROW = 22;
    private static final int PANEL = 0xF0181A20, TEXT = 0xFFE8E8E8, DIM = 0xFF9097A6;
    private static final String[] DIMENSIONS = {"overworld", "the_nether", "the_end"};
    private static final int[] THRESHOLDS = {15, 35, 50, 70, 85};

    // ustawienia pamietane miedzy otwarciami mapy
    private static final Set<String> HIDDEN = new HashSet<>();
    private static int threshold = 1;
    private static double scale = 0.5;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Scanner scanner;
    private final List<Hit> hits = new ArrayList<>();
    private String viewDim;
    private Map<Long, ChunkData> viewData;
    private List<Finding> all = List.of();
    private Finding selected;
    private double centerX, centerZ;
    private boolean dragging, centered;
    private int listScroll;
    private long lastDetect;

    MapScreen(Scanner scanner) {
        super(Component.literal("Base Scanner"));
        this.scanner = scanner;
        this.viewDim = scanner.dimension;
        this.viewData = scanner.data;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private boolean here() {
        return viewDim.equals(scanner.dimension);
    }

    private List<Finding> visible() {
        List<Finding> out = new ArrayList<>();
        for (Finding f : all) {
            if (f.confidence() >= THRESHOLDS[threshold] && !HIDDEN.contains(f.signature().key)
                    && !scanner.ignored.contains(f.id())) out.add(f);
        }
        return out;
    }

    private void refresh() {
        if (System.currentTimeMillis() - lastDetect < 3000) return;
        lastDetect = System.currentTimeMillis();
        if (here()) viewData = scanner.data;
        all = Detector.detect(viewData.values(), scanner.signatures);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (!centered && minecraft.player != null) {
            centerOnPlayer();
            centered = true;
        }
        refresh();
        hits.clear();
        drawMap(g, mouseX, mouseY);
        drawFilters(g);
        drawRanking(g);
        if (selected != null) drawDetails(g);
    }

    private void centerOnPlayer() {
        centerX = minecraft.player.getX();
        centerZ = minecraft.player.getZ();
    }

    private int screenX(double worldX) {
        return (int) Math.floor(LEFT + (width - LEFT - RIGHT) / 2.0 + (worldX - centerX) * scale);
    }

    private int screenY(double worldZ) {
        return (int) Math.floor(height / 2.0 + (worldZ - centerZ) * scale);
    }

    private void drawMap(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int x0 = LEFT, x1 = width - RIGHT;
        g.fill(x0, 0, x1, height, 0xFF0C0D11);
        g.enableScissor(x0, 0, x1, height);
        double chunkPx = 16 * scale;
        for (ChunkData c : viewData.values()) {
            int sx = screenX(c.cx * 16), sy = screenY(c.cz * 16);
            if (sx > x1 || sy > height || sx + chunkPx < x0 || sy + chunkPx < 0) continue;
            if (chunkPx < 12) {
                g.fill(sx, sy, screenX(c.cx * 16 + 16), screenY(c.cz * 16 + 16), 0xFF000000 | c.terrain[5]);
                continue;
            }
            for (int i = 0; i < 16; i++) {
                int bx = c.cx * 16 + (i % 4) * 4, bz = c.cz * 16 + (i / 4) * 4;
                g.fill(screenX(bx), screenY(bz), screenX(bx + 4), screenY(bz + 4), 0xFF000000 | c.terrain[i]);
            }
        }

        Finding hovered = null;
        List<Finding> shown = visible();
        // najlepsze rysujemy na koncu, zeby byly na wierzchu
        for (int i = shown.size() - 1; i >= 0; i--) {
            Finding f = shown.get(i);
            int sx = screenX(f.x()), sy = screenY(f.z());
            if (sx < x0 - 5 || sx > x1 + 5 || sy < -5 || sy > height + 5) continue;
            int r = f.equals(selected) ? 5 : 4;
            g.fill(sx - r, sy - r, sx + r, sy + r, f.equals(selected) ? 0xFFFFFFFF : 0xFF000000);
            g.fill(sx - r + 1, sy - r + 1, sx + r - 1, sy + r - 1, 0xFF000000 | f.signature().color);
            if (scale >= 0.5) g.text(font, f.confidence() + "%", sx + 6, sy - 4, TEXT, true);
            hits.add(new Hit(sx - 5, sy - 5, 10, 10, () -> selected = f));
            if (Math.abs(mouseX - sx) <= 5 && Math.abs(mouseY - sy) <= 5) hovered = f;
        }

        if (here() && minecraft.player != null) {
            int sx = screenX(minecraft.player.getX()), sy = screenY(minecraft.player.getZ());
            g.fill(sx - 3, sy - 1, sx + 3, sy + 1, 0xFFFFFFFF);
            g.fill(sx - 1, sy - 3, sx + 1, sy + 3, 0xFFFFFFFF);
        }
        g.disableScissor();

        int worldX = (int) Math.floor(centerX + (mouseX - (x0 + x1) / 2.0) / scale);
        int worldZ = (int) Math.floor(centerZ + (mouseY - height / 2.0) / scale);
        if (hovered != null) {
            g.text(font, hovered.signature().name + " " + hovered.confidence() + "%", x0 + 4, 4, TEXT, true);
        } else if (mouseX > x0 && mouseX < x1) {
            g.text(font, "X " + worldX + "  Z " + worldZ, x0 + 4, 4, TEXT, true);
        }
        if (viewData.isEmpty()) g.text(font, "Brak danych - pochodź po świecie", x0 + 4, height - 12, DIM, true);
    }

    private void button(GuiGraphicsExtractor g, int x, int y, int w, String label, Runnable action) {
        g.fill(x, y, x + w, y + 12, 0xFF2B2F3A);
        g.text(font, font.plainSubstrByWidth(label, w - 4), x + 3, y + 2, TEXT, false);
        hits.add(new Hit(x, y, w, 12, action));
    }

    private void drawFilters(GuiGraphicsExtractor g) {
        g.fill(0, 0, LEFT, height, PANEL);
        int y = 4;
        for (Signature s : scanner.signatures) {
            boolean on = !HIDDEN.contains(s.key);
            g.fill(4, y + 1, 11, y + 8, on ? 0xFF000000 | s.color : 0xFF3A3D46);
            g.text(font, font.plainSubstrByWidth(s.name.replace("Farma ", ""), LEFT - 18), 15, y, on ? TEXT : DIM, false);
            hits.add(new Hit(0, y - 1, LEFT, 11, () -> {
                if (!HIDDEN.remove(s.key)) HIDDEN.add(s.key);
            }));
            y += 11;
        }
        y += 4;
        button(g, 4, y, LEFT - 8, "Min. pewność: " + THRESHOLDS[threshold] + "%",
                () -> threshold = (threshold + 1) % THRESHOLDS.length);
        button(g, 4, y += 14, LEFT - 8, "Wymiar: " + viewDim.replace("the_", ""), this::nextDimension);
        button(g, 4, y += 14, LEFT - 8, "Na mnie", () -> {
            if (!here()) nextDimensionTo(scanner.dimension);
            centerOnPlayer();
        });
        button(g, 4, y += 14, LEFT - 8, "Skan: " + (scanner.enabled ? "włączony" : "wyłączony"),
                () -> scanner.enabled = !scanner.enabled);
        button(g, 4, y += 14, LEFT - 8, "Przywróć ukryte", scanner::unignoreAll);
    }

    private void nextDimension() {
        int i = Arrays.asList(DIMENSIONS).indexOf(viewDim);
        nextDimensionTo(DIMENSIONS[(i + 1) % DIMENSIONS.length]);
    }

    private void nextDimensionTo(String dim) {
        viewDim = dim;
        viewData = here() ? scanner.data : scanner.load(dim);
        selected = null;
        listScroll = 0;
        lastDetect = 0;
    }

    private void drawRanking(GuiGraphicsExtractor g) {
        int x = width - RIGHT;
        g.fill(x, 0, width, height, PANEL);
        List<Finding> shown = visible();
        g.text(font, "Najlepsze spoty (" + shown.size() + ")", x + 4, 4, TEXT, false);
        int rows = Math.max(1, (height - 18) / ROW);
        listScroll = Math.max(0, Math.min(listScroll, shown.size() - rows));
        for (int i = listScroll; i < Math.min(shown.size(), listScroll + rows); i++) {
            Finding f = shown.get(i);
            int y = 18 + (i - listScroll) * ROW;
            if (f.equals(selected)) g.fill(x, y - 2, width, y + ROW - 2, 0xFF343A48);
            g.fill(x + 3, y, x + 6, y + 18, 0xFF000000 | f.signature().color);
            String title = (i + 1) + ". " + f.signature().name.replace("Farma ", "") + " " + f.confidence() + "%";
            g.text(font, font.plainSubstrByWidth(title, RIGHT - 12), x + 9, y, TEXT, false);
            String sub = distance(f) + (f.activity() < 0 ? "" : " działa " + f.activity() + "%");
            g.text(font, font.plainSubstrByWidth(sub, RIGHT - 12), x + 9, y + 10, DIM, false);
            hits.add(new Hit(x, y - 2, RIGHT, ROW, () -> {
                selected = f;
                centerX = f.x();
                centerZ = f.z();
            }));
        }
    }

    private String distance(Finding f) {
        if (!here() || minecraft.player == null) return f.x() + " " + f.z();
        return (int) Math.hypot(f.x() - minecraft.player.getX(), f.z() - minecraft.player.getZ()) + " m";
    }

    private void drawDetails(GuiGraphicsExtractor g) {
        Finding f = selected;
        int lines = Math.min(f.reasons().size(), 8);
        int x = LEFT + 4, w = width - LEFT - RIGHT - 8, h = 50 + lines * 10, y = height - h - 4;
        g.fill(x, y, x + w, y + h, PANEL);
        hits.add(new Hit(x, y, w, h, () -> {}));
        g.text(font, f.signature().name, x + 4, y + 4, 0xFF000000 | f.signature().color, false);
        g.text(font, "XYZ " + f.x() + " " + f.y() + " " + f.z(), x + 4, y + 14, TEXT, false);
        String activity = f.activity() < 0 ? "za krótko" : f.activity() + "%";
        g.text(font, "Pewność " + f.confidence() + "%  Działa: " + activity, x + 4, y + 24, TEXT, false);
        for (int i = 0; i < lines; i++) {
            g.text(font, font.plainSubstrByWidth(f.reasons().get(i), w - 8), x + 4, y + 36 + i * 10, DIM, false);
        }
        int by = y + h - 13;
        button(g, x + 4, by, 44, "Kopiuj",
                () -> minecraft.keyboardHandler.setClipboard(f.x() + " " + f.y() + " " + f.z()));
        button(g, x + 51, by, 38, "Ukryj", () -> {
            scanner.ignore(f.id());
            selected = null;
        });
        button(g, x + w - 16, y + 3, 12, "x", () -> selected = null);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (event.x() >= h.x && event.x() < h.x + h.w && event.y() >= h.y && event.y() < h.y + h.h) {
                h.action.run();
                return true;
            }
        }
        dragging = event.x() > LEFT && event.x() < width - RIGHT;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging) {
            centerX -= dx / scale;
            centerZ -= dy / scale;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x > width - RIGHT) {
            listScroll -= (int) Math.signum(vertical);
        } else {
            scale = Math.max(0.125, Math.min(4, scale * (vertical > 0 ? 1.25 : 0.8)));
        }
        return true;
    }
}
