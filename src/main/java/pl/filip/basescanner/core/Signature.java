package pl.filip.basescanner.core;

import java.util.*;

/** Jedna definicja bazy lub farmy, wczytana z signatures.txt. */
public final class Signature {
    public record Signal(List<String> ids, int min, int full, int weight, boolean entity) {}
    public record Rule(List<String> ids, int min, int value) {}
    public record Require(List<String> ids, int min) {}

    public final String key;
    public String name;
    public int color = 0xFFFFFF;
    public final List<Signal> signals = new ArrayList<>();
    public final List<Rule> penalties = new ArrayList<>();
    public final List<Require> requires = new ArrayList<>();
    public final List<String> built = new ArrayList<>();
    public final List<String> active = new ArrayList<>();
    /** Struktura swiata (wioska itp.), a nie spot gracza. */
    public boolean structure;
    /** Tylko w tym wymiarze; null = wszedzie. */
    public String dimension;
    /** Moby, ktore powinny tam stale siedziec. */
    public final List<String> residents = new ArrayList<>();
    /** base = rozlegle laczenie; strong/noisy = ciasne (farmy). */
    public String profile = "strong";
    public String shortName;
    /** Kotwice: wagi do pozycji XYZ (a dla bazy takze do progu wejscia). */
    public final List<Rule> anchors = new ArrayList<>();
    public int requireAnchor;
    /** Premia za liczbe roznych rodzajow kotwic: {ile, punkty}. */
    public final List<int[]> combos = new ArrayList<>();
    /** Zalanie: od ilu procent wyposazenia przy wodzie i jaka kara. */
    public int floodPercent, floodPenalty;
    /** Ten obiekt ustepuje, gdy w tym samym miejscu jest ktorys z wymienionych. */
    public final List<String> yieldsTo = new ArrayList<>();
    /** Tyle pol rozlanej wody oznacza zalanie; 0 = nie sprawdzamy. */
    public int spill;
    /** Bloki swiadczace o zniszczeniach i od ilu. */
    public Require grief;

    private Signature(String key) { this.key = key; this.name = key; }

    public String label() {
        return shortName != null ? shortName : name;
    }

    /** Wzorzec: dokladny id albo *koncowka. */
    public static boolean matches(List<String> patterns, String id) {
        for (String p : patterns) {
            if (p.startsWith("*") ? id.endsWith(p.substring(1)) : id.equals(p)) return true;
        }
        return false;
    }

    public static List<Signature> parse(String text) {
        List<Signature> out = new ArrayList<>();
        Signature cur = null;
        int lineNo = 0;
        for (String raw : text.split("\n")) {
            lineNo++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                if (line.startsWith("[")) {
                    cur = new Signature(line.substring(1, line.indexOf(']')));
                    out.add(cur);
                    continue;
                }
                int eq = line.indexOf('=');
                String k = line.substring(0, eq).strip();
                String v = line.substring(eq + 1).strip();
                String[] a = v.split("\\s+");
                List<String> ids = List.of(a[0].split("\\|"));
                switch (k) {
                    case "name" -> cur.name = v;
                    case "color" -> cur.color = Integer.parseInt(v, 16);
                    case "signal", "entity" -> cur.signals.add(new Signal(ids, Integer.parseInt(a[1]),
                            Math.max(1, Integer.parseInt(a[2])), Integer.parseInt(a[3]), k.equals("entity")));
                    case "penalty" -> cur.penalties.add(new Rule(ids, Integer.parseInt(a[1]), Integer.parseInt(a[2])));
                    case "require" -> cur.requires.add(new Require(ids, Integer.parseInt(a[1])));
                    case "built" -> cur.built.addAll(ids);
                    case "active" -> cur.active.addAll(ids);
                    case "profile" -> cur.profile = v;
                    case "short" -> cur.shortName = v;
                    case "anchor" -> cur.anchors.add(new Rule(ids, 1, Integer.parseInt(a[1])));
                    case "require_anchor" -> cur.requireAnchor = Integer.parseInt(v);
                    case "combo" -> cur.combos.add(new int[]{Integer.parseInt(a[0]), Integer.parseInt(a[1])});
                    case "flood" -> {
                        cur.floodPercent = Integer.parseInt(a[0]);
                        cur.floodPenalty = Integer.parseInt(a[1]);
                    }
                    case "yields_to" -> cur.yieldsTo.addAll(ids);
                    case "spill" -> cur.spill = Integer.parseInt(v);
                    case "structure" -> cur.structure = v.equals("true");
                    case "dimension" -> cur.dimension = v;
                    case "residents" -> cur.residents.addAll(ids);
                    case "grief" -> cur.grief = new Require(ids, Integer.parseInt(a[1]));
                    default -> throw new IllegalArgumentException("nieznany klucz " + k);
                }
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("signatures.txt, linia " + lineNo + ": " + raw, e);
            }
        }
        return out;
    }

    /** Czy dany blok w ogole interesuje te sygnature. */
    public boolean usesBlock(String id) {
        for (Signal s : signals) if (!s.entity && matches(s.ids, id)) return true;
        for (Rule r : penalties) if (matches(r.ids, id)) return true;
        for (Require r : requires) if (matches(r.ids, id)) return true;
        if (grief != null && matches(grief.ids, id)) return true;
        for (Rule r : anchors) if (matches(r.ids, id)) return true;
        return matches(built, id) || matches(active, id);
    }
}
