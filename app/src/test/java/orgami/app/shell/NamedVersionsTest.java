package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.editor.EditorControl;
import orgami.app.history.MarkVersionSheet;
import orgami.app.history.PastView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.Commit;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.history.Version;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.sync.GitSync;

/** A version is marked in the window, seen in the bar of time, and gone to. */
@ExtendWith(HeadlessFx.class)
class NamedVersionsTest {
  /** Invented. */
  private static final String FIRST =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      The scaffold is up on the south side.
      """;

  private static final String SECOND = FIRST + "** TODO Choose the tiles\nGrey ones.\n";
  private static final String THIRD = SECOND.replace("TODO Choose", "DONE Choose");
  private static final String WORDS = "Before the works in the kitchen";

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private TestRepositories repositories;
  private Path house;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = LocalDate.of(2026, 12, 13);
    files.clock = new SettableClock("2026-12-13T09:40:00", ZoneOffset.UTC);
    repositories = new TestRepositories(directory, files.root(), "* Nothing\n");
    house = files.root().resolve("notes/house.org");
    commit(FIRST, "1 capture", "2026-12-02T18:05:00Z");
    commit(SECOND, "1 note edited", "2026-12-11T08:12:00Z");
    repositories.git(
        files.root(),
        "commit",
        "--quiet",
        "--allow-empty",
        "--date=2026-12-11T19:30:00Z",
        "-m",
        WORDS,
        "-m",
        Commit.MARK);
    commit(THIRD, "1 state", "2026-12-12T16:01:00Z");
    files.history =
        where -> new GitProcess(repositories.starter(), where, GitEnvironment.inherited());
    files.git =
        new GitSync(
            repositories.starter(),
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
  }

  private void commit(String text, String subject, String date) {
    files.write("notes/house.org", text);
    repositories.git(files.root(), "add", "notes/house.org");
    repositories.git(files.root(), "commit", "--quiet", "--date=" + date, "-m", subject);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  private void open(double width, String git) {
    files.preferences(
        "[notes]\nfile_id = false\nroots = [\"notes\"]\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + git);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              new FakeSystemCalendar(),
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, 700);
    scene = NoteWindow.fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> workbench.openFile(house));
    HeadlessFx.awaitLayout(scene);
  }

  private String manual() {
    return "[git]\nenabled = true\nrepository = "
        + TestWorkspace.quoted(files.root())
        + "\ncommit = \"manual\"\nsync = \"manual\"\n";
  }

  private PastView past() {
    return workbench.notes().past();
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
    settle();
  }

  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
  }

  private void showHistory(int count) {
    run(CommandId.SHOW_HISTORY);
    awaitVersions(count);
  }

  private void awaitVersions(int count) {
    HeadlessFx.waitUntil(
        "versions", () -> past().versions().size() == count && !past().loadingProperty().get());
    settle();
  }

  private MarkVersionSheet sheet() {
    HeadlessFx.waitUntil("sheet", () -> scene.getRoot().lookup(".mark-version") != null);
    settle();
    return HeadlessFx.call(() -> (MarkVersionSheet) scene.getRoot().lookup(".mark-version"));
  }

  private void mark(String words) {
    run(CommandId.MARK_VERSION);
    MarkVersionSheet sheet = sheet();
    HeadlessFx.run(() -> sheet.field().setText(words));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());
    settle();
  }

  private String text(String style) {
    return HeadlessFx.call(() -> textNow(style));
  }

  private String textNow(String style) {
    return ((Label) past().node().lookup(style)).getText();
  }

  private String subject() {
    return repositories.git(files.root(), "log", "-1", "--format=%s");
  }

  @Test
  void whatIsTypedIsInTheVersionThatIsMarkedAndTheBarHasIt() {
    open(1000, manual());
    showHistory(4);
    HeadlessFx.run(() -> {
      workbench.notes().editor().requestFocus();
      workbench.notes().editor().moveToEnd();
      ((EditorControl) workbench.notes().editor().node().lookup(".org-editor")).type("More.\n");
    });
    mark("Before the move");
    assertEquals("Before the move", subject());
    assertTrue(repositories.git(files.root(), "show", "HEAD:notes/house.org").endsWith("More."));
    HeadlessFx.waitUntil(
        "in the bar",
        () ->
            past().versions().getFirst().name().equals(Optional.of("Before the move"))
                && !past().loadingProperty().get());
    assertEquals(
        List.of(Optional.of("Before the move"), Optional.empty(), Optional.of(WORDS)),
        HeadlessFx.call(() ->
            past().versions().stream()
                .filter(version -> version.origin() instanceof Version.Origin.ThisMachine)
                .map(Version::name)
                .limit(3)
                .toList()));
    Banner banner =
        HeadlessFx.call(() ->
            window.banners().banners().stream()
                .filter(one -> one.title().equals("Version marked"))
                .findFirst()
                .orElseThrow());
    assertEquals(Banner.Tone.INFORMATION, banner.tone());
  }

  @Test
  void theNamedVersionIsGoneToFromItsList() {
    open(1000, manual());
    run(CommandId.GO_TO_NAMED_VERSION);
    HeadlessFx.waitUntil(
        "list",
        () ->
            scene.getRoot().lookup(".named-versions .backup-list") instanceof ListView<?> list
                && !list.getItems().isEmpty());
    settle();
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("shown", () -> past().shownProperty().get().isPresent());
    settle();
    assertFalse(window.sheets().openProperty().get());
    assertEquals(SECOND, HeadlessFx.call(() -> past().reader().text()));
    assertEquals("“" + WORDS + "”", text(".time-name"));
    assertFalse(text(".time-when").contains(WORDS));
    assertTrue(
        command(CommandId.MARK_VERSION).disabled().get(), "the folder of now is not what is shown");
    assertFalse(command(CommandId.GO_TO_NAMED_VERSION).disabled().get());
    HeadlessFx.run(past()::backToNow);
    assertEquals("", text(".time-name"));
  }

  @Test
  void aCommitMadeByHandForAnotherNoteIsInTheListAndNotInTheBar() {
    files.write("notes/garden.org", "* Garden\n");
    repositories.git(files.root(), "add", "notes/garden.org");
    repositories.git(
        files.root(), "commit", "--quiet", "--date=2026-12-12T18:00:00Z", "-m", "The garden");
    open(1000, manual());
    showHistory(4);
    assertFalse(
        HeadlessFx.call(() ->
            past().versions().stream()
                .anyMatch(version -> version.name().equals(Optional.of("The garden")))));
    run(CommandId.GO_TO_NAMED_VERSION);
    HeadlessFx.waitUntil(
        "list",
        () ->
            scene.getRoot().lookup(".named-versions .backup-list") instanceof ListView<?> list
                && list.getItems().size() == 2);
    settle();
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("shown", () -> past().shownProperty().get().isPresent());
    HeadlessFx.waitUntil("changes", () -> !textNow(".time-changes").isEmpty());
    settle();
    assertEquals(THIRD, HeadlessFx.call(() -> past().reader().text()));
    assertEquals("“The garden”", text(".time-name"));
    assertEquals(messages.text("history.changes.none"), text(".time-changes"));
    awaitVersions(4);
  }

  @Test
  void whyNoVersionCanBeMarkedIsSaid() {
    open(1000, manual() + "[safety]\ndry_run = true\n");
    HeadlessFx.run(() -> {
      assertTrue(command(CommandId.MARK_VERSION).disabled().get());
      assertEquals(
          Optional.of(messages.text("mark.reason.dry-run")),
          command(CommandId.MARK_VERSION).disabledReason());
    });
  }

  @Test
  void withoutGitThereIsNothingToMarkButThereMayBeNames() {
    open(1000, "");
    showHistory(4);
    assertFalse(command(CommandId.MARK_VERSION).present().get());
    HeadlessFx.run(() -> {
      List<String> actions =
          past().node().lookupAll(".time-actions .button").stream()
              .filter(Node::isVisible)
              .map(node -> ((Button) node).getText())
              .toList();
      assertTrue(actions.contains(messages.text("command.go-to-named-version")));
      assertFalse(actions.contains(messages.text("command.mark-version")));
    });
  }

  // --- Looks ---------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    messages = Messages.load(language);
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      open(width, manual());
      showHistory(4);
      Snapshots.save("named-now" + end, scene);
      run(CommandId.GO_TO_NAMED_VERSION);
      HeadlessFx.waitUntil(
          "list",
          () ->
              scene.getRoot().lookup(".named-versions .backup-list") instanceof ListView<?> list
                  && !list.getItems().isEmpty());
      settle();
      Snapshots.save("named-list" + end, scene);
      HeadlessFx.type(KeyCode.ENTER);
      HeadlessFx.waitUntil("shown", () -> past().shownProperty().get().isPresent());
      HeadlessFx.waitUntil("changes", () -> !textNow(".time-changes").isEmpty());
      settle();
      Snapshots.save("named-past" + end, scene);
      HeadlessFx.run(past()::backToNow);
      run(CommandId.MARK_VERSION);
      MarkVersionSheet sheet = sheet();
      Snapshots.save("mark-sheet" + end, scene);
      HeadlessFx.type(KeyCode.ENTER);
      settle();
      assertTrue(HeadlessFx.call(() -> sheet.lookup(".refusal-text").isVisible()));
      Snapshots.save("mark-refused" + end, scene);
      HeadlessFx.type(KeyCode.ESCAPE);
      HeadlessFx.run(window.stage()::hide);
    }
  }

  @Test
  void theSheetsAndTheBarHaveTheirNamesTheirKeysAndTheirContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open(1000, manual());
    run(CommandId.MARK_VERSION);
    MarkVersionSheet sheet = sheet();
    HeadlessFx.type(KeyCode.ENTER);
    settle();
    audit(audit, "mark a version", sheet);
    HeadlessFx.type(KeyCode.ESCAPE);
    settle();
    run(CommandId.GO_TO_NAMED_VERSION);
    HeadlessFx.waitUntil(
        "list",
        () ->
            scene.getRoot().lookup(".named-versions .backup-list") instanceof ListView<?> list
                && !list.getItems().isEmpty());
    settle();
    audit(audit, "named versions", scene.getRoot().lookup(".named-versions"));
    HeadlessFx.run(() -> scene.getRoot().lookup(".named-versions .backup-list").requestFocus());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("shown", () -> past().shownProperty().get().isPresent());
    HeadlessFx.waitUntil("changes", () -> !textNow(".time-changes").isEmpty());
    settle();
    audit(audit, "a named version", past().node());
    AccessibilityBaseline.check("named-versions", audit);
  }

  private void audit(AccessibilityAudit audit, String page, Node part) {
    HeadlessFx.run(() -> {
      audit.readNames(page, part);
      audit.readSizes(page, part);
    });
    audit.measure(page, scene, () -> part);
    audit.walk(page, scene, () -> part);
  }
}
