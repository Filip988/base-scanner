package pl.filip.basescanner.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Zawartosc skrzyn, ktore gracz sam otworzyl. */
public final class Chests {
    public record Item(String id, String name, int count) {}
    public record Chest(String dimension, int x, int y, int z, long time, List<Item> items) {}
    public record Match(Chest chest, int count, String example) {}

    private final Map<String, Chest> chests = new LinkedHashMap<>();

    private static String key(Chest c) { return c.dimension + "," + c.x + "," + c.y + "," + c.z; }

    public void put(Chest chest) { chests.put(key(chest), chest); }

    public int size() { return chests.size(); }

    public void clear() { chests.clear(); }

    /** Szuka po nazwie lub id; pusta fraza = wszystkie skrzynie. Najwiecej sztuk najpierw. */
    public List<Match> search(String query, String dimension) {
        String q = query.strip().toLowerCase(Locale.ROOT);
        List<Match> out = new ArrayList<>();
        for (Chest c : chests.values()) {
            if (!c.dimension.equals(dimension)) continue;
            int count = 0;
            String example = "";
            for (Item i : c.items) {
                if (q.isEmpty() || i.name.toLowerCase(Locale.ROOT).contains(q) || i.id.contains(q.replace(' ', '_'))) {
                    count += i.count;
                    if (example.isEmpty()) example = i.name;
                }
            }
            if (count > 0) out.add(new Match(c, count, example));
        }
        out.sort(Comparator.comparingInt(Match::count).reversed());
        return out;
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').replace(';', ',').replace('|', '/');
    }

    public void save(Path file) throws IOException {
        List<String> lines = new ArrayList<>();
        for (Chest c : chests.values()) {
            StringJoiner items = new StringJoiner(";");
            for (Item i : c.items) items.add(i.id + "|" + i.count + "|" + clean(i.name));
            lines.add(c.dimension + "\t" + c.x + "\t" + c.y + "\t" + c.z + "\t" + c.time + "\t" + items);
        }
        Files.createDirectories(file.getParent());
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    public void load(Path file) {
        chests.clear();
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        for (String line : lines) {
            String[] a = line.split("\t", -1);
            if (a.length != 6) continue;
            try {
                List<Item> items = new ArrayList<>();
                for (String part : a[5].split(";")) {
                    String[] i = part.split("\\|", 3);
                    if (i.length == 3) items.add(new Item(i[0], i[2], Integer.parseInt(i[1])));
                }
                put(new Chest(a[0], Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]),
                        Long.parseLong(a[4]), items));
            } catch (NumberFormatException e) {
                // uszkodzona linia: pomijamy
            }
        }
    }
}
