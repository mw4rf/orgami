package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.session.Session;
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
  private TestWorkspace files;

  @AfterEach
  void close() {
    if (files != null) {
      files.close();
    }
  }

  @Test
  void showsEveryViewAndLeavesTheOrgFilesAlone() {
    files = new TestWorkspace(directory).withDemo();
    Map<Path, String> before = content();

    assertEquals("list inspector day outline week month editor dry-run", train());

    files.close();
    assertEquals(before, content());
    // What a session keeps for itself is in its directory; nothing went to the home directory.
    assertTrue(Files.isDirectory(files.data()));
    assertTrue(Files.notExists(files.home()));
  }

  @Test
  void aRunThatCannotShowAViewSaysSo() {
    files = new TestWorkspace(directory).withDemo();
    files.preferences("[workspace\n");
    String problem = train();
    assertTrue(problem.startsWith("list failed, SessionState["), problem);
  }

  @Test
  void everyPlaceIsInTheDirectoryOfTheRun() throws IOException {
    Path root = directory.resolve("run");
    assertThrows(IllegalArgumentException.class, () -> AotTraining.Area.of(root));
    Files.createDirectories(root.resolve("workspace"));
    // Such as a folder of Org files, given by mistake: nothing may be written there.
    assertThrows(IllegalArgumentException.class, () -> AotTraining.Area.of(root));
    Files.createDirectories(root.resolve("data"));
    Files.writeString(root.resolve("data/preferences.toml"), "");

    AotTraining.Area area = AotTraining.Area.of(root.resolve("../run"));
    for (Path place : new Path[] {area.data(), area.workspace(), area.home()}) {
      assertEquals(root.toAbsolutePath().normalize(), place.getParent());
    }
  }

  /** Returns the report of a run, or what it says went wrong. */
  private String train() {
    Session session = files.session(Optional.of(files.root()));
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
          Background background = Background.standard();
          Workbench workbench =
              new Workbench(made, session, background, messages, (_, _, _, _) -> {});
          new AotTraining(made, session, workbench, background, messages)
              .start(end::complete, end::complete);
          return made;
        });
    HeadlessFx.show(window.stage(), 1000, 760);
    session.start();
    HeadlessFx.waitUntil("training", Duration.ofMinutes(2), end::isDone);
    return end.join();
  }

  private Map<Path, String> content() {
    Map<Path, String> content = new TreeMap<>();
    try (Stream<Path> paths = Files.walk(files.root())) {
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
