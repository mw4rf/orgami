package orgami.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/** Files for the tests, made of a text and of the TOML text of the preferences. */
public final class Files {
  private Files() {}

  public static OrgFile file(String path, String preferences, String text) {
    return new SettingsReader(preferences(preferences)).read(Path.of(path), SourceText.of(text));
  }

  /** Whether a file of this system can have a name: Windows has none with a colon or a star. */
  public static boolean canBeNamed(String name) {
    try {
      Path.of(name);
      return true;
    } catch (InvalidPathException e) {
      return false;
    }
  }

  public static Preferences preferences(String text) {
    PreferencesResult result = new PreferencesReader().read(text);
    assertEquals(List.of(), problems(result));
    return result.preferences();
  }

  /**
   * The problems of a file, without the remarks on keys that nothing follows yet and on a language
   * whose days the runtime cannot name.
   */
  public static List<PreferenceProblem> problems(PreferencesResult result) {
    return result.problems().stream()
        .filter(problem -> problem.severity() != PreferenceProblem.Severity.NOTE)
        .filter(problem -> !problem.message().startsWith("the names of the days are not known"))
        .toList();
  }

  /** The demonstration file under the sample preferences. */
  public static OrgFile demo() {
    return file("demo.org", resource("/demo/preferences.toml"), resource("/demo/demo.org"));
  }

  public static String resource(String name) {
    try (InputStream stream = Files.class.getResourceAsStream(name)) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
