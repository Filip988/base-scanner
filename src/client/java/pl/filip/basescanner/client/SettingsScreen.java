package pl.filip.basescanner.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

import pl.filip.basescanner.core.Settings;
import pl.filip.basescanner.core.Signature;

final class SettingsScreen extends UiScreen {
    private static final String[] CORNERS = {"lewy górny", "prawy górny", "prawy dolny", "lewy dolny"};
    private static final int W = 316, H = 196;

    private final Screen parent;
    private final Scanner scanner;
    private boolean notificationsTab;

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
        int x = (width - W) / 2, y = Math.max(2, (height - H) / 2);
        card(g, x, y, W, H, PANEL);
        g.fill(x + 1, y, x + W - 1, y + 2, ACCENT);
        button(g, x + 6, y + 6, 150, "Ogólne", !notificationsTab, () -> notificationsTab = false);
        button(g, x + 160, y + 6, 150, "Powiadomienia", notificationsTab, () -> notificationsTab = true);
        if (notificationsTab) notifications(g, x, y + 24);
        else general(g, x, y + 24);
        button(g, x + 83, y + H - 16, 150, "Wróć", false, this::onClose);
    }

    private void general(GuiGraphicsExtractor g, int x, int y) {
        Settings s = scanner.settings;
        int left = x + 6, right = x + 160;
        toggle(g, left, y, "Skan", s.scanEnabled, () -> s.scanEnabled = !s.scanEnabled);
        slider(g, left, y + 16, 150, "Moc skanera: " + s.scanMillis + " ms/tick", (s.scanMillis - 1) / 9.0,
                v -> s.scanMillis = 1 + (int) Math.round(v * 9));
        slider(g, left, y + 38, 150, "Ponowny skan: " + s.rescanRadius + " chunków", (s.rescanRadius - 2) / 10.0,
                v -> s.rescanRadius = 2 + (int) Math.round(v * 10));
        button(g, left, y + 66, 150, "Przywróć ukryte spoty", false, scanner::unignoreAll);
        button(g, left, y + 80, 150, "Usuń logout spoty", false, () -> {
            scanner.logouts.clear();
            scanner.saveMarks();
        });
        button(g, left, y + 94, 150, "Zapomnij skrzynie", false, () -> {
            scanner.chests.clear();
            scanner.saveChests();
        });

        toggle(g, right, y, "Gracze na mapie", s.showPlayers, () -> s.showPlayers = !s.showPlayers);
        toggle(g, right, y + 14, "Nicki graczy", s.playerNames, () -> s.playerNames = !s.playerNames);
        toggle(g, right, y + 28, "Logout spoty", s.showLogouts, () -> s.showLogouts = !s.showLogouts);
        toggle(g, right, y + 42, "Logouty w świecie", s.logoutsInWorld, () -> s.logoutsInWorld = !s.logoutsInWorld);
        toggle(g, right, y + 56, "Ulubione w świecie", s.favoritesInWorld,
                () -> s.favoritesInWorld = !s.favoritesInWorld);
        toggle(g, right, y + 70, "Cieniowanie terenu", s.shading, () -> s.shading = !s.shading);
        toggle(g, right, y + 84, "Siatka", s.grid, () -> s.grid = !s.grid);
        toggle(g, right, y + 98, "Procenty na mapie", s.labels, () -> s.labels = !s.labels);
    }

    private void notifications(GuiGraphicsExtractor g, int x, int y) {
        Settings s = scanner.settings;
        int left = x + 6, right = x + 160;
        toggle(g, left, y, "Okienka", s.notifications, () -> s.notifications = !s.notifications);
        slider(g, left, y + 16, 150, "Od pewności: " + s.notifyConfidence + "%", (s.notifyConfidence - 15) / 84.0,
                v -> s.notifyConfidence = 15 + (int) Math.round(v * 84));
        slider(g, right, y + 16, 150, "Głośność: " + s.volume + "%", s.volume / 100.0,
                v -> s.volume = (int) Math.round(v * 100));
        button(g, right, y, 150, "Róg: " + CORNERS[s.corner], false, () -> s.corner = (s.corner + 1) % 4);
        button(g, left, y + 40, 150, "Pokaż przykładowe okienko", false,
                () -> Hud.toast("Baza 72%", "X 1250  Z -340  Aktywna", 0xFF4D4D));
        label(g, "O czym powiadamiać:", left, y + 58, 300, DIM);
        int i = 0;
        for (Signature sig : scanner.signatures) {
            if (sig.structure) continue;
            boolean on = !s.mutedTypes.contains(sig.key);
            button(g, i % 2 == 0 ? left : right, y + 69 + (i / 2) * 13, 150, sig.name, on, () -> {
                if (!s.mutedTypes.remove(sig.key)) s.mutedTypes.add(sig.key);
            });
            i++;
        }
    }
}
