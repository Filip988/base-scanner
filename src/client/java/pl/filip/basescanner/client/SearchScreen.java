package pl.filip.basescanner.client;

import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import pl.filip.basescanner.core.Chests;

/** Wyszukiwarka po zawartosci otwartych wczesniej skrzyn. */
final class SearchScreen extends UiScreen {
    private static final int W = 260, ROW = 14;

    private final Screen parent;
    private final Scanner scanner;
    private String query = "";
    private int scroll;

    SearchScreen(Screen parent, Scanner scanner) {
        super("Szukaj w skrzyniach");
        this.parent = parent;
        this.scanner = scanner;
    }

    @Override
    protected void init() {
        EditBox box = new EditBox(font, (width - W) / 2 + 8, 26, W - 16, 16, Component.literal("Czego szukasz?"));
        box.setMaxLength(60);
        box.setValue(query);
        box.setResponder(value -> {
            query = value;
            scroll = 0;
        });
        addRenderableWidget(box);
        setInitialFocus(box);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        beginFrame(mx, my);
        int x = (width - W) / 2, h = height - 20;
        card(g, x, 10, W, h, PANEL);
        label(g, "Szukaj w skrzyniach (np. diament, shulker)", x + 8, 15, W - 16, TEXT);
        super.extractRenderState(g, mx, my, delta);

        List<Chests.Match> matches = scanner.chests.search(query, scanner.dimension);
        int rows = Math.max(1, (h - 58) / ROW);
        scroll = Math.max(0, Math.min(scroll, matches.size() - rows));
        for (int i = scroll; i < Math.min(matches.size(), scroll + rows); i++) {
            Chests.Match m = matches.get(i);
            Chests.Chest c = m.chest();
            int y = 46 + (i - scroll) * ROW;
            card(g, x + 6, y, W - 12, ROW - 2, over(x + 6, y, W - 12, ROW - 2) ? HOVER : CARD);
            int distance = (int) Math.hypot(c.x() - minecraft.player.getX(), c.z() - minecraft.player.getZ());
            label(g, m.count() + "x " + m.example(), x + 10, y + 2, W - 130, TEXT);
            label(g, c.x() + " " + c.y() + " " + c.z() + "  " + distance + " m", x + W - 115, y + 2, 108, DIM);
            clickable(x + 6, y, W - 12, ROW - 2, () -> {
                scanner.guideTo(c.dimension(), m.example(), 0x5CC8FF, c.x(), c.y(), c.z());
                minecraft.gui.setScreen(null);
            });
        }
        if (matches.isEmpty()) {
            label(g, scanner.chests.size() == 0 ? "Otwórz jakąś skrzynię, żeby ją zapamiętać." : "Nic nie znaleziono.",
                    x + 10, 48, W - 20, DIM);
        }
        button(g, x + 6, 10 + h - 16, W - 12, "Wróć  (kliknięcie wyniku prowadzi do skrzyni)", false, this::onClose);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        scroll -= (int) Math.signum(vertical);
        return true;
    }
}
