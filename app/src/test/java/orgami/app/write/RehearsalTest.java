package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Outcome.Blocked;
import orgami.app.write.Outcome.Obstacle;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.NewEntry;
import orgami.engine.preferences.InterfacePreferences;

/**
 * How long a capture that was rehearsed may be written: as long as what it was made with stands.
 */
@ExtendWith(HeadlessFx.class)
class RehearsalTest {
  private static final String BEFORE = "* A\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private Path file;

  @BeforeEach
  void open() {
    files = new TestWorkspace(directory);
    file = files.write("a.org", BEFORE);
    preferences("");
    session = files.open();
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void preferences(String settings) {
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
  }

  private static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    HeadlessFx.run(() -> question.accept(answer::set));
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  private Capture.Ready rehearse() {
    Capture capture =
        new Capture(
            file,
            Optional.empty(),
            false,
            new CaptureEntry(
                new CaptureEntry.Target.TopLevel(),
                CaptureEntry.Position.LAST,
                NewEntry.titled("New")));
    Capture.Rehearsal rehearsal = ask(done -> session.writer().rehearse(capture, done));
    return rehearsal.ready().orElseThrow();
  }

  private Outcome write(Capture.Ready ready) {
    return ask(done -> session.writer().write(ready, done));
  }

  private void change(String settings, Predicate<SessionState> followed) {
    preferences(settings);
    session.refresh();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready && followed.test(state));
  }

  private void assertRefused(Capture.Ready old) {
    Blocked blocked = assertInstanceOf(Blocked.class, write(old));
    assertEquals(Obstacle.CLOSED, blocked.obstacle());
    // Nor when the user insists.
    assertInstanceOf(Blocked.class, write(old.overridingPolicy()));
    assertEquals(BEFORE, files.read(file));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[capture.template]]\nname = \"Other\"\nkey = \"o\"\ntarget = { ask = true }\n",
        "[safety]\ndry_run = true\n",
        "[clock]\nin_state = \"NEXT\"\n",
        "[clock]\nout_state = \"WAIT\"\n"
      })
  void otherPreferencesForTheFilesEndIt(String settings) {
    var before = HeadlessFx.call(() -> session.stateProperty().get().preferences());
    Capture.Ready old = rehearse();
    change(settings, state -> !state.preferences().equals(before));
    assertRefused(old);
  }

  /** The folder and the preferences are the same as before, but were left in between. */
  @Test
  void aFolderThatIsOpenedAgainEndsIt() {
    Path other = directory.resolve("other");
    files.write(other.resolve("b.org"), "* B\n".getBytes(StandardCharsets.UTF_8));
    Capture.Ready old = rehearse();
    for (Path folder : List.of(other, files.root())) {
      session.open(List.of(folder));
      TestWorkspace.await(
          session,
          state ->
              state.phase() instanceof Ready
                  && state.content().files().keySet().stream()
                      .allMatch(shown -> shown.startsWith(folder)));
    }
    assertRefused(old);

    assertInstanceOf(Outcome.Finished.class, write(rehearse()));
    assertEquals(BEFORE + "* New\n", files.read(file));
  }

  /** The files are not opened again for the appearance, and what was rehearsed is still right. */
  @Test
  void otherPreferencesForTheInterfaceDoNotEndIt() {
    Capture.Ready old = rehearse();
    change(
        "[ui]\ntheme = \"dark\"\n",
        state -> state.preferences().ui().theme() == InterfacePreferences.Theme.DARK);
    assertInstanceOf(Outcome.Finished.class, write(old));
    assertEquals(BEFORE + "* New\n", files.read(file));
  }
}
