package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.store.ChangeDetector;

/** What the application takes from the machine. */
class EnvironmentTest {
  private static final Pattern NEVER_OBJECTS =
      Pattern.compile("WritePolicy\\s*\\.\\s*(ALWAYS|\\*)|Answer\\s*\\.\\s*Allow");

  @Test
  void onlyATildeThatIsAWholeNameStandsForTheHome() {
    Path home = Path.of("/home/of/test").toAbsolutePath();
    Environment environment =
        Environment.of(Path.of("/data").toAbsolutePath(), home, Optional.empty());

    assertEquals(home, environment.expanded("~"));
    assertEquals(home, environment.expanded("~/"));
    assertEquals(home.resolve("a/b.css"), environment.expanded("~/a/./b.css"));
    // The home of another user is not known, and a file may have such a name. Without the home, a
    // relative path stays one: the system takes it from the directory where the application starts.
    for (String written : List.of("~name", "~name/own.css", "~backup.css", "a/~/b", "a/b", "b")) {
      assertEquals(Path.of(written), environment.expanded(written), written);
    }
    assertEquals(Path.of("/a/~/b"), environment.expanded("/a/~/b"));
  }

  /** The policy that never objects is for tests: the application heeds the locks of Emacs. */
  @Test
  void noCodeOfTheApplicationWritesWithoutAskingEmacs() throws IOException {
    List<Path> sources;
    try (var files = Files.walk(Path.of("src", "main", "java"))) {
      sources = files.filter(file -> file.toString().endsWith(".java")).toList();
    }
    assertFalse(sources.isEmpty());
    for (Path source : sources) {
      assertEquals(
          0, NEVER_OBJECTS.matcher(Files.readString(source)).results().count(), () -> "" + source);
    }
  }

  @Test
  void howOftenIsLookedIsThatOfThePreferences() {
    Environment environment =
        Environment.of(
            Path.of("/data").toAbsolutePath(), Path.of("/home").toAbsolutePath(), Optional.empty());

    assertEquals(
        ChangeDetector.Timing.DEFAULT, environment.timing().apply(WorkspacePreferences.DEFAULTS));
    WorkspacePreferences wanted =
        new PreferencesReader()
            .read("[workspace]\npoll_seconds = 20\nverify_minutes = 45\n")
            .preferences()
            .workspace();
    assertEquals(
        new ChangeDetector.Timing(
            Duration.ofSeconds(20), ChangeDetector.Timing.DEFAULT.wakeUp(), Duration.ofMinutes(45)),
        environment.timing().apply(wanted));
    assertFalse(environment.hostName().get().isBlank());
  }
}
