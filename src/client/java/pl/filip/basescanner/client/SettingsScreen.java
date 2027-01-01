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
        slider(g, left, y + 15, 150, "Moc skanera: " + s.scanMillis + " ms/tick", (s.scanMillis - 1) / 9.0,
                v -> s.scanMillis = 1 + (int) Math.round(v * 9));
        slider(g, left, y + 37, 150, "Ponowny skan: " + s.rescanRadius + " chunków", (s.rescanRadius - 2) / 10.0,
                v -> s.rescanRadius = 2 + (int) Math.round(v * 10));
        toggle(g, left, y + 61, "Tryb debug", s.debug, () -> s.debug = !s.debug);
        button(g, left, y + 78, 150, "Przywróć ukryte spoty", false, scanner::unignoreAll);
        confirmButton(g, left, y + 92, 150, "Usuń logout spoty", () -> {
            scanner.logouts.clear();
            scanner.saveMarks();
        });
        confirmButton(g, left, y + 106, 150, "Zapomnij skrzynie", () -> {
            scanner.chests.clear();
            scanner.saveChests();
        });

        label(g, "Mapa (2D)", right, y + 2, 150, DIM);
        toggle(g, right, y + 12, "Gracze", s.showPlayers, () -> s.showPlayers = !s.showPlayers);
        toggle(g, right, y + 25, "Nicki graczy", s.playerNames, () -> s.playerNames = !s.playerNames);
        toggle(g, right, y + 38, "Logout spoty", s.showLogouts, () -> s.showLogouts = !s.showLogouts);
        toggle(g, right, y + 51, "Cieniowanie terenu", s.shading, () -> s.shading = !s.shading);
        toggle(g, right, y + 64, "Siatka", s.grid, () -> s.grid = !s.grid);
        toggle(g, right, y + 77, "Procenty na mapie", s.labels, () -> s.labels = !s.labels);
        label(g, "W świecie (3D)", right, y + 94, 150, DIM);
        toggle(g, right, y + 104, "Logout spoty", s.logoutsInWorld, () -> s.logoutsInWorld = !s.logoutsInWorld);
        toggle(g, right, y + 117, "Ulubione", s.favoritesInWorld, () -> s.favoritesInWorld = !s.favoritesInWorld);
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
