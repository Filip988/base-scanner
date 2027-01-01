package pl.filip.basescanner.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Wspolne przyciski, przelaczniki i suwaki. */
abstract class UiScreen extends Screen {
    static final int PANEL = 0xF0141720, CARD = 0xFF232836, HOVER = 0xFF313849, ACCENT = 0xFF5CC8FF;
    static final int TEXT = 0xFFECEFF4, DIM = 0xFF8B93A7, ON = 0xFF2E6B4F;

    private record Hit(int x, int y, int w, int h, Runnable action, Runnable secondary) {}
    private record Slider(int x, int y, int w, DoubleConsumer set) {}

    private final List<Hit> hits = new ArrayList<>();
    private final List<Slider> sliders = new ArrayList<>();
    private Slider held;
    protected int mouseX, mouseY;

    UiScreen(String title) {
        super(Component.literal(title));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    protected void beginFrame(int mx, int my) {
        mouseX = mx;
        mouseY = my;
        hits.clear();
        sliders.clear();
    }

    protected boolean over(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    protected void clickable(int x, int y, int w, int h, Runnable action) {
        hits.add(new Hit(x, y, w, h, action, null));
    }

    /** Element z osobna akcja pod prawym przyciskiem. */
    protected void clickable(int x, int y, int w, int h, Runnable action, Runnable secondary) {
        hits.add(new Hit(x, y, w, h, action, secondary));
    }

    private String armed;
    private long armedAt;

    /** Przycisk, ktory dziala dopiero po drugim kliknieciu w ciagu 3 s. */
    protected void confirmButton(GuiGraphicsExtractor g, int x, int y, int w, String text, Runnable action) {
        boolean waiting = text.equals(armed) && System.currentTimeMillis() - armedAt < 3000;
        button(g, x, y, w, waiting ? "Na pewno?" : text, false, () -> {
            if (waiting) {
                armed = null;
                action.run();
            } else {
                armed = text;
                armedAt = System.currentTimeMillis();
            }
        });
        if (waiting) g.fill(x + 2, y + 11, x + w - 2, y + 12, 0xFFFF5C5C);
    }

    /** Ekrany bez pol tekstowych zamykaja sie tym samym klawiszem, ktorym otwiera sie mape. */
    protected boolean closesWithToggleKey() {
        return false;
    }

    protected void closeAll() {
        minecraft.gui.setScreen(null);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (closesWithToggleKey() && BaseScannerClient.openKey.matches(event)) {
            closeAll();
            return true;
        }
        return super.keyPressed(event);
    }

    protected void label(GuiGraphicsExtractor g, String text, int x, int y, int maxWidth, int color) {
        g.text(font, font.plainSubstrByWidth(text, maxWidth), x, y, color, false);
    }

    /** Prostokat z lekko scietymi rogami. */
    protected void card(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    protected void button(GuiGraphicsExtractor g, int x, int y, int w, String text, boolean active, Runnable action) {
        card(g, x, y, w, 12, over(x, y, w, 12) ? HOVER : active ? ON : CARD);
        if (active) g.fill(x + 2, y + 11, x + w - 2, y + 12, 0xFF55D98F);
        label(g, text, x + Math.max(3, (w - font.width(text)) / 2), y + 2, w - 5, TEXT);
        clickable(x, y, w, 12, action);
    }

    /** Suwak o wysokosci 18 px: opis i tor z uchwytem. position i set w zakresie 0..1. */
    protected void slider(GuiGraphicsExtractor g, int x, int y, int w, String text, double position, DoubleConsumer set) {
        label(g, text, x, y, w, TEXT);
        int track = y + 11;
        int knob = x + (int) Math.round(position * (w - 6));
        g.fill(x, track + 1, x + w, track + 4, CARD);
        g.fill(x, track + 1, knob + 3, track + 4, ACCENT);
        g.fill(knob, track - 2, knob + 6, track + 7, over(x, track - 3, w, 11) ? 0xFFFFFFFF : TEXT);
        sliders.add(new Slider(x, track - 3, w, set));
    }

    private void drag(double mx) {
        held.set.accept(Math.max(0, Math.min(1, (mx - held.x - 3) / (held.w - 6))));
    }

    /** Wywolywane, gdy klikniecie nie trafilo w zaden element. */
    protected void clickedElsewhere(double x, double y) {}

    protected void draggedElsewhere(double dx, double dy) {}

    protected void released() {}

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (event.x() >= h.x && event.x() < h.x + h.w && event.y() >= h.y && event.y() < h.y + h.h) {
                    if (h.secondary != null) h.secondary.run();
                    return true;
                }
            }
            return true;
        }
        for (Slider s : sliders) {
            if (event.x() >= s.x && event.x() < s.x + s.w && event.y() >= s.y && event.y() < s.y + 11) {
                held = s;
                drag(event.x());
                return true;
            }
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (event.x() >= h.x && event.x() < h.x + h.w && event.y() >= h.y && event.y() < h.y + h.h) {
                h.action.run();
                return true;
            }
        }
        // pola tekstowe i inne widzety gry
        if (super.mouseClicked(event, doubleClick)) return true;
        clickedElsewhere(event.x(), event.y());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (held != null) drag(event.x());
        else if (!super.mouseDragged(event, dx, dy)) draggedElsewhere(dx, dy);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        held = null;
        released();
        super.mouseReleased(event);
        return true;
    }
}
