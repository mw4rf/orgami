package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.ClockIndicator;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.NoteSheet;
import orgami.app.controls.RunningClockSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ClockState;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Change;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.ArchiveToSibling;
import orgami.engine.operations.ClockIn;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.store.EntryRef;
import orgami.store.OrgText;
import orgami.store.PairResult;
import orgami.store.Retention;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;

/**
 * Clocks started and stopped in the window, down to the bytes of the files, which are those of
 * Emacs (plan/FIDELITY.md, F16).
 */
@ExtendWith(HeadlessFx.class)
class ClockActionsTest {
  private static final Path CASES = Path.of("..", "oracle", "cases");
  private static final String ALL =
      "\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";
  private static final String RUNNING_B =
      "* A\n* B\n:LOGBOOK:\nCLOCK: [2024-02-28 Wed 10:00]\n:END:\n";

  /** A clock that the test moves. */
  private static final class Hand extends Clock {
    private volatile Instant now = Instant.parse("2024-02-29T14:05:00Z");

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }

    @Override
    public Instant instant() {
      return now;
    }

    void set(int hour, int minute) {
      now = LocalDateTime.of(2024, 2, 29, hour, minute).toInstant(ZoneOffset.UTC);
    }
  }

  @TempDir private Path directory;
  private final Hand hand = new Hand();
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = hand;
    files.today = LocalDate.of(2024, 2, 29);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private static <T> T fx(Callable<T> question) {
    if (!Platform.isFxApplicationThread()) {
      return HeadlessFx.call(question);
    }
    try {
      return question.call();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private void open(String text) {
    open(text, "", TestWorkspace.PANES);
  }

  private void open(String text, String settings, InterfacePreferences appearance) {
    file = files.write("a.org", text);
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]" + ALL);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              appearance,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    showAll();
  }

  private void showAll() {
    SidebarLines.click(scene, "All");
    HeadlessFx.waitUntil(
        "list",
        () ->
            list().listProperty().get().size() > 0
                && list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private void select(String title) {
    HeadlessFx.waitUntil(
        "row",
        () ->
            list().listProperty().get().items().stream()
                .anyMatch(item -> item instanceof EntryRow row && row.plainTitle().equals(title)));
    HeadlessFx.run(() -> {
      list().requestFocus();
      assertTrue(list().select(row -> row.plainTitle().equals(title)));
    });
    awaitInspector(title);
  }

  private void awaitInspector(String title) {
    HeadlessFx.waitUntil(
        "inspector",
        () ->
            workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().title().equals(title))
                .isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(ClockActionsTest::all))
        : Stream.of(node);
  }

  private <T extends Node> Optional<T> node(Class<T> type) {
    return fx(() -> all(scene.getRoot()).filter(type::isInstance).map(type::cast).findFirst());
  }

  private Button button(String text) {
    return fx(() ->
        all(scene.getRoot())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(node -> text.equals(node.getText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no button " + text)));
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void awaitFile(Path path, String text) {
    HeadlessFx.waitUntil("file", () -> files.read(path).equals(text));
  }

  private void awaitState(Class<? extends ClockState> kind) {
    HeadlessFx.waitUntil("clock", () -> kind.isInstance(indicator().stateProperty().get()));
    HeadlessFx.awaitLayout(scene);
  }

  private ClockIndicator indicator() {
    return node(ClockIndicator.class).orElseThrow();
  }

  /** The title of the entry whose clock the window shows. */
  private void awaitClock(String title) {
    HeadlessFx.waitUntil(
        "clock of " + title,
        () ->
            indicator().stateProperty().get() instanceof ClockState.Running(var clock, _)
                && clock.entry().title().equals(title));
  }

  private <T extends Node> T awaitSheet(Class<T> type) {
    HeadlessFx.waitUntil("sheet", () -> node(type).isPresent());
    HeadlessFx.awaitLayout(scene);
    return node(type).orElseThrow();
  }

  private void awaitNoSheet() {
    HeadlessFx.waitUntil("no sheet", () -> !window.sheets().openProperty().get());
  }

  private Banner awaitBanner(Banner.Tone tone) {
    HeadlessFx.waitUntil(
        "banner",
        () -> window.banners().banners().stream().anyMatch(banner -> banner.tone() == tone));
    return fx(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.tone() == tone)
            .findFirst()
            .orElseThrow());
  }

  private List<String> texts() {
    return fx(() ->
        all(scene.getRoot())
            .filter(node -> isShown(node))
            .flatMap(node ->
                switch (node) {
                  case Label label -> Stream.of(label.getText());
                  case ButtonBase button -> Stream.of(button.getText());
                  default -> Stream.<String>empty();
                })
            .toList());
  }

  private static boolean isShown(Node node) {
    for (Node at = node; at != null; at = at.getParent()) {
      if (!at.isVisible()) {
        return false;
      }
    }
    return true;
  }

  private static String text(String name) {
    try {
      return Files.readString(CASES.resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private long running() {
    return files.orgFiles().stream()
        .flatMap(one -> files.read(one).lines())
        .filter(line -> line.strip().matches("CLOCK: \\[[^]]*]"))
        .count();
  }

  // --- The bytes that Emacs writes -------------------------------------------

  @Test
  void aClockIsStartedAndStopped() {
    open(text("clock-out/input.org"));
    select("Walk");
    assertTrue(fx(() -> command(CommandId.CLOCK_OUT).disabled().get()));
    assertTrue(fx(() -> command(CommandId.CLOCK_CANCEL).disabled().get()));
    run(CommandId.CLOCK_IN);
    awaitClock("Walk");
    HeadlessFx.waitUntil("not twice", () -> command(CommandId.CLOCK_IN).disabled().get());
    hand.set(15, 12);
    run(CommandId.CLOCK_OUT);
    awaitFile(file, text("clock-out/expected.org"));
    awaitState(ClockState.None.class);

    run(CommandId.UNDO);
    awaitClock("Walk");
    assertEquals("Undo: start of a clock", fx(() -> command(CommandId.UNDO).titleProperty().get()));
    run(CommandId.UNDO);
    awaitFile(file, text("clock-out/input.org"));
    run(CommandId.REDO);
    awaitClock("Walk");
  }

  @Test
  void aClockIsCancelled() {
    open(text("clock-cancel/input.org"));
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitClock("Walk");
    run(CommandId.CLOCK_CANCEL);
    awaitFile(file, text("clock-cancel/expected.org"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aNoteIsAskedForWhereTheFileWantsOne(boolean fromIndicator) {
    open(text("clock-out-note-startup/input.org"));
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitClock("Walk");
    hand.set(15, 12);
    if (fromIndicator) {
      HeadlessFx.click(indicator().stop());
    } else {
      run(CommandId.CLOCK_OUT);
    }
    NoteSheet sheet = awaitSheet(NoteSheet.class);
    assertTrue(texts().contains("Note for the time that was clocked"));
    HeadlessFx.run(() -> sheet.text().setText("Rainy.\nCold."));
    HeadlessFx.run(button(messages.text("note.save"))::fire);
    awaitFile(file, text("clock-out-note-startup/expected.org"));
  }

  // --- One clock at a time ---------------------------------------------------

  @Test
  void theOtherClockOfTheFileIsStopped() {
    String input = text("clock-switch-entry/input.org");
    open(input);
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitClock("Walk");
    String before = files.read(file);
    hand.set(15, 12);
    select("Run");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    List<String> said = texts();
    assertTrue(said.contains("A clock is running"));
    assertTrue(said.contains("Started: Today 14:05, 1:07 so far."), said::toString);
    assertEquals("Stop It Now", fx(() -> ((Button) scene.getFocusOwner()).getText()));
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile(file, text("clock-switch-entry/expected.org"));
    awaitClock("Run");
    run(CommandId.UNDO);
    awaitFile(file, before);
  }

  @Test
  void theClockOfAnotherFileIsStopped() {
    Path target = files.write("target.org", text("clock-switch-file/files/target.org"));
    open(text("clock-switch-file/input.org"));
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitClock("Walk");
    String before = files.read(file);
    hand.set(15, 12);
    select("Run");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    awaitFile(target, text("clock-switch-file/expected/target.org"));
    awaitFile(file, text("clock-switch-file/expected.org"));
    awaitClock("Run");

    // One step for the user.
    run(CommandId.UNDO);
    awaitFile(file, before);
    awaitFile(target, text("clock-switch-file/files/target.org"));
    awaitClock("Walk");
    run(CommandId.REDO);
    awaitFile(target, text("clock-switch-file/expected/target.org"));
    awaitFile(file, text("clock-switch-file/expected.org"));
    awaitClock("Run");
    run(CommandId.UNDO);
    awaitClock("Walk");
    assertEquals(before, files.read(file));
  }

  @Test
  void theOtherFileMayWantANote() {
    Path target = files.write("b.org", "* Run\n");
    open("#+STARTUP: lognoteclock-out\n* Walk\n");
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitClock("Walk");
    String before = files.read(file);
    hand.set(15, 12);
    select("Run");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    NoteSheet sheet = awaitSheet(NoteSheet.class);
    // The note is about the clock that stops.
    assertTrue(
        fx(() ->
            all(sheet)
                .anyMatch(node -> node instanceof Label label && label.getText().equals("Walk"))));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    assertEquals(before, files.read(file));

    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    NoteSheet again = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> again.text().setText("Rainy.\nCold."));
    HeadlessFx.run(button(messages.text("note.save"))::fire);
    awaitFile(file, text("clock-out-note-startup/expected.org"));
    awaitFile(target, "* Run\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 15:12]\n:END:\n");
  }

  @Test
  void aForgottenClockStopsAtAnEarlierTime() {
    open(text("clock-in-dangling-kept/input.org"));
    awaitClock("B");
    select("Walk");
    run(CommandId.CLOCK_IN);
    RunningClockSheet sheet = awaitSheet(RunningClockSheet.class);
    TextField time = fx(() -> (TextField) sheet.lookup(".text-field"));
    assertEquals("It stopped at", time.getAccessibleText());
    Button stopThen = button("Stop It Then");
    assertTrue(fx(stopThen::isDisabled));
    for (String wrong : List.of("soon", "2024-02-28 9:59", "2024-02-29 14:06")) {
      HeadlessFx.run(() -> {
        time.requestFocus();
        time.setText(wrong);
      });
      HeadlessFx.type(KeyCode.ENTER);
      assertTrue(fx(stopThen::isDisabled), wrong);
      assertFalse(fx(time::getAccessibleHelp).isEmpty(), wrong);
    }
    assertEquals(text("clock-in-dangling-kept/input.org"), files.read(file));
    HeadlessFx.run(() -> time.setText("2024-02-28 10:30"));
    assertTrue(texts().contains("Stops: Yesterday 10:30, after 0:30."), () -> "" + texts());
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile(file, text("clock-in-dangling-kept/expected.org"));
  }

  @Test
  void aForgottenClockIsCancelled() {
    open(text("clock-in-dangling-cancelled/input.org"));
    awaitClock("B");
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Cancel It")::fire);
    awaitFile(file, text("clock-in-dangling-cancelled/expected.org"));
  }

  /** The same changes as after the question, without it. */
  @Test
  void thePreferencesStopTheOtherClock() {
    Path target = files.write("target.org", text("clock-switch-file/files/target.org"));
    open(
        text("clock-switch-file/input.org"),
        "clock.when_another_runs = \"stop\"",
        TestWorkspace.PANES);
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitClock("Walk");
    hand.set(15, 12);
    select("Run");
    run(CommandId.CLOCK_IN);
    awaitFile(target, text("clock-switch-file/expected/target.org"));
    awaitFile(file, text("clock-switch-file/expected.org"));
    awaitClock("Run");
    awaitNoSheet();
  }

  @Test
  void thePreferencesDiscardTheOtherClock() {
    open(
        text("clock-in-dangling-cancelled/input.org"),
        "clock.when_another_runs = \"discard\"",
        TestWorkspace.PANES);
    awaitClock("B");
    select("Walk");
    run(CommandId.CLOCK_IN);
    awaitFile(file, text("clock-in-dangling-cancelled/expected.org"));
    awaitNoSheet();
  }

  /** What is written says so whoever asks: here the preferences, and not the file. */
  @Test
  void aNoteIsAskedForIfThePreferencesWantOne() {
    open(RUNNING_B, "log.clock_out_note = true", TestWorkspace.PANES);
    awaitClock("B");
    select("B");
    run(CommandId.CLOCK_OUT);
    awaitSheet(NoteSheet.class);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    assertEquals(RUNNING_B, files.read(file));
  }

  private static final String STATES =
      """
      [clock]
      in_state = "DOING"
      out_state = "WAIT"
      when_another_runs = "stop"
      [[todo.sequence]]
      active = ["TODO", "DOING", "WAIT"]
      done = ["DONE"]
      """;

  /** The state goes with the clock, in one change that is undone as one. */
  @Test
  void aClockGivesTheStatesOfThePreferences() {
    open("* TODO A\n", STATES, TestWorkspace.PANES);
    select("A");
    run(CommandId.CLOCK_IN);
    awaitFile(file, "* DOING A\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]\n:END:\n");
    awaitClock("A");
    hand.set(15, 12);
    select("A");
    run(CommandId.CLOCK_OUT);
    awaitFile(
        file,
        "* WAIT A\n:LOGBOOK:\n"
            + "CLOCK: [2024-02-29 Thu 14:05]--[2024-02-29 Thu 15:12] =>  1:07\n:END:\n");
    awaitState(ClockState.None.class);
    run(CommandId.UNDO);
    awaitFile(file, "* DOING A\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]\n:END:\n");
  }

  /** Each state may want its note, whether one file is written or two. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theStatesOfASwitchAskForTheirNotes(boolean oneFile) {
    String second = "* TODO B\n";
    Path other = files.write("b.org", oneFile ? "" : second);
    open(
        "* DOING A\nCLOCK: [2024-02-29 Thu 13:00]\n" + (oneFile ? second : ""),
        STATES
            + "[todo.keyword.DOING]\nlog_enter = \"note\"\n"
            + "[todo.keyword.WAIT]\nlog_enter = \"note\"\n",
        TestWorkspace.PANES);
    awaitClock("A");
    String before = files.read(file);
    select("B");
    run(CommandId.CLOCK_IN);
    NoteSheet stopping = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> stopping.text().setText("Why it stops."));
    HeadlessFx.run(button(messages.text("note.save"))::fire);
    NoteSheet starting = awaitNoteAfter(stopping);
    assertEquals(before, files.read(file));
    HeadlessFx.run(() -> starting.text().setText("Why it starts."));
    HeadlessFx.run(button(messages.text("note.save"))::fire);
    awaitClock("B");
    awaitNoSheet();
    String first = files.read(file);
    String started = oneFile ? first.substring(first.indexOf("* DOING B")) : files.read(other);
    assertTrue(first.startsWith("* WAIT A\n") && first.contains("Why it stops."), first);
    assertTrue(started.startsWith("* DOING B\n") && started.contains("Why it starts."), started);
    assertEquals(1, running());
  }

  // --- The end of the application --------------------------------------------

  private AtomicInteger quit() {
    AtomicInteger ended = new AtomicInteger();
    HeadlessFx.run(() -> workbench.quit(ended::incrementAndGet));
    return ended;
  }

  private void openAsking(String text) {
    open(text, "clock.at_quit = \"ask\"", TestWorkspace.PANES);
  }

  @Test
  void quittingLeavesTheClockAloneUnlessThePreferencesAsk() {
    open(RUNNING_B);
    awaitClock("B");
    assertEquals(1, quit().get());
    awaitNoSheet();
    assertEquals(RUNNING_B, files.read(file));
  }

  @Test
  void quittingWithAClockAsksAndMayStopIt() {
    openAsking(RUNNING_B);
    awaitClock("B");
    AtomicInteger ended = quit();
    awaitSheet(ConfirmSheet.class);
    assertTrue(
        texts()
            .contains(
                "Started: Yesterday 10:00, 28:05 so far. A clock that is kept goes on while orgami is closed."),
        () -> "" + texts());
    // A second wish to quit changes nothing.
    AtomicInteger second = quit();
    assertEquals(0, ended.get() + second.get());
    HeadlessFx.run(button("Clock Out and Quit")::fire);
    HeadlessFx.waitUntil("end", () -> ended.get() == 1);
    assertEquals(
        "* A\n* B\n:LOGBOOK:\n"
            + "CLOCK: [2024-02-28 Wed 10:00]--[2024-02-29 Thu 14:05] => 28:05\n:END:\n",
        files.read(file));
    assertEquals(0, second.get());
  }

  @Test
  void quittingWithAClockMayKeepItOrStay() {
    openAsking(RUNNING_B);
    awaitClock("B");
    AtomicInteger stays = quit();
    awaitSheet(ConfirmSheet.class);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    AtomicInteger ended = quit();
    awaitSheet(ConfirmSheet.class);
    HeadlessFx.run(button("Keep It Running")::fire);
    HeadlessFx.waitUntil("end", () -> ended.get() == 1);
    awaitNoSheet();
    assertEquals(0, stays.get());
    assertEquals(RUNNING_B, files.read(file));
  }

  /** Each clock has its question, one after the other; one that starts later has none. */
  @Test
  void quittingAsksAboutEachClock() {
    openAsking(
        "* A\nCLOCK: [2024-02-29 Thu 13:00]\n* B\nCLOCK: [2024-02-29 Thu 12:00]\n"
            + "* C\nCLOCK: [2024-03-29 Fri 12:00]\n");
    awaitState(ClockState.Several.class);
    AtomicInteger ended = quit();
    ConfirmSheet first = awaitSheet(ConfirmSheet.class);
    HeadlessFx.run(button("Keep It Running")::fire);
    HeadlessFx.waitUntil(
        "second", () -> node(ConfirmSheet.class).filter(sheet -> sheet != first).isPresent());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("Clock Out and Quit")::fire);
    HeadlessFx.waitUntil("end", () -> ended.get() == 1);
    assertEquals(
        "* A\nCLOCK: [2024-02-29 Thu 13:00]\n* B\n"
            + "CLOCK: [2024-02-29 Thu 12:00]--[2024-02-29 Thu 14:05] =>  2:05\n"
            + "* C\nCLOCK: [2024-03-29 Fri 12:00]\n",
        files.read(file));
  }

  @Test
  void quittingWithoutAClockEndsWithoutAQuestion() {
    openAsking("* A\n");
    awaitState(ClockState.None.class);
    AtomicInteger ended = quit();
    HeadlessFx.waitUntil("end", () -> ended.get() == 1);
    awaitNoSheet();
  }

  /** The user is told why, and the window stays. */
  @Test
  void aClockThatCannotStopKeepsTheWindow() {
    files.policy =
        _ ->
            (path, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    openAsking(RUNNING_B);
    awaitClock("B");
    AtomicInteger ended = quit();
    awaitSheet(ConfirmSheet.class);
    HeadlessFx.run(button("Clock Out and Quit")::fire);
    HeadlessFx.waitUntil("banner", () -> !window.banners().banners().isEmpty());
    assertEquals(0, ended.get());
    assertEquals(RUNNING_B, files.read(file));
    quit();
    awaitSheet(ConfirmSheet.class);
  }

  /** The application ends with its window (DEC-033). */
  @Test
  void closingTheWindowAsksToo() {
    openAsking(RUNNING_B);
    awaitClock("B");
    Runnable close =
        () ->
            HeadlessFx.run(() ->
                Event.fireEvent(
                    window.stage(),
                    new WindowEvent(window.stage(), WindowEvent.WINDOW_CLOSE_REQUEST)));
    close.run();
    awaitSheet(ConfirmSheet.class);
    HeadlessFx.run(button("Do Not Quit")::fire);
    awaitNoSheet();
    assertTrue(fx(window.stage()::isShowing));
    run(CommandId.CLOSE_WINDOW);
    awaitSheet(ConfirmSheet.class);
    HeadlessFx.run(button("Keep It Running")::fire);
    HeadlessFx.waitUntil("closed", () -> !window.stage().isShowing());
  }

  @Test
  void escapeStartsNothing() {
    open(RUNNING_B);
    awaitClock("B");
    select("A");
    for (Runnable no :
        List.<Runnable>of(
            () -> HeadlessFx.type(KeyCode.ESCAPE),
            () -> HeadlessFx.run(button("Change Nothing")::fire))) {
      run(CommandId.CLOCK_IN);
      awaitSheet(RunningClockSheet.class);
      no.run();
      awaitNoSheet();
      assertEquals(RUNNING_B, files.read(file));
    }
    // And another change is possible.
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
  }

  /** Whatever the order, also when a command follows another at once. */
  @Test
  void neverTwoClocksRun() {
    Path other = files.write("b.org", "* C\n* D\n");
    open("* A\n* B\n");
    boolean first = true;
    for (String title : List.of("A", "C", "B", "D", "C", "A", "B")) {
      select(title);
      run(CommandId.CLOCK_IN);
      if (!first) {
        awaitSheet(RunningClockSheet.class);
        // It would bring another clock back.
        assertTrue(fx(() -> command(CommandId.UNDO).disabled().get()));
        HeadlessFx.run(button("Stop It Now")::fire);
      }
      first = false;
      awaitClock(title);
      assertEquals(1, running());
    }
    for (int i = 0; i < 6; i++) {
      String before = files.read(file) + files.read(other);
      run(CommandId.UNDO);
      HeadlessFx.waitUntil(
          "undone", () -> !(files.read(file) + files.read(other)).equals(before) && running() == 1);
    }
    awaitClock("A");
  }

  /** A clock that another program starts while the question is there is asked about in turn. */
  @Test
  void theQuestionIsAskedAgainIfAnotherClockRunsByThen() {
    Path other = files.write("b.org", "* C\n");
    open(RUNNING_B);
    awaitClock("B");
    select("A");
    run(CommandId.CLOCK_IN);
    RunningClockSheet first = awaitSheet(RunningClockSheet.class);
    files.edit(file, "10:00]", "10:00]--[2024-02-28 Wed 11:00] =>  1:00");
    files.write("b.org", "* C\nCLOCK: [2024-02-29 Thu 09:00]\n");
    files.refresh(session, file, other);
    awaitClock("C");
    HeadlessFx.run(button("Stop It Now")::fire);
    HeadlessFx.waitUntil(
        "another question",
        () -> node(RunningClockSheet.class).filter(sheet -> sheet != first).isPresent());
    HeadlessFx.run(button("Stop It Now")::fire);
    awaitFile(other, "* C\nCLOCK: [2024-02-29 Thu 09:00]--[2024-02-29 Thu 14:05] =>  5:05\n");
    awaitClock("A");
    assertEquals(1, running());
  }

  // --- What goes wrong -------------------------------------------------------

  /** The policy lets the first file be written, then has a reason for the second. */
  private void refuseSecond(String second) {
    files.policy =
        _ ->
            (path, _) -> {
              boolean stopped = files.read(files.root().resolve("a.org")).contains("=>");
              if (stopped && path.endsWith(second)) {
                return new WritePolicy.Answer.Refuse(
                    new WritePolicy.Reason("emacs.locked", "/x/.#b.org"));
              }
              return new WritePolicy.Answer.Allow();
            };
  }

  @Test
  void onlyTheFirstOfTwoFilesIsWritten() {
    refuseSecond("b.org");
    Path other = files.write("b.org", "* C\n");
    open("* A\nCLOCK: [2024-02-29 Thu 13:00]\n");
    awaitClock("A");
    String before = files.read(file);
    select("C");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("The new clock was not started", banner.title());
    assertEquals(
        "The clock of “A” was stopped, and no clock runs now. Undo starts it again. Why the other"
            + " one did not start: Emacs has unsaved changes to this file: /x/.#b.org",
        banner.text());
    assertEquals(
        "* A\nCLOCK: [2024-02-29 Thu 13:00]--[2024-02-29 Thu 14:05] =>  1:05\n", files.read(file));
    assertEquals("* C\n", files.read(other));
    awaitState(ClockState.None.class);
    // The page has it at once, and the banner leads there.
    List<SessionProblem> problems = fx(() -> session.stateProperty().get().problems());
    assertEquals(
        List.of(SessionProblem.Kind.HALF_CLOCKED),
        problems.stream().map(SessionProblem::kind).toList());
    assertEquals(
        List.of(messages.text("banner.problems.show")),
        banner.actions().stream().map(Banner.Action::name).toList());
    // Only what was written is the last change.
    assertEquals(List.of("a.org: stop of a clock"), lastChange());
    run(CommandId.UNDO);
    awaitFile(file, before);

    // Nothing is half done any more: neither the page nor the next start says anything of it.
    HeadlessFx.waitUntil(
        "ended", () -> fx(() -> session.stateProperty().get().problems()).isEmpty());
    Session next = files.open();
    session = next;
    // What the coordinator has found is known before it writes.
    EntryInfo entry =
        fx(() ->
            next.stateProperty().get().content().outline(file).orElseThrow().entries().getFirst());
    AtomicReference<Outcome> outcome = new AtomicReference<>();
    HeadlessFx.run(
        () -> next.writer().submit(Change.title(new SelectedEntry(entry), "Z"), outcome::set));
    HeadlessFx.waitUntil("outcome", () -> outcome.get() != null);
    assertEquals(List.of(), fx(() -> next.stateProperty().get().problems()));
  }

  /** The application ended between the two writes, before it could say so. */
  @Test
  void theNextStartTellsOfAClockThatWasNotStarted() throws Exception {
    refuseSecond("b.org");
    Path first = files.write("a.org", "* A\nCLOCK: [2024-02-29 Thu 13:00]\n");
    Path second = files.write("b.org", "* C\n");
    try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
      SettingsReader reader = new SettingsReader(Preferences.DEFAULTS);
      Workspace workspace =
          Workspace.open(
              new WorkspaceSettings(
                  List.of(files.root()), List.of("**/*.org"), List.of(), List.of(), 1 << 22),
              reader::syntax,
              thread);
      workspace.refresh().toCompletableFuture().join();
      WriteCoordinator coordinator =
          WriteCoordinator.open(
              workspace,
              files.data(),
              new Retention(30, 200),
              files.policy.apply(Preferences.DEFAULTS),
              thread);
      OperationRequests.Pair pair =
          new OperationRequests(Preferences.DEFAULTS, hand)
              .switchingClock(
                  new ClockIn.Answer.Close(),
                  first,
                  reference(workspace, first),
                  second,
                  reference(workspace, second));
      assertInstanceOf(
          PairResult.HalfDone.class, coordinator.submitPair(pair.first(), pair.second()).join());
      coordinator.shutDown().join();
    }
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]");
    session = files.open();
    TestWorkspace.await(session, state -> !state.problems().isEmpty());
    assertEquals(
        List.of(SessionProblem.Kind.HALF_CLOCKED),
        fx(() ->
            session.stateProperty().get().problems().stream().map(SessionProblem::kind).toList()));
    for (String part : List.of(".title", ".text")) {
      assertTrue(messages.find("session.problem.half-clocked" + part).isPresent());
    }
    SessionProblem problem = fx(() -> session.stateProperty().get().problems().getFirst());
    session.settle(problem, _ -> {});
    TestWorkspace.await(session, state -> state.problems().isEmpty());
    session.close();
    Session next = files.open();
    session = next;
    EntryInfo entry =
        fx(() ->
            next.stateProperty().get().content().outline(first).orElseThrow().entries().getFirst());
    AtomicReference<Outcome> outcome = new AtomicReference<>();
    HeadlessFx.run(
        () -> next.writer().submit(Change.title(new SelectedEntry(entry), "Z"), outcome::set));
    HeadlessFx.waitUntil("outcome", () -> outcome.get() != null);
    assertEquals(List.of(), fx(() -> next.stateProperty().get().problems()));
  }

  private static EntryRef reference(Workspace workspace, Path file) {
    return EntryRef.capture(
        ((OrgText) workspace.current().files().get(file).content()).document(), 0);
  }

  @Test
  void onlyHalfIsUndone() {
    AtomicReference<String> held = new AtomicReference<>("");
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith(held.get())
                        && !files.read(files.root().resolve("b.org")).contains("C")
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#a.org"))
                    : new WritePolicy.Answer.Allow();
    Path other = files.write("b.org", "* D\n");
    open("* A\nCLOCK: [2024-02-29 Thu 13:00]\n");
    awaitClock("A");
    String before = files.read(file);
    select("D");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    awaitClock("D");
    held.set("a.org");
    // While b.org has a clock line, the policy has nothing to say.
    run(CommandId.UNDO);
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("Only half of it was undone", banner.title());
    assertTrue(banner.text().contains("b.org"), banner.text());
    assertEquals("* D\n", files.read(other));
    assertEquals(0, running());
    assertEquals(List.of("b.org: undo"), lastChange());
    held.set("nothing");
    HeadlessFx.waitUntil(
        "the rest",
        () -> command(CommandId.UNDO).titleProperty().get().equals("Undo: stop of a clock"));
    run(CommandId.UNDO);
    awaitFile(file, before);
    assertEquals("* D\n", files.read(other));
  }

  @Test
  void aRefusalIsOverriddenForBothFiles() {
    AtomicReference<Boolean> locked = new AtomicReference<>(true);
    files.policy =
        _ ->
            (path, _) ->
                locked.get() && path.endsWith("b.org")
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#b.org"))
                    : new WritePolicy.Answer.Allow();
    Path other = files.write("b.org", "* C\n");
    open("* A\nCLOCK: [2024-02-29 Thu 13:00]\n");
    awaitClock("A");
    String before = files.read(file);
    select("C");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals(before, files.read(file));
    assertEquals("* C\n", files.read(other));
    HeadlessFx.run(banner.actions().getFirst().run());
    awaitClock("C");
    assertEquals(1, running());
  }

  /** The two files are written together, and the refusal is about the entry of the second. */
  @Test
  void theRefusalOfASwitchGoesOnceItIsMade() {
    AtomicReference<Boolean> locked = new AtomicReference<>(true);
    files.policy =
        _ ->
            (path, _) ->
                locked.get() && path.endsWith("b.org")
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#b.org"))
                    : new WritePolicy.Answer.Allow();
    files.write("b.org", "* C\n");
    open("* A\nCLOCK: [2024-02-29 Thu 13:00]\n");
    awaitClock("A");
    select("C");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    assertEquals("“C”: start of a clock", awaitBanner(Banner.Tone.REFUSAL).about());
    locked.set(false);
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    awaitClock("C");
    HeadlessFx.waitUntil("settled", () -> window.banners().banners().isEmpty());
  }

  /** What the banner of a refusal offers may come too late. */
  @Test
  void aRefusalIsNotOverriddenOnceAnotherClockRuns() {
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith("a.org")
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#a.org"))
                    : new WritePolicy.Answer.Allow();
    files.write("b.org", "* C\n");
    open("* A\n");
    select("A");
    run(CommandId.CLOCK_IN);
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    select("C");
    run(CommandId.CLOCK_IN);
    awaitClock("C");
    HeadlessFx.run(banner.actions().getFirst().run());
    HeadlessFx.waitUntil(
        "refused",
        () ->
            window.banners().banners().stream()
                .anyMatch(one -> one.text().equals(messages.text("clock.changed"))));
    assertEquals("* A\n", files.read(file));
    assertEquals(1, running());
  }

  @Test
  void aDryRunWritesNeitherFile() {
    Path other = files.write("b.org", "* C\n");
    String text = "* A\nCLOCK: [2024-02-29 Thu 13:00]\n";
    open(text, "[safety]\ndry_run = true\n", TestWorkspace.PANES);
    awaitClock("A");
    select("C");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    HeadlessFx.waitUntil("both", () -> sheet.pages().size() == 2);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("a.org: stop of a clock", "b.org: start of a clock"), abouts(sheet));
    assertTrue(texts().contains("Change 1 of 2"));
    assertEquals(text, files.read(file));
    assertEquals("* C\n", files.read(other));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    assertTrue(fx(() -> command(CommandId.SHOW_LAST_CHANGE).disabled().get()));
    HeadlessFx.waitUntil("over", () -> !command(CommandId.CLOCK_IN).disabled().get());
  }

  private static List<String> abouts(ChangeSheet sheet) {
    return fx(() -> sheet.pages().stream().map(ChangeSheet.Page::about).toList());
  }

  private List<String> lastChange() {
    run(CommandId.SHOW_LAST_CHANGE);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    List<String> pages = abouts(sheet);
    assertTrue(fx(() -> sheet.pages().stream().allMatch(page -> page.diff().isPresent())));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    return pages;
  }

  @Test
  void theLastChangeIsBothWritesOfASwitchAndOfItsUndo() {
    files.write("b.org", "* C\n");
    open("* A\nCLOCK: [2024-02-29 Thu 13:00]\n");
    awaitClock("A");
    select("C");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    awaitClock("C");
    List<String> switched = List.of("a.org: stop of a clock", "b.org: start of a clock");
    assertEquals(switched, lastChange());
    run(CommandId.UNDO);
    awaitClock("A");
    assertEquals(List.of("b.org: undo", "a.org: undo"), lastChange());
    run(CommandId.REDO);
    awaitClock("C");
    assertEquals(List.of("a.org: undo", "b.org: undo"), lastChange());
  }

  /** In one file it is one write, in two files two. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aNoteOfAClockOutlivesARefusal(boolean oneFile) {
    AtomicReference<Boolean> locked = new AtomicReference<>(true);
    files.policy =
        _ ->
            (path, _) ->
                locked.get()
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#a.org"))
                    : new WritePolicy.Answer.Allow();
    Path other = files.write("b.org", oneFile ? "" : "* C\nText\n");
    open(
        "#+STARTUP: lognoteclock-out\n* A\nCLOCK: [2024-02-29 Thu 13:00]\n"
            + (oneFile ? "* C\nText\n" : ""));
    awaitClock("A");
    String before = files.read(file);
    select("C");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(button("Stop It Now")::fire);
    NoteSheet first = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> first.text().setText("Rainy."));
    HeadlessFx.run(button(messages.text("note.save"))::fire);

    NoteSheet second = awaitNoteAfter(first);
    assertEquals("Rainy.", fx(() -> second.text().getText()));
    assertTrue(texts().stream().anyMatch(text -> text != null && text.contains("/x/.#a.org")));
    assertEquals(before, files.read(file));
    assertEquals(List.of(), fx(() -> window.banners().banners()));

    // Another reason: the entry to start has changed. The next attempt is for what it is now.
    locked.set(false);
    files.edit(oneFile ? file : other, "Text\n", "Other text\n");
    HeadlessFx.run(button(messages.text("note.save"))::fire);
    NoteSheet third = awaitNoteAfter(second);
    assertEquals("Rainy.", fx(() -> third.text().getText()));
    TestWorkspace.await(
        session,
        state ->
            state.content().outline(oneFile ? file : other).stream()
                .flatMap(outline -> outline.entries().stream())
                .anyMatch(entry -> entry.file().document().source().text().contains("Other text")));

    locked.set(true);
    HeadlessFx.run(button(messages.text("note.save"))::fire);
    awaitNoteAfter(third);
    HeadlessFx.run(button("Write Anyway")::fire);
    awaitClock("C");
    awaitNoSheet();
    assertTrue(files.read(file).contains("Rainy."));
    assertEquals(1, running());
  }

  private NoteSheet awaitNoteAfter(NoteSheet before) {
    HeadlessFx.waitUntil(
        "note again", () -> node(NoteSheet.class).filter(sheet -> sheet != before).isPresent());
    HeadlessFx.awaitLayout(scene);
    return node(NoteSheet.class).orElseThrow();
  }

  /** It could mark the entry done and leave its clock running. */
  @Test
  void anEntryWhoseClockRunsIsNotArchived() {
    String text = "* A\n** B\nCLOCK: [2024-02-29 Thu 13:00]\n* C\n";
    open(text);
    awaitClock("B");
    for (String title : List.of("A", "B", "C")) {
      EntryInfo entry =
          fx(() ->
              session.stateProperty().get().content().outline(file).orElseThrow().entries().stream()
                  .filter(one -> one.title().equals(title))
                  .findFirst()
                  .orElseThrow());
      AtomicReference<Outcome> outcome = new AtomicReference<>();
      HeadlessFx.run(() ->
          session
              .writer()
              .submit(Change.of(new SelectedEntry(entry), new ArchiveToSibling()), outcome::set));
      HeadlessFx.waitUntil("outcome", () -> outcome.get() != null);
      assertEquals(title.equals("C"), outcome.get().goesOn(), title);
      if (!title.equals("C")) {
        assertEquals(
            messages.text("operation.clock-runs"), awaitBanner(Banner.Tone.REFUSAL).text());
        assertEquals(text, files.read(file));
      }
    }
  }

  // --- The indicator ---------------------------------------------------------

  @Test
  void theIndicatorFollowsTheFilesAndTheTime() {
    open("* A\n* B\n");
    awaitState(ClockState.None.class);
    assertFalse(fx(indicator()::isVisible));
    assertFalse(fx(indicator()::isManaged));

    // Another program.
    files.write("a.org", "* A\nCLOCK: [2024-02-29 Thu 13:00]\n* B\n");
    files.refresh(session, file);
    awaitClock("A");
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(indicator()::isVisible));
    assertTrue(texts().containsAll(List.of("A", "1:05")), () -> "" + texts());
    Node title = fx(() -> indicator().lookup(".hyperlink"));
    assertEquals(
        "A: the clock has run for 1 hour 5 minutes. Go to the entry", title.getAccessibleText());
    assertEquals("Clock out of A", indicator().stop().getAccessibleText());
    assertTrue(fx(title::isFocusTraversable) && fx(indicator().stop()::isFocusTraversable));

    hand.set(14, 6);
    HeadlessFx.run(indicator()::refresh);
    assertTrue(texts().contains("1:06"));

    files.write("a.org", "* A\n* B\n");
    files.refresh(session, file);
    awaitState(ClockState.None.class);
    assertFalse(fx(indicator()::isVisible));
  }

  @Test
  void theTimeOfTheIndicatorHasTheFormOfThePreferences() {
    open(
        "* A\nCLOCK: [2024-02-28 Wed 12:00]\n",
        "[format]\nduration_display = \"d h:mm\"\n",
        TestWorkspace.PANES);
    awaitClock("A");
    HeadlessFx.awaitLayout(scene);
    assertTrue(texts().contains("1d 2:05"), () -> "" + texts());
  }

  /** The minute changes by itself. */
  @Test
  void theIndicatorChangesWithTheMinute() {
    hand.now = Instant.parse("2024-02-29T14:05:59.500Z");
    open("* A\nCLOCK: [2024-02-29 Thu 13:00]\n");
    awaitClock("A");
    hand.set(14, 6);
    HeadlessFx.waitUntil("minute", Duration.ofSeconds(20), () -> texts().contains("1:06"));
  }

  @Test
  void aClickGoesToTheEntryAndTheButtonStopsItsClock() {
    open("* Garden\n** Beds\n*** Water\nCLOCK: [2024-02-29 Thu 13:00]\n* Z\n");
    awaitClock("Water");
    select("Z");
    HeadlessFx.click(fx(() -> indicator().lookup(".hyperlink")));
    awaitInspector("Water");
    HeadlessFx.waitUntil(
        "selected",
        () ->
            workbench.outline().outline().selectedRows().stream()
                .anyMatch(row -> row.plainTitle().equals("Water")));
    // From there, the file is ready: also with the entry folded.
    HeadlessFx.run(workbench.outline().outline()::foldAll);
    HeadlessFx.run(() -> workbench.outline().outline().select(row -> row.plainTitle().equals("Z")));
    awaitInspector("Z");
    HeadlessFx.click(fx(() -> indicator().lookup(".hyperlink")));
    awaitInspector("Water");

    HeadlessFx.run(() -> workbench.outline().outline().select(row -> row.plainTitle().equals("Z")));
    awaitInspector("Z");
    HeadlessFx.click(indicator().stop());
    awaitFile(
        file,
        "* Garden\n** Beds\n*** Water\n"
            + "CLOCK: [2024-02-29 Thu 13:00]--[2024-02-29 Thu 14:05] =>  1:05\n* Z\n");
  }

  @Test
  void aClockInTheFutureIsAProblem() {
    open("* A\nCLOCK: [2024-03-01 Fri 09:00]\n* B\n");
    awaitState(ClockState.Future.class);
    String problem = "The clock of “A” starts later than now: Tomorrow 9:00";
    assertTrue(texts().contains(problem), () -> "" + texts());
    assertFalse(fx(indicator().stop()::isVisible));
    Snapshots.save("clock-indicator-future", scene);
    select("A");
    assertTrue(fx(() -> command(CommandId.CLOCK_OUT).disabled().get()));
    select("B");
    run(CommandId.CLOCK_IN);
    awaitSheet(RunningClockSheet.class);
    assertFalse(texts().contains("Stop It Now"));
    HeadlessFx.run(button("Cancel It")::fire);
    awaitFile(file, "* A\n* B\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]\n:END:\n");
  }

  @Test
  void severalClocksAreAProblem() {
    files.write("b.org", "* C\nCLOCK: [2024-02-29 Thu 09:00]\n");
    open("* A\nCLOCK: [2024-02-29 Thu 13:00]\n* B\n");
    awaitState(ClockState.Several.class);
    assertTrue(texts().contains("2 clocks run at the same time"));
    select("B");
    assertTrue(fx(() -> command(CommandId.CLOCK_IN).disabled().get()));
    assertTrue(fx(() -> command(CommandId.CLOCK_OUT).disabled().get()));
    select("A");
    run(CommandId.CLOCK_OUT);
    awaitClock("C");
  }

  // --- The inspector ---------------------------------------------------------

  private static final String GARDEN =
      """
      * TODO Water the plants before the holidays
      :LOGBOOK:
      CLOCK: [2024-02-29 Thu 13:20]
      CLOCK: [2024-02-28 Wed 23:30]--[2024-02-29 Thu 00:15] =>  0:45
      CLOCK: [2024-02-25 Sun 10:00]--[2024-02-25 Sun 11:30] =>  1:30
      :END:
      ** Those of the neighbours
      CLOCK: [2024-02-24 Sat 10:00]--[2024-02-24 Sat 12:00] =>  2:00
      * Walk
      """;

  @Test
  void theInspectorShowsTheTime() {
    open(GARDEN);
    select("Water the plants before the holidays");
    var clocks = fx(() -> workbench.inspector().model().orElseThrow().clocks());
    assertEquals(135, clocks.own());
    assertEquals(255, clocks.withChildren());
    assertEquals(
        List.of(true, false, false), clocks.lines().stream().map(line -> line.running()).toList());
    List<String> said = texts();
    assertTrue(
        said.containsAll(
            List.of(
                "Clocked time",
                "Today 13:20",
                "Running",
                "Yesterday 23:30–Today 0:15",
                "0:45",
                "4 days ago 10:00–11:30",
                "1:30",
                "This entry",
                "2:15",
                "With the entries under it",
                "4:15")),
        said::toString);
    assertTrue(
        fx(() ->
            all(scene.getRoot())
                .anyMatch(
                    node -> "This entry 2 hours 15 minutes".equals(node.getAccessibleText()))));
    select("Walk");
    assertFalse(texts().contains("Clocked time"));
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void snapshots(Language language) {
    messages = Messages.load(language);
    String suffix = language == Language.FRENCH ? "-french" : "";
    open(GARDEN);
    awaitClock("Water the plants before the holidays");
    select("Water the plants before the holidays");
    Snapshots.save("clock-indicator" + suffix, scene);
    select("Walk");
    run(CommandId.CLOCK_IN);
    RunningClockSheet sheet = awaitSheet(RunningClockSheet.class);
    HeadlessFx.run(() -> {
      TextField time = (TextField) sheet.lookup(".text-field");
      time.requestFocus();
      time.setText("13:50");
    });
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("clock-running-sheet" + suffix, scene);
    HeadlessFx.run(() -> ((TextField) sheet.lookup(".text-field")).setText("13:10"));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("clock-running-sheet-outside" + suffix, scene);
  }
}
