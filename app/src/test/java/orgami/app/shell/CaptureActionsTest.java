package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.work.Background;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.edit.LineDiff;
import orgami.store.FileSnapshot;
import orgami.store.Retention;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;

/**
 * The capture while the preferences change between a rehearsal and its write. The test runs what is
 * for the thread of the session and for the background, so that the order is certain.
 */
@ExtendWith(HeadlessFx.class)
class CaptureActionsTest {
  private static final String BEFORE = "* A\n";

  @TempDir private Path directory;
  private final Queue<Runnable> posted = new ConcurrentLinkedQueue<>();
  private final Queue<Runnable> work = new ConcurrentLinkedQueue<>();
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private Path file;
  private SessionState state;
  private Writer writer;
  private WriteCoordinator coordinator;
  private MainWindow window;
  private CaptureActions captures;

  @BeforeEach
  void open() {
    files = new TestWorkspace(directory);
    file = files.write("a.org", BEFORE);
    preferences("");
    // It gives the states only; the writer is another one.
    session = files.open();
    state = HeadlessFx.call(() -> session.stateProperty().get());
    Preferences preferences = state.preferences();
    Workspace workspace =
        Workspace.open(
            new WorkspaceSettings(
                List.of(files.root()),
                preferences.workspace().include(),
                preferences.workspace().exclude(),
                preferences.workspace().archives(),
                preferences.workspace().maxFileSizeKb() * 1024L),
            new SettingsReader(preferences)::syntax,
            files.loader);
    workspace.refresh().toCompletableFuture().join();
    coordinator =
        WriteCoordinator.open(
            workspace,
            directory.resolve("other-data"),
            new Retention(1, 1),
            files.policy.apply(preferences),
            Runnable::run);
    writer =
        new Writer(
            new Writer.Host() {
              @Override
              public void post(Runnable task) {
                posted.add(task);
              }

              @Override
              public void catchUp() {}

              @Override
              public Optional<FileSnapshot> current(Path file) {
                return Optional.empty();
              }

              @Override
              public void rescan() {}
            },
            InstantSource.system());
    prepareWriter();
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      captures =
          new CaptureActions(window, writer, new Background(work::add), messages, surroundings());
    });
    HeadlessFx.show(window.stage(), 1000, 900);
  }

  @AfterEach
  void close() {
    coordinator.shutDown().toCompletableFuture().join();
    files.close();
  }

  private void preferences(String settings) {
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
  }

  private void prepareWriter() {
    writer.prepare(
        state.preferences(),
        new OperationRequests(state.preferences(), files.clock),
        Optional.empty());
    writer.open(coordinator);
  }

  private CaptureActions.Surroundings surroundings() {
    return new CaptureActions.Surroundings() {
      @Override
      public SessionState state() {
        return state;
      }

      @Override
      public Optional<SelectedEntry> selected() {
        return Optional.empty();
      }

      @Override
      public Optional<Path> shownFile() {
        return Optional.of(file);
      }

      @Override
      public void keepFolder(Path created, java.util.function.Consumer<Boolean> then) {
        then.accept(true);
      }

      @Override
      public void show(Path shown) {}

      @Override
      public void wrote(Outcome.Finished finished) {}
    };
  }

  /** Runs what waits now, not what comes of it, then lets the interface have the results. */
  private static void runOnce(Queue<Runnable> tasks) {
    Queue<Runnable> now = new ArrayDeque<>();
    while (!tasks.isEmpty()) {
      now.add(tasks.remove());
    }
    now.forEach(Runnable::run);
    HeadlessFx.run(() -> {});
  }

  private void runAll() {
    while (!posted.isEmpty() || !work.isEmpty()) {
      runOnce(work);
      runOnce(posted);
    }
  }

  private boolean shows(String text) {
    return HeadlessFx.call(() ->
        captures.sheet().lines().lines().stream()
            .anyMatch(line -> line.kind() == LineDiff.Kind.ADDED && line.text().contains(text)));
  }

  @Test
  void whatWasRehearsedBeforeThePreferencesChangedIsNotWrittenAndIsRehearsedAgain() {
    HeadlessFx.run(() -> captures.start(false));
    runAll();
    HeadlessFx.run(() -> captures.sheet().title().setText("New"));
    runAll();
    assertTrue(shows("* New"));
    assertFalse(shows(":ID:"));

    HeadlessFx.typeShortcut(KeyCode.ENTER);
    runOnce(posted);
    assertEquals(1, posted.size(), "the write waits");
    preferences("[ids]\nensure = \"created\"\n");
    Preferences old = state.preferences();
    session.refresh();
    SessionState next =
        TestWorkspace.await(
            session, now -> now.phase() instanceof Ready && !now.preferences().equals(old));
    HeadlessFx.run(() -> {
      state = next;
      captures.follow(next);
    });
    prepareWriter();
    // The places are found before the write is refused.
    runOnce(work);
    runAll();

    assertEquals(BEFORE, files.read(file));
    assertTrue(HeadlessFx.call(() -> window.sheets().openProperty().get()));
    assertEquals(
        messages.text("write.blocked.closed"), HeadlessFx.call(() -> captures.sheet().problem()));
    assertTrue(shows(":ID:"), "the lines are those of the new preferences");

    HeadlessFx.typeShortcut(KeyCode.ENTER);
    runAll();
    assertTrue(files.read(file).contains("* New\n:PROPERTIES:\n:ID:"));
  }
}
