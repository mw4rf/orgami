package orgami.engine.preferences;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable copies that {@code java.util} does not offer. */
final class Copies {
  private Copies() {}

  /** Copies a map and keeps its order, which {@code Map.copyOf} does not. */
  static <K, V> Map<K, V> ordered(Map<K, V> map) {
    return Collections.unmodifiableMap(new LinkedHashMap<>(map));
  }
}
