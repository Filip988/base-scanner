package pl.filip.basescanner.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Ustawienia zapisywane w config/basescanner/settings.properties. */
public final class Settings {
    public enum Sort { OCENA, ODLEGLOSC, PEWNOSC }

    public static final int DISTANCE_UNLIMITED = 5000;

    public int minConfidence = 35;
    public int maxDistance = DISTANCE_UNLIMITED;
    public Sort sort = Sort.OCENA;
    public final Set<String> hiddenTypes = new HashSet<>();
    public boolean scanEnabled = true;
    public int scanMillis = 3;
    public int rescanRadius = 6;
    public boolean showPlayers = false;
    public boolean playerNames = false;
    public boolean showLogouts = true;
    public boolean logoutsInWorld = true;
    public boolean favoritesInWorld = true;
    public boolean notifications = true;
    public int notifyConfidence = 60;
    public boolean shading = true;
    public boolean grid = false;
    public boolean labels = true;
    public double zoom = 0.75;
    public boolean showStructures = false;
    public boolean hideBroken = false;
    /** Typy, o ktorych nie powiadamiamy. */
    public final Set<String> mutedTypes = new HashSet<>();
    public int volume = 60;
    /** Pokazuje w karcie spotu, skad wziela sie pozycja i punkty. */
    public boolean debug = false;
    /** 0 = lewy gorny, 1 = prawy gorny, 2 = prawy dolny, 3 = lewy dolny. */
    public int corner = 1;

    public static Settings load(Path file) {
        Settings s = new Settings();
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException e) {
            return s;
        }
        s.minConfidence = number(p, "minConfidence", s.minConfidence, 0, 99);
        s.maxDistance = number(p, "maxDistance", s.maxDistance, 100, DISTANCE_UNLIMITED);
        for (Sort sort : Sort.values()) if (sort.name().equals(p.getProperty("sort"))) s.sort = sort;
        for (String t : p.getProperty("hiddenTypes", "").split(",")) if (!t.isEmpty()) s.hiddenTypes.add(t);
        s.scanEnabled = bool(p, "scanEnabled", s.scanEnabled);
        s.scanMillis = number(p, "scanMillis", s.scanMillis, 1, 10);
        s.rescanRadius = number(p, "rescanRadius", s.rescanRadius, 2, 12);
        s.showPlayers = bool(p, "showPlayers", s.showPlayers);
        s.playerNames = bool(p, "playerNames", s.playerNames);
        s.showLogouts = bool(p, "showLogouts", s.showLogouts);
        s.logoutsInWorld = bool(p, "logoutsInWorld", s.logoutsInWorld);
        s.favoritesInWorld = bool(p, "favoritesInWorld", s.favoritesInWorld);
        s.notifications = bool(p, "notifications", s.notifications);
        s.notifyConfidence = number(p, "notifyConfidence", s.notifyConfidence, 15, 99);
        s.shading = bool(p, "shading", s.shading);
        s.grid = bool(p, "grid", s.grid);
        s.labels = bool(p, "labels", s.labels);
        s.showStructures = bool(p, "showStructures", s.showStructures);
        s.hideBroken = bool(p, "hideBroken", s.hideBroken);
        for (String t : p.getProperty("mutedTypes", "").split(",")) if (!t.isEmpty()) s.mutedTypes.add(t);
        s.debug = bool(p, "debug", s.debug);
        s.volume = number(p, "volume", s.volume, 0, 100);
        s.corner = number(p, "corner", s.corner, 0, 3);
        try {
            s.zoom = Math.max(0.125, Math.min(4, Double.parseDouble(p.getProperty("zoom", "0.75"))));
        } catch (NumberFormatException e) {
            s.zoom = 0.75;
        }
        return s;
    }

    private static int number(Properties p, String key, int def, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(p.getProperty(key, "" + def).trim())));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean bool(Properties p, String key, boolean def) {
        return Boolean.parseBoolean(p.getProperty(key, "" + def));
    }

    public void save(Path file) throws IOException {
        Properties p = new Properties();
        p.setProperty("minConfidence", "" + minConfidence);
        p.setProperty("maxDistance", "" + maxDistance);
        p.setProperty("sort", sort.name());
        p.setProperty("hiddenTypes", String.join(",", hiddenTypes));
        p.setProperty("scanEnabled", "" + scanEnabled);
        p.setProperty("scanMillis", "" + scanMillis);
        p.setProperty("rescanRadius", "" + rescanRadius);
        p.setProperty("showPlayers", "" + showPlayers);
        p.setProperty("playerNames", "" + playerNames);
        p.setProperty("showLogouts", "" + showLogouts);
        p.setProperty("logoutsInWorld", "" + logoutsInWorld);
        p.setProperty("favoritesInWorld", "" + favoritesInWorld);
        p.setProperty("notifications", "" + notifications);
        p.setProperty("notifyConfidence", "" + notifyConfidence);
        p.setProperty("shading", "" + shading);
        p.setProperty("grid", "" + grid);
        p.setProperty("labels", "" + labels);
        p.setProperty("zoom", "" + zoom);
        p.setProperty("showStructures", "" + showStructures);
        p.setProperty("hideBroken", "" + hideBroken);
        p.setProperty("mutedTypes", String.join(",", mutedTypes));
        p.setProperty("volume", "" + volume);
        p.setProperty("debug", "" + debug);
        p.setProperty("corner", "" + corner);
        Files.createDirectories(file.getParent());
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            p.store(out, "Base Scanner");
        }
    }

    /** Struktury do pokazania na mapie (osobno od rankingu). */
    public List<Finding> structures(List<Finding> all, double px, double pz) {
        if (!showStructures) return List.of();
        return all.stream().filter(f -> f.signature().structure && !hiddenTypes.contains(f.signature().key)
                && (Double.isNaN(px) || maxDistance >= DISTANCE_UNLIMITED
                || Math.hypot(f.x() - px, f.z() - pz) <= maxDistance)).toList();
    }

    /** Filtruje i sortuje wyniki; px/pz = pozycja gracza, NaN gdy nieznana (inny wymiar). */
    public List<Finding> apply(List<Finding> all, Set<String> ignored, double px, double pz) {
        boolean known = !Double.isNaN(px);
        List<Finding> out = new ArrayList<>();
        for (Finding f : all) {
            if (f.signature().structure || f.confidence() < minConfidence || hiddenTypes.contains(f.signature().key)
                    || f.isIgnored(ignored)) continue;
            if (hideBroken && f.status() == Finding.Status.BROKEN) continue;
            if (known && maxDistance < DISTANCE_UNLIMITED && Math.hypot(f.x() - px, f.z() - pz) > maxDistance) continue;
            out.add(f);
        }
        Comparator<Finding> best = Comparator.comparingInt(Finding::spotScore).reversed();
        out.sort(switch (sort) {
            case OCENA -> best;
            case PEWNOSC -> Comparator.comparingInt(Finding::confidence).reversed().thenComparing(best);
            case ODLEGLOSC -> known
                    ? Comparator.comparingDouble((Finding f) -> Math.hypot(f.x() - px, f.z() - pz)) : best;
        });
        return out;
    }
}
