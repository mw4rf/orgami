package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.stage.StageStyle;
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
 * The report of a start on a workspace; the task {@code checkMeasure} has it from {@code Main},
 * with the end of the process.
 */
@ExtendWith(HeadlessFx.class)
class SmokeCheckTest {
  private static final Pattern FIRST_FRAME =
      Pattern.compile("smoke: javafx=\\S+ java=\\S+ scheme=\\S+ stage=\\S+ first-frame-ms=(\\d+)");
  private static final Pattern LOADED =
      Pattern.compile("smoke: loaded files=1 entries=[1-9]\\d* rows=\\d+ loaded-ms=(\\d+)");

  @TempDir private Path directory;
  private final ByteArrayOutputStream printed = new ByteArrayOutputStream();

  @Test
  void printsTheFirstFrameThenTheLoadedWorkspaceOnceEach() {
    assertEquals("loaded", report(TestWorkspace.resource("/demo/preferences.toml")));

    // Whole lines are compared: nothing of the files can be there.
    List<String> lines = printed.toString(StandardCharsets.UTF_8).lines().toList();
    assertEquals(2, lines.size(), lines.toString());
    long firstFrame = millis(FIRST_FRAME, lines.getFirst());
    long loaded = millis(LOADED, lines.getLast());
    assertTrue(0 < firstFrame && firstFrame <= loaded, firstFrame + " then " + loaded);
  }

  @Test
  void anotherFolderIsNotReportedAsLoaded() {
    assertEquals(
        "another folder is open than that of the area",
        report("[workspace]\nroots = [\"~/other\"]\n"));
    assertOnlyTheFirstFrame();
  }

  @Test
  void aWorkspaceThatCannotBeReadIsNotReportedAsLoaded() {
    String problem = report("[workspace\n");
    assertTrue(problem.startsWith("the workspace was not loaded, SessionState["), problem);
    assertOnlyTheFirstFrame();
  }

  private void assertOnlyTheFirstFrame() {
    List<String> lines = printed.toString(StandardCharsets.UTF_8).lines().toList();
    assertEquals(1, lines.size(), lines.toString());
    millis(FIRST_FRAME, lines.getFirst());
  }

  private static long millis(Pattern pattern, String line) {
    Matcher matcher = pattern.matcher(line);
    assertTrue(matcher.matches(), line);
    return Long.parseLong(matcher.group(1));
  }

  /** Returns "loaded", or what went wrong. */
  private String report(String preferences) {
    TestWorkspace files = new TestWorkspace(directory.resolve("other"));
    Path root = directory.resolve("run");
    byte[] demo = TestWorkspace.resource("/demo/demo.org").getBytes(StandardCharsets.UTF_8);
    files.write(root.resolve("home/org/agenda/demo.org"), demo);
    files.write(root.resolve("home/other/demo.org"), demo);
    files.write(
        root.resolve("data/preferences.toml"), preferences.getBytes(StandardCharsets.UTF_8));
    AotTraining.Area area = AotTraining.Area.of(root);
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
            Workbench workbench =
                new Workbench(made, session, Background.standard(), messages, (_, _, _, _) -> {});
            SmokeCheck.reportLoading(
                made.stage(),
                session,
                workbench,
                area.workspace(),
                new PrintStream(printed, true, StandardCharsets.UTF_8),
                () -> end.complete("loaded"),
                end::complete);
            return made;
          });
      HeadlessFx.show(window.stage(), 1000, 760);
      session.start();
      HeadlessFx.waitUntil("report", Duration.ofMinutes(2), end::isDone);
      return end.join();
    } finally {
      session.close();
      session.closed().toCompletableFuture().orTimeout(1, TimeUnit.MINUTES).join();
    }
  }
}
