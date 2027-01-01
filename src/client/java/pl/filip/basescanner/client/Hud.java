package pl.filip.basescanner.client;

import java.util.*;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import pl.filip.basescanner.core.Mark;

/** Okienka powiadomien w rogu i strzalka prowadzaca do celu. */
final class Hud {
    private static final int SHOW_MILLIS = 6000, SLIDE_MILLIS = 250, MAX_VISIBLE = 3, WIDTH = 160, HEIGHT = 30;

    private static final class Toast {
        final String title, text;
        final int color;
        long shownAt;
        Toast(String title, String text, int color) { this.title = title; this.text = text; this.color = color; }
    }

    private static final Deque<Toast> WAITING = new ArrayDeque<>();
    private static final List<Toast> VISIBLE = new ArrayList<>();

    private final Scanner scanner;

    Hud(Scanner scanner) {
        this.scanner = scanner;
    }

    static void toast(String title, String text, int color) {
        if (WAITING.size() < 20) WAITING.add(new Toast(title, text, color));
    }

    void tick(Minecraft mc) {
        if (mc.level == null) {
            WAITING.clear();
            VISIBLE.clear();
            return;
        }
        long now = System.currentTimeMillis();
        VISIBLE.removeIf(t -> now - t.shownAt > SHOW_MILLIS);
        boolean added = false;
        while (VISIBLE.size() < MAX_VISIBLE && !WAITING.isEmpty()) {
            Toast t = WAITING.poll();
            t.shownAt = now;
            VISIBLE.add(t);
            added = true;
        }
        if (added && scanner.settings.volume > 0) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP,
                    1.2f, scanner.settings.volume / 100f));
        }

        Mark target = scanner.target;
        if (target != null && mc.player != null && target.dimension().equals(scanner.dimension)
                && Math.hypot(target.x() - mc.player.getX(), target.z() - mc.player.getZ()) < 8) {
            toast("Jesteś na miejscu", target.name(), 0x00E5FF);
            scanner.target = null;
        }
    }

    void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        drawToasts(g, mc);
        if (scanner.target != null && mc.gui.screen() == null) drawGuide(g, mc, scanner.target);
    }

    private void drawToasts(GuiGraphicsExtractor g, Minecraft mc) {
        long now = System.currentTimeMillis();
        int corner = scanner.settings.corner;
        boolean right = corner == 1 || corner == 2, bottom = corner >= 2;
        int row = 0;
        for (Toast t : VISIBLE) {
            long age = now - t.shownAt;
            // wsuniecie i wysuniecie z boku
            double in = Math.min(1, Math.min(age, SHOW_MILLIS - age) / (double) SLIDE_MILLIS);
            if (in <= 0) continue;
            int slide = (int) ((1 - in) * (WIDTH + 6));
            int x = right ? g.guiWidth() - WIDTH - 4 + slide : 4 - slide;
            int y = bottom ? g.guiHeight() - 50 - (row + 1) * (HEIGHT + 3) : 4 + row * (HEIGHT + 3);
            g.fill(x + 1, y, x + WIDTH - 1, y + HEIGHT, 0xF0141720);
            g.fill(x, y + 1, x + WIDTH, y + HEIGHT - 1, 0xF0141720);
            g.fill(x, y + 1, x + 3, y + HEIGHT - 1, 0xFF000000 | t.color);
            g.text(mc.font, "BASE SCANNER", x + 8, y + 3, 0xFF5CC8FF, false);
            g.text(mc.font, mc.font.plainSubstrByWidth(t.title, WIDTH - 12), x + 8, y + 12, 0xFFECEFF4, false);
            g.text(mc.font, mc.font.plainSubstrByWidth(t.text, WIDTH - 12), x + 8, y + 21, 0xFF8B93A7, false);
            row++;
        }
    }

    private void drawGuide(GuiGraphicsExtractor g, Minecraft mc, Mark target) {
        int cx = g.guiWidth() / 2, y = 6;
        boolean here = target.dimension().equals(scanner.dimension);
        double dx = target.x() + 0.5 - mc.player.getX(), dz = target.z() + 0.5 - mc.player.getZ();
        String text = here ? (int) Math.hypot(dx, dz) + " m  (Y " + target.y() + ")" : "inny wymiar";
        int w = Math.max(mc.font.width(target.name()), mc.font.width(text)) + 16;
        g.fill(cx - w / 2, y, cx + w / 2, y + 42, 0xB0141720);
        if (here) {
            // yaw 0 = +Z; strzalka w gore oznacza "prosto przed siebie"
            double bearing = Math.toDegrees(Math.atan2(-dx, dz));
            g.pose().pushMatrix();
            g.pose().translate((float) cx, (float) (y + 11));
            g.pose().rotate((float) Math.toRadians(bearing - mc.player.getYRot()));
            for (int row = -8; row <= 6; row++) {
                int half = (row + 8) / 2;
                g.fill(-half, row, half + 1, row + 1, 0xFF00E5FF);
            }
            g.pose().popMatrix();
        }
        g.text(mc.font, target.name(), cx - mc.font.width(target.name()) / 2, y + 22, 0xFF000000 | target.color(), true);
        g.text(mc.font, text, cx - mc.font.width(text) / 2, y + 32, 0xFFECEFF4, true);
    }
}
