package pl.filip.basescanner.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import pl.filip.basescanner.core.Mark;

/** Wlasna nazwa i notatka ulubionego spotu. */
final class NoteScreen extends UiScreen {
    private static final int W = 240, H = 110;

    private final Screen parent;
    private final Scanner scanner;
    private final Mark mark;
    private String name, note;

    NoteScreen(Screen parent, Scanner scanner, Mark mark) {
        super("Edytuj ulubiony");
        this.parent = parent;
        this.scanner = scanner;
        this.mark = mark;
        this.name = mark.name();
        this.note = mark.note();
    }

    @Override
    protected void init() {
        int x = (width - W) / 2 + 8, y = (height - H) / 2;
        EditBox nameBox = new EditBox(font, x, y + 22, W - 16, 16, Component.literal("Nazwa"));
        nameBox.setMaxLength(40);
        nameBox.setValue(name);
        nameBox.setResponder(v -> name = v);
        EditBox noteBox = new EditBox(font, x, y + 56, W - 16, 16, Component.literal("Notatka"));
        noteBox.setMaxLength(120);
        noteBox.setValue(note);
        noteBox.setResponder(v -> note = v);
        addRenderableWidget(nameBox);
        addRenderableWidget(noteBox);
        setInitialFocus(nameBox);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    private void save() {
        int i = scanner.favorites.indexOf(mark);
        if (i >= 0) {
            scanner.favorites.set(i, mark.renamed(name.isBlank() ? mark.name() : name.strip(), note.strip()));
            scanner.saveMarks();
        }
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        beginFrame(mx, my);
        int x = (width - W) / 2, y = (height - H) / 2;
        card(g, x, y, W, H, PANEL);
        label(g, "Nazwa", x + 8, y + 10, W - 16, DIM);
        label(g, "Notatka", x + 8, y + 44, W - 16, DIM);
        super.extractRenderState(g, mx, my, delta);
        button(g, x + 8, y + H - 20, 108, "Zapisz", true, this::save);
        button(g, x + W - 116, y + H - 20, 108, "Anuluj", false, this::onClose);
    }
}
