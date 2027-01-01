package pl.filip.basescanner.core;

import java.util.List;
import java.util.Map;

/**
 * Wykryty obiekt. confidence 0-99 to punktacja poszlak, nie prawdopodobienstwo.
 * activity -1 = za krotko obserwowany.
 */
public record Finding(Signature signature, int x, int y, int z, int confidence, int activity, Status status,
                      List<String> reasons, int spotScore, Map<String, Integer> counts, List<String> debug) {
    public enum Status { ACTIVE, DORMANT, BROKEN, UNKNOWN }

    /** Stabilny identyfikator (z dokladnoscia do chunka) - do ukrywania falszywych trafien. */
    public String id() { return signature.key + "@" + (x >> 4) + "," + (z >> 4); }

    /** Czy zapisany identyfikator dotyczy tego obiektu (srodek moze sie przesunac o chunk). */
    public boolean matchesId(String saved) {
        int at = saved.indexOf('@'), comma = saved.indexOf(',');
        if (at < 0 || comma < at || !saved.substring(0, at).equals(signature.key)) return false;
        try {
            return Math.abs(Integer.parseInt(saved.substring(at + 1, comma)) - (x >> 4)) <= 1
                    && Math.abs(Integer.parseInt(saved.substring(comma + 1)) - (z >> 4)) <= 1;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public boolean isIgnored(java.util.Set<String> ignored) {
        return ignored.stream().anyMatch(this::matchesId);
    }

    public String statusName() {
        boolean base = signature.key.equals("base");
        return switch (status) {
            case ACTIVE -> base ? "Aktywna" : "Działa";
            case DORMANT -> "Uśpiona";
            case BROKEN -> base ? "Uszkodzona/ruina?" : "Uszkodzona?";
            case UNKNOWN -> "Nie wiadomo";
        };
    }
}
