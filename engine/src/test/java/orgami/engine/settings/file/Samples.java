package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFile.Palette;
import orgami.engine.settings.file.SettingsFile.Platform;
import orgami.engine.settings.file.SettingsFile.Stylesheet;

/** Settings files for the tests. */
final class Samples {
  static final Path ROOT = Path.of(System.getProperty("orgami.repository.directory"));

  static final Head HEAD = Head.of("1.1.0", Instant.parse("2027-01-01T10:15:00Z"), Platform.MACOS);

  static final SettingsFile EMPTY =
      new SettingsFile(
          HEAD, Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Map.of());

  /** What makes a text hard to write in TOML, between ordinary letters. */
  private static final List<String> PIECES =
      List.of(
          "'",
          "''",
          "'''",
          "''''",
          "\"",
          "\"\"\"",
          "\\",
          "\\n",
          "\\u0041",
          "\\\n",
          "\n",
          "\n\n",
          "\r\n",
          "\r",
          "\t",
          " ",
          "#",
          " = ",
          "[a]",
          "{",
          "}",
          "a",
          "b c",
          "\u00e9",
          "e\u0301",
          "\0",
          "\u0001",
          "\b",
          "\f",
          "\u001b",
          "\u007f",
          "\u0085",
          "\u2028",
          "\ufeff",
          "\uffff",
          "\ue000",
          "\ud83d\ude00",
          "\udbff\udfff");

  private Samples() {}

  /** The values of the example of plan/CONFIG.md §20. */
  static SettingsFile documented() {
    Map<PreferencePath, Object> arrangement = new LinkedHashMap<>();
    arrangement.put(PreferencePath.of("window", "width"), 1280.0);
    arrangement.put(PreferencePath.of("sidebar", "shown"), true);
    arrangement.put(PreferencePath.of("sidebar", "groups"), List.of("views", "notes"));
    return new SettingsFile(
        HEAD,
        Optional.of("[workspace]\nroots = [\"~/org\"]\n"),
        List.of(new Palette("mine", ".root { -og-accent: #7a1f3d; }\n")),
        Optional.of(new Stylesheet("own.css", ".entry-title { -fx-font-weight: bold; }\n")),
        Optional.of(List.of("editor ~/org/notes/ideas.org")),
        arrangement);
  }

  /** One text in each place that has a text. */
  static SettingsFile everywhere(String text) {
    return new SettingsFile(
        HEAD,
        Optional.of(text),
        List.of(new Palette("one", text), new Palette("two", text)),
        Optional.of(new Stylesheet("own.css", text)),
        Optional.of(List.of(text, "", text)),
        Map.of(
            PreferencePath.of("top"), text,
            PreferencePath.of("a", "text"), text,
            PreferencePath.of("a", "b", "texts"), List.of(text, text)));
  }

  static String text(Random random) {
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(12); i > 0; i--) {
      text.append(PIECES.get(random.nextInt(PIECES.size())));
    }
    return text.toString();
  }

  static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  static byte[] written(SettingsFile file) {
    return bytes(SettingsWriter.write(file));
  }

  static String repositoryFile(String path) {
    try {
      return Files.readString(ROOT.resolve(path));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static void assertReadBack(SettingsFile file, String message) {
    SettingsReader.Result result = SettingsReader.read(written(file), file.arrangement().keySet());

    assertEquals(new SettingsReader.Read(file, 0), result, message);
  }

  static SettingsReader.Refused refused(String text, Set<PreferencePath> arrangement) {
    return assertInstanceOf(
        SettingsReader.Refused.class, SettingsReader.read(bytes(text), arrangement));
  }
}
