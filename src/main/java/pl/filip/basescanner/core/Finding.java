package pl.filip.basescanner.core;

import java.util.List;
import java.util.Map;

/**
 * Wykryty obiekt. confidence 0-99 to punktacja poszlak, nie prawdopodobienstwo.
 * activity -1 = za krotko obserwowany.
 */
public record Finding(Signature signature, int x, int y, int z, int confidence, int activity, Status status,
                      List<String> reasons, int spotScore, Map<String, Integer> counts) {
    public enum Status { ACTIVE, IDLE, BROKEN, UNKNOWN }

    /** Stabilny identyfikator (z dokladnoscia do chunka) - do ukrywania falszywych trafien. */
    public String id() { return signature.key + "@" + (x >> 4) + "," + (z >> 4); }

    public String statusName() {
        boolean base = signature.key.equals("base");
        return switch (status) {
            case ACTIVE -> base ? "Aktywna" : "Działa";
            case IDLE -> base ? "Opuszczona?" : "Nie pracuje";
            case BROKEN -> base ? "Zniszczona?" : "Uszkodzona?";
            case UNKNOWN -> "Nie wiadomo";
        };
    }
}
