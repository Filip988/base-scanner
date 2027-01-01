package pl.filip.basescanner.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Zapisany punkt: ulubiony spot (key = typ) albo logout spot (key = UUID gracza).
 * value = pewnosc spotu, time = kiedy zapisany.
 */
public record Mark(String dimension, String key, String name, int color, int x, int y, int z, int value, long time, String note) {

    public Mark(String dimension, String key, String name, int color, int x, int y, int z, int value, long time) {
        this(dimension, key, name, color, x, y, z, value, time, "");
    }

    public Mark renamed(String newName, String newNote) {
        return new Mark(dimension, key, newName, color, x, y, z, value, time, newNote);
    }

    public static List<Mark> load(Path file) {
        List<Mark> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] a = line.split("\t", -1);
                if (a.length != 9 && a.length != 10) continue;
                try {
                    out.add(new Mark(a[0], a[1], a[2], Integer.parseInt(a[3]), Integer.parseInt(a[4]),
                            Integer.parseInt(a[5]), Integer.parseInt(a[6]), Integer.parseInt(a[7]), Long.parseLong(a[8]), a.length > 9 ? a[9] : ""));
                } catch (NumberFormatException e) {
                    // uszkodzona linia: pomijamy
                }
            }
        } catch (IOException e) {
            // brak pliku = brak punktow
        }
        return out;
    }

    public static void save(Path file, List<Mark> marks) throws IOException {
        List<String> lines = new ArrayList<>();
        for (Mark m : marks) {
            lines.add(String.join("\t", m.dimension, m.key, m.name.replace('\t', ' ').replace('\n', ' '),
                    "" + m.color, "" + m.x, "" + m.y, "" + m.z, "" + m.value, "" + m.time, m.note.replace('\t', ' ').replace('\n', ' ')));
        }
        Files.createDirectories(file.getParent());
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    /** Czy to ten sam obiekt co wynik skanowania (srodek moze sie lekko przesuwac). */
    public boolean sameSpot(String dim, String type, int fx, int fz) {
        return dimension.equals(dim) && key.equals(type) && Math.hypot(x - fx, z - fz) < 48;
    }
}
