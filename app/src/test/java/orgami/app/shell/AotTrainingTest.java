package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.platform.DataDirectory;
import orgami.app.session.Environment;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.work.Background;
import orgami.engine.preferences.InterfacePreferences;

/**
 * The run itself; the task {@code checkTraining} runs it in a JVM of its own, from {@code Main}.
 */
@ExtendWith(HeadlessFx.class)
class AotTrainingTest {
  @TempDir private Path directory;
  private AotTraining.Area area;

  /** The preferences are those of the demonstration as they are: their folder is {@code ~/org}. */
  @BeforeEach
  void prepare() throws IOException {
    Path root = directory.resolve("run");
    write(root.resolve("data/preferences.toml"), TestWorkspace.resource("/demo/preferences.toml"));
    write(root.resolve("home/org/agenda/demo.org"), TestWorkspace.resource("/demo/demo.org"));
    area = AotTraining.Area.of(root);
  }

  @Test
  void showsEveryViewAndLeavesTheOrgFilesAlone() {
    Map<Path, String> before = content();
    assertEquals("list inspector day outline week month editor dry-run", train());
    assertEquals(before, content());
  }

  @Test
  void aRunThatCannotShowAViewSaysSo() throws IOException {
    write(area.data().resolve("preferences.toml"), "[workspace\n");
    String problem = train();
    assertTrue(problem.startsWith("list failed, SessionState["), problem);
  }

  @Test
  void aRunWithAnotherFolderSaysSo() throws IOException {
    write(area.home().resolve("other/a.org"), "* TODO One\n");
    write(area.data().resolve("preferences.toml"), "[workspace]\nroots = [\"~/other\"]\n");
    assertEquals("list has another folder open than that of the run", train());
  }

  @Test
  void theSessionTakesEveryPlaceFromTheDirectoryOfTheRun() {
    // The build gives the tests a home of their own; without it this test must not go on.
    Path user = Path.of(System.getProperty("user.home"));
    assertTrue(user.endsWith("test-home"), "the tests run in the home directory of the user");

    Environment environment = area.environment();
    assertEquals(area.data(), environment.dataDirectory());
    assertEquals(area.home(), environment.home());
    assertEquals(Optional.empty(), environment.workspace());
    for (Path place : List.of(area.data(), area.home(), area.workspace())) {
      assertTrue(place.startsWith(area.directory()), place.toString());
    }
    assertNotEquals(user, environment.home());
    assertNotEquals(DataDirectory.current(), environment.dataDirectory());

    Session session = new Session(environment);
    try {
      session.start();
      SessionState state =
          TestWorkspace.await(session, value -> value.phase() instanceof SessionState.Ready);
      // The preferences say ~/org.
      assertEquals(List.of(area.workspace()), state.content().roots());
      assertEquals(1, state.content().files().size());
    } finally {
      close(session);
    }
  }

  @Test
  void aDirectoryThatWasNotMadeForARunIsRefused() throws IOException {
    Path root = directory.resolve("mistake");
    assertThrows(IllegalArgumentException.class, () -> AotTraining.Area.of(root));
    // Such as a home directory with Org files, given by mistake: nothing may be written there.
    Files.createDirectories(root.resolve("home/org"));
    assertThrows(IllegalArgumentException.class, () -> AotTraining.Area.of(root));
  }

  /** Returns the report of a run, or what it says went wrong. */
  private String train() {
    Session session = new Session(area.environment());
    try {
      CompletableFuture<String> end = new CompletableFuture<>();
      MainWindow window =
          HeadlessFx.call(() -> {
            Messages messages = Messages.load(Messages.Language.ENGLISH);
            MainWindow made =
                new MainWindow(
                    StageStyle.EXTENDED,
                    () -> false,
                    InterfacePreferences.DEFAULTS,
                    messages,
                    new Commands(messages, Map.of()),
                    WindowState.DEFAULT);
            Background background = TestWorkspace.background();
            Workbench workbench =
                new Workbench(made, session, background, messages, (_, _, _, _) -> {});
            new AotTraining(area.workspace(), made, session, workbench, background, messages)
                .start(end::complete, end::complete);
            return made;
          });
      HeadlessFx.show(window.stage(), 1000, 760);
      session.start();
      HeadlessFx.waitUntil("training", Duration.ofMinutes(2), end::isDone);
      return end.join();
    } finally {
      close(session);
    }
  }

  private static void close(Session session) {
    session.close();
    session.closed().toCompletableFuture().orTimeout(1, TimeUnit.MINUTES).join();
  }

  private static void write(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
  }

  private Map<Path, String> content() {
    Map<Path, String> content = new TreeMap<>();
    try (Stream<Path> paths = Files.walk(area.home())) {
      paths.filter(Files::isRegularFile).forEach(path -> content.put(path, read(path)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return content;
  }

  private static String read(Path file) {
    try {
      return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
