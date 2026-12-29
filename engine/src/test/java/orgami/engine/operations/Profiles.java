package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.tomlj.TomljSyntax;

/** The preferences under which the cases were recorded. */
final class Profiles {
  private Profiles() {}

  /**
   * Returns a profile with the settings of a case on top, as {@code orgami-oracle-toml-merge} lays
   * them: tables are merged, any other value replaces the one below.
   */
  static Preferences preferences(String profile, String settings) {
    Map<String, Object> below =
        switch (profile) {
          case "org-defaults" -> Map.of();
          case "sample-preferences" -> plain(sample());
          default -> throw new IllegalArgumentException("profile " + profile);
        };
    Map<String, Object> merged = merged(below, plain(settings));
    PreferencesResult result =
        new PreferencesReader()
            .read(
                merged.entrySet().stream()
                    .map(entry -> quoted(entry.getKey()) + " = " + written(entry.getValue()))
                    .collect(Collectors.joining("\n")));
    // A case may replace the keywords that other parts of the sample name: that is a warning.
    assertEquals(List.of(), result.errors());
    return result.preferences();
  }

  private static String sample() {
    try {
      return Files.readString(
          Path.of(System.getProperty("orgami.examples.directory")).resolve("preferences.toml"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Map<String, Object> plain(String toml) {
    TomlDocument document = new TomljSyntax().parse(toml);
    assertEquals(List.of(), document.errors());
    return document.root().plain();
  }

  private static Map<String, Object> merged(Map<String, Object> below, Map<String, Object> above) {
    Map<String, Object> merged = new LinkedHashMap<>(below);
    above.forEach((key, value) ->
        merged.merge(
            key,
            value,
            (old, now) ->
                old instanceof Map<?, ?> first && now instanceof Map<?, ?> second
                    ? merged(table(first), table(second))
                    : now));
    return merged;
  }

  private static Map<String, Object> table(Map<?, ?> map) {
    Map<String, Object> table = new LinkedHashMap<>();
    map.forEach((key, value) -> table.put((String) key, value));
    return table;
  }

  private static String written(Object value) {
    return switch (value) {
      case String text -> quoted(text);
      case List<?> items ->
          items.stream().map(Profiles::written).collect(Collectors.joining(", ", "[", "]"));
      case Map<?, ?> map ->
          table(map).entrySet().stream()
              .map(entry -> quoted(entry.getKey()) + " = " + written(entry.getValue()))
              .collect(Collectors.joining(", ", "{", "}"));
      default -> value.toString();
    };
  }

  private static String quoted(String text) {
    return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + '"';
  }
}
