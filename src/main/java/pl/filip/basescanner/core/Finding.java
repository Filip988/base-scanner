package pl.filip.basescanner.core;

import java.util.List;

/**
 * Wykryty obiekt. confidence 0-99 to punktacja poszlak, nie prawdopodobienstwo.
 * activity -1 = za krotko obserwowany.
 */
public record Finding(Signature signature, int x, int y, int z, int confidence, int activity,
                      List<String> reasons, int spotScore) {
    /** Stabilny identyfikator (z dokladnoscia do chunka) - do ukrywania falszywych trafien. */
    public String id() { return signature.key + "@" + (x >> 4) + "," + (z >> 4); }
}
