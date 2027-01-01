package pl.filip.basescanner.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import pl.filip.basescanner.core.Settings;

final class SettingsScreen extends UiScreen {
    private final Screen parent;
    private final Scanner scanner;

    SettingsScreen(Screen parent, Scanner scanner) {
        super("Base Scanner - ustawienia");
        this.parent = parent;
        this.scanner = scanner;
    }

    @Override
    public void onClose() {
        scanner.saveSettings();
        minecraft.gui.setScreen(parent);
    }

    private void toggle(GuiGraphicsExtractor g, int x, int y, String text, boolean value, Runnable flip) {
        button(g, x, y, 150, text + ": " + (value ? "TAK" : "NIE"), value, flip);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        beginFrame(mx, my);
        Settings s = scanner.settings;
        int w = 316, h = 190, x = (width - w) / 2, y = Math.max(2, (height - h) / 2);
        g.fill(x, y, x + w, y + h, PANEL);
        g.fill(x, y, x + w, y + 2, ACCENT);
        label(g, "Ustawienia", x + 8, y + 7, w, TEXT);

        int left = x + 6, right = x + 160, row = y + 22;
        label(g, "Skanowanie", left, row, 150, DIM);
        label(g, "Mapa i świat", right, row, 150, DIM);
        row += 11;
        toggle(g, left, row, "Skan", s.scanEnabled, () -> s.scanEnabled = !s.scanEnabled);
        toggle(g, right, row, "Gracze na mapie", s.showPlayers, () -> s.showPlayers = !s.showPlayers);
        row += 14;
        toggle(g, left, row, "Powiadomienia", s.notifications, () -> s.notifications = !s.notifications);
        toggle(g, right, row, "Nicki graczy", s.playerNames, () -> s.playerNames = !s.playerNames);
        row += 14;
        slider(g, left, row, 150, "Powiadom od: " + s.notifyConfidence + "%", (s.notifyConfidence - 15) / 84.0,
                v -> s.notifyConfidence = 15 + (int) Math.round(v * 84));
        toggle(g, right, row, "Logout spoty", s.showLogouts, () -> s.showLogouts = !s.showLogouts);
        toggle(g, right, row + 14, "Logouty w świecie", s.logoutsInWorld, () -> s.logoutsInWorld = !s.logoutsInWorld);
        row += 22;
        slider(g, left, row, 150, "Moc skanera: " + s.scanMillis + " ms/tick", (s.scanMillis - 1) / 9.0,
                v -> s.scanMillis = 1 + (int) Math.round(v * 9));
        toggle(g, right, row + 6, "Ulubione w świecie", s.favoritesInWorld,
                () -> s.favoritesInWorld = !s.favoritesInWorld);
        row += 22;
        slider(g, left, row, 150, "Ponowny skan: " + s.rescanRadius + " chunków", (s.rescanRadius - 2) / 10.0,
                v -> s.rescanRadius = 2 + (int) Math.round(v * 10));
        toggle(g, right, row - 2, "Cieniowanie terenu", s.shading, () -> s.shading = !s.shading);
        toggle(g, right, row + 12, "Siatka", s.grid, () -> s.grid = !s.grid);
        toggle(g, right, row + 26, "Procenty na mapie", s.labels, () -> s.labels = !s.labels);

        row = y + h - 32;
        button(g, left, row, 150, "Przywróć ukryte spoty", false, scanner::unignoreAll);
        button(g, left, row + 14, 150, "Usuń logout spoty", false, () -> {
            scanner.logouts.clear();
            scanner.saveMarks();
        });
        button(g, right, row + 14, 150, "Wróć", false, this::onClose);
    }
}
