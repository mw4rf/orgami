package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.Against;
import orgami.app.history.ChangesPage;
import orgami.app.history.ChangesPeriod;
import orgami.app.history.PastView;
import orgami.app.history.Received;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.SidebarModel;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.history.VersionId;
import orgami.engine.history.VersionsStory;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

/** The page of the changes, the notice and the marks, on the two clones of a story. */
@ExtendWith(HeadlessFx.class)
class ChangesPageTest {
  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private VersionsStory story;
  private TestWorkspace files;

  /** The folder that the window has. */
  private Path folder;

  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() throws IOException {
    story = new VersionsStory(Files.createDirectory(directory.resolve("story")));
    folder = story.here;
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = VersionsStory.FIRST_DAY.plusDays(4);
    files.clock = new SettableClock("2026-03-06T10:00:00", ZoneOffset.UTC);
    files.history = where -> new GitProcess(story.starter(), where, GitEnvironment.inherited());
  }

  @AfterEach
  void close() {
    hide();
    files.close();
    story.close();
  }

  private void hide() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
      window = null;
    }
  }

  private void open(double width, WindowState state) {
    open(width, state, Layout.JOURNAL, true);
  }

  private void open(double width, WindowState state, Layout layout, boolean git) {
    hide();
    files.layout = Optional.of(layout);
    files.preferences(
        "[notes]\nfile_id = false\nroots = [\"notes\"]\n[workspace]\nroots = ["
            + TestWorkspace.quoted(folder)
            + "]\n[git]\nenabled = "
            + git
            + "\nrepository = "
            + TestWorkspace.quoted(folder)
            + "\n");
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS.with(layout),
              messages,
              new Commands(messages, Map.of()),
              state);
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
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    settle();
  }

  private static <T> T fx(Callable<T> question) {
    return NoteWindow.fx(question);
  }

  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
  }

  private ChangesPage page() {
    return workbench.changes().page();
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    settle();
  }

  private void awaitPage() {
    HeadlessFx.waitUntil("changes", () -> page().isReady());
    settle();
  }

  private void show(ChangesPeriod period) {
    run(CommandId.SHOW_CHANGES);
    HeadlessFx.run(() -> page().setPeriod(period));
    awaitPage();
  }

  private void received(int before, int after) {
    HeadlessFx.run(() -> workbench.changes().news().received(story.id(before), story.id(after)));
  }

  /** The clone goes back to where the story was, as if the rest was not told yet. */
  private void back(int commit, String now) throws IOException {
    story.git(story.here, "reset", "--quiet", "--hard", story.id(commit));
    files.clock = new SettableClock(now, ZoneOffset.UTC);
    files.today = LocalDate.parse(now.substring(0, 10));
  }

  private ListView<?> list() {
    return (ListView<?>) fx(() -> page().lookup(".changes-list"));
  }

  /** What a screen reader reads on each line, in order. */
  private List<String> lines() {
    settle();
    return fx(() ->
        page().lookupAll(".changes-row").stream()
            .map(node -> (ListCell<?>) node)
            .filter(cell -> !cell.isEmpty())
            .sorted(java.util.Comparator.comparingInt(ListCell::getIndex))
            .map(Node::getAccessibleText)
            .toList());
  }

  private String said() {
    return fx(() ->
        page().lookupAll(".changes-line").stream()
            .filter(Node::isVisible)
            .map(node -> ((Labeled) node).getText())
            .findFirst()
            .orElse(""));
  }

  private List<String> notices() {
    return fx(() ->
        window.banners().banners().stream()
            .filter(one -> one.subject().kind() == Banner.Subject.Kind.CHANGES)
            .map(Banner::title)
            .toList());
  }

  /** The marked lines of the notes. */
  private List<String> marked() {
    settle();
    return fx(() ->
        workbench.wikiView().lines().lookupAll(".sidebar-row").stream()
            .map(node -> (ListCell<?>) node)
            .filter(cell -> cell.getItem() instanceof SidebarModel.Row)
            .filter(cell -> {
              boolean shape =
                  NoteWindow.all(cell)
                      .anyMatch(
                          node -> node.getStyleClass().contains("news-mark") && node.isVisible());
              assertEquals(
                  shape,
                  cell.getAccessibleText().contains(messages.text("changes.mark")),
                  "the shape is said");
              return shape;
            })
            .map(cell -> ((SidebarModel.Row) cell.getItem()).label())
            .distinct()
            .sorted()
            .toList());
  }

  /**
   * @param count of the files with a mark, those that are no notes included
   * @param names of the notes with one
   */
  private void awaitMarked(int count, String... names) {
    HeadlessFx.waitUntil(
        "marks", () -> workbench.changes().news().unopenedProperty().get().size() == count);
    run(CommandId.SHOW_WIKI);
    assertEquals(List.of(names), marked());
  }

  private void choose(Path file) {
    HeadlessFx.run(() -> {
      list().requestFocus();
      list().getSelectionModel().select(page().files().indexOf(file));
    });
    HeadlessFx.type(KeyCode.ENTER);
    settle();
  }

  private PastView past() {
    return workbench.notes().past();
  }

  // --- The list ------------------------------------------------------------------

  @Test
  void thePageListsWhatTheOtherMachineBrought() throws IOException {
    back(10, "2026-03-05T11:30:00");
    open(1000, WindowState.DEFAULT);
    received(7, 10);
    show(new ChangesPeriod.SinceExchange());
    assertEquals(
        List.of(folder.resolve("notes/garden.org"), folder.resolve("notes/lost.org")),
        page().files());
    List<String> lines = lines();
    assertTrue(lines.getFirst().startsWith("Garden, "), lines.getFirst());
    assertTrue(fx(() -> list().isFocused()), "the list gets the keyboard once it is there");
    assertTrue(
        lines.getLast().startsWith("lost, " + messages.text("changes.kind.deleted")),
        lines.getLast());
  }

  @Test
  void eachPeriodHasItsNotesInWords() {
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    assertEquals(
        List.of(folder.resolve("agenda.org"), folder.resolve("old.org_archive")), page().files());
    String agenda = lines().getFirst();
    assertTrue(agenda.contains("1 task done, 1 entry added"), agenda);
    assertTrue(agenda.contains(messages.text("changes.done", "Call the plumber")), agenda);
    assertTrue(agenda.contains(messages.text("changes.added", "Buy seeds")), agenda);

    show(new ChangesPeriod.Yesterday());
    assertEquals(
        List.of(
            folder.resolve("notes/again.org"),
            folder.resolve("notes/garden.org"),
            folder.resolve("notes/lost.org")),
        page().files());
    assertTrue(lines().getFirst().contains(messages.text("changes.kind.made")));

    show(new ChangesPeriod.SevenDays());
    // All that is there was made in these days.
    assertEquals(5, page().files().size());

    show(new ChangesPeriod.Since(VersionsStory.FIRST_DAY.plusDays(1)));
    String project =
        lines().stream().filter(line -> line.contains("project.org")).findFirst().orElseThrow();
    assertTrue(project.contains(messages.text("changes.kind.renamed")), project);
    assertTrue(project.contains("plan.org"), project);
  }

  @Test
  void whatIsNotCommittedIsAChangeOfTodayToo() throws IOException {
    VersionsStory.write(folder, "notes/new.org", "* TODO Sow\n");
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    assertTrue(page().files().contains(folder.resolve("notes/new.org")));
    VersionsStory.write(folder, "notes/newer.org", "* TODO Mow\n");
    HeadlessFx.run(session::refresh);
    HeadlessFx.waitUntil(
        "followed", () -> page().files().contains(folder.resolve("notes/newer.org")));
  }

  @Test
  void aDateIsTyped() {
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    HeadlessFx.run(() -> {
      var choice = (javafx.scene.control.MenuButton) page().lookup(".choice-button");
      choice.getItems().getLast().fire();
    });
    settle();
    TextField date = (TextField) fx(() -> page().lookup(".changes-date"));
    assertTrue(fx(date::isFocused));
    HeadlessFx.run(() -> date.setText("nonsense"));
    HeadlessFx.type(KeyCode.ENTER);
    settle();
    assertTrue(fx(() -> page().lookup(".changes-problem").isVisible()));
    HeadlessFx.run(() -> date.setText("2026-03-05"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitPage();
    assertFalse(fx(date::isVisible));
    assertTrue(page().files().contains(folder.resolve("notes/again.org")));
    assertTrue(page().files().contains(folder.resolve("agenda.org")));
    assertFalse(page().files().contains(folder.resolve("notes/project.org")));
  }

  @Test
  void aPeriodWithNothingSaysSoInOneLine() throws IOException {
    files.today = VersionsStory.FIRST_DAY.plusDays(9);
    files.clock = new SettableClock("2026-03-11T10:00:00", ZoneOffset.UTC);
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    assertEquals(messages.text("changes.none.today"), said());
    show(new ChangesPeriod.SinceExchange());
    assertEquals(messages.text("changes.nothing.no-exchange"), said());

    files.history =
        where ->
            new GitProcess(
                _ -> {
                  throw new IOException("no git in this test");
                },
                where,
                GitEnvironment.inherited());
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    assertEquals(messages.text("changes.nothing.no-git"), said());

    files.history = where -> new GitProcess(story.starter(), where, GitEnvironment.inherited());
    folder = Files.createDirectory(directory.resolve("story/plain"));
    VersionsStory.write(folder, "a.org", "* One\n");
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    assertEquals(messages.text("changes.nothing.no-repository"), said());
  }

  @Test
  void withoutExchangesTheWindowHasNothingOfIt() {
    open(1000, WindowState.DEFAULT, Layout.JOURNAL, false);
    assertFalse(fx(() -> window.commands().get(CommandId.SHOW_CHANGES).present().get()));
    received(7, 10);
    settle();
    assertEquals(List.of(), notices());
    assertEquals(List.of(), marked());
  }

  // --- A note --------------------------------------------------------------------

  @Test
  void aNoteOpensAtTheEndOfThePeriodAgainstItsStart() {
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    choose(folder.resolve("agenda.org"));
    HeadlessFx.waitUntil("open", () -> past().isShowing());
    settle();
    assertTrue(fx(() -> past().shownProperty().get().isEmpty()), "as it is now");
    // Before today came the merge of the day before.
    assertEquals(
        new Against.Given(new VersionId.Commit(story.id(10), "agenda.org")),
        fx(() -> past().againstProperty().get()));
    HeadlessFx.run(window.commands().get(CommandId.SHOW_CHANGES)::run);
    assertEquals(
        List.of(0, 2),
        fx(() -> List.of(list().getSelectionModel().getSelectedIndex(), page().files().size())),
        "the list is as it was left, at once");

    show(new ChangesPeriod.Yesterday());
    choose(folder.resolve("notes/garden.org"));
    HeadlessFx.waitUntil("version", () -> past().shownProperty().get().isPresent());
    settle();
    assertEquals(
        new VersionId.Commit(story.id(9), "notes/garden.org"),
        fx(() -> past().shownProperty().get().orElseThrow().id()));
    assertEquals(
        new Against.Given(new VersionId.Commit(story.id(6), "notes/garden.org")),
        fx(() -> past().againstProperty().get()));
    assertEquals(VersionsStory.GARDEN, fx(() -> past().reader().text()));
  }

  @Test
  void aDeletedNoteHasItsLastTextWhichCannotBeChanged() {
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Yesterday());
    choose(folder.resolve("notes/lost.org"));
    HeadlessFx.waitUntil("text", () -> page().lookup(".changes-deleted").isVisible());
    settle();
    assertEquals(VersionsStory.LOST, fx(() -> page().reader().orElseThrow().text()));
    HeadlessFx.type(KeyCode.X);
    settle();
    assertEquals(VersionsStory.LOST, fx(() -> page().reader().orElseThrow().text()));
    assertFalse(Files.exists(folder.resolve("notes/lost.org")));
    HeadlessFx.type(KeyCode.ESCAPE);
    settle();
    assertFalse(fx(() -> page().lookup(".changes-deleted").isVisible()));
    assertTrue(fx(() -> list().isFocused()));
  }

  private Button toDeleted() {
    return (Button) fx(() -> page().lookup(".changes-to-deleted"));
  }

  /** The lost note is not the last one that was deleted: it is shown because it was asked for. */
  @Test
  void aDeletedNoteOpensAmongTheDeletedNotesWhereItIsMadeAgain() throws IOException {
    VersionsStory.write(folder, "notes/zz.org", "* Short\n");
    story.commit(folder, VersionsStory.at(4, 7), "made");
    Files.delete(folder.resolve("notes/zz.org"));
    story.commit(folder, VersionsStory.at(4, 8), "gone");
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Yesterday());
    choose(folder.resolve("notes/lost.org"));
    HeadlessFx.waitUntil("text", () -> page().lookup(".changes-deleted").isVisible());
    settle();
    assertTrue(fx(() -> toDeleted().isVisible()));
    HeadlessFx.run(toDeleted()::fire);
    HeadlessFx.waitUntil(
        "sheet",
        () -> {
          Node restore = scene.lookup(".deleted-notes .primary-button");
          return restore != null && !restore.isDisabled();
        });
    ListView<?> notes = (ListView<?>) fx(() -> scene.lookup(".deleted-notes .backup-list"));
    assertEquals(
        List.of(2, 1),
        fx(() -> List.of(notes.getItems().size(), notes.getSelectionModel().getSelectedIndex())));
    HeadlessFx.run(() -> ((Button) scene.lookup(".deleted-notes .primary-button")).fire());
    HeadlessFx.waitUntil("closed", () -> scene.lookup(".deleted-notes") == null);
    assertEquals(VersionsStory.LOST, Files.readString(folder.resolve("notes/lost.org")));

    // It is there again: nothing is offered for the day on which it was deleted.
    HeadlessFx.waitUntil(
        "read",
        () ->
            session
                .stateProperty()
                .get()
                .content()
                .files()
                .containsKey(folder.resolve("notes/lost.org")));
    show(new ChangesPeriod.Yesterday());
    choose(folder.resolve("notes/lost.org"));
    HeadlessFx.waitUntil("text", () -> page().lookup(".changes-deleted").isVisible());
    settle();
    assertFalse(fx(() -> toDeleted().isVisible()));
  }

  @Test
  void aDeletionThatIsInNoCommitIsNotAmongTheDeletedNotes() throws IOException {
    Files.delete(folder.resolve("notes/garden.org"));
    open(1000, WindowState.DEFAULT);
    show(new ChangesPeriod.Today());
    choose(folder.resolve("notes/garden.org"));
    HeadlessFx.waitUntil("text", () -> page().lookup(".changes-deleted").isVisible());
    settle();
    assertFalse(fx(() -> toDeleted().isVisible()));
  }

  // --- What another machine brought ----------------------------------------------

  @Test
  void theNoticeComesOnceAndOpensThePage() throws IOException {
    back(10, "2026-03-05T11:30:00");
    open(1000, WindowState.DEFAULT);
    List<String> all = new ArrayList<>();
    HeadlessFx.run(() ->
        workbench
            .changes()
            .news()
            .unopenedProperty()
            .addListener((_, _, files) -> all.add("marks " + files.size())));
    received(7, 10);
    HeadlessFx.waitUntil("notice", () -> !notices().isEmpty());
    assertEquals(List.of(messages.count("changes.received", 2)), notices());
    Banner.Action action =
        fx(() ->
            window.banners().banners().stream()
                .filter(one -> one.subject().kind() == Banner.Subject.Kind.CHANGES)
                .findFirst()
                .orElseThrow()
                .actions()
                .getFirst());
    HeadlessFx.run(() -> window.banners().clear(Banner.Subject.Kind.CHANGES));
    // The same exchange told again, and one that brought nothing.
    received(7, 10);
    received(10, 10);
    HeadlessFx.run(() -> workbench.changes().news().received("", story.id(10)));
    HeadlessFx.run(action.run());
    awaitPage();
    assertEquals(2, page().files().size());
    assertEquals(List.of(), notices());
    assertEquals(List.of("marks 1"), all);

    WindowState left = fx(window::state);
    open(1000, left);
    awaitMarked(1, "Garden");
    assertEquals(List.of(), notices(), "not told again after a restart");
  }

  @Test
  void theMarksStayOverARestartAndGoWhenTheNotesAreOpened() throws IOException {
    back(6, "2026-03-04T10:00:00");
    open(1000, WindowState.DEFAULT);
    // Of both machines, to have two notes that are still there.
    received(1, 6);
    awaitMarked(4, "Garden", "Lost", "Plan");
    WindowState left = fx(window::state);
    assertEquals(Received.Range.of(story.id(1), story.id(6)), left.received().last());
    try (StateFile state = new StateFile(files.data())) {
      state.save(left);
    }
    String kept = Files.readString(files.data().resolve("state.toml"));
    for (String secret : List.of("Garden", "garden", "lost", "agenda.org", "the shed", "There")) {
      assertFalse(kept.substring(kept.indexOf("[changes]")).contains(secret), "only identifiers");
    }
    try (StateFile state = new StateFile(files.data())) {
      left = state.read();
    }

    open(1000, left);
    awaitMarked(4, "Garden", "Lost", "Plan");
    HeadlessFx.run(() -> workbench.openFile(folder.resolve("notes/garden.org")));
    settle();
    awaitMarked(3, "Lost", "Plan");
    for (String file : List.of("notes/lost.org", "notes/project.org", "agenda.org")) {
      HeadlessFx.run(() -> workbench.openFile(folder.resolve(file)));
      settle();
    }
    awaitMarked(0);
    left = fx(window::state);
    assertEquals(List.of(), left.received().unopened());
    open(1000, left);
    settle();
    awaitMarked(0);
  }

  // --- Many notes ----------------------------------------------------------------

  @Test
  void fiftyOfTwoThousandNotesAreListedInTheBackground() throws IOException {
    for (int i = 0; i < 2_000; i++) {
      VersionsStory.write(folder, "many/n" + i + ".org", text(i, "TODO"));
    }
    story.commit(folder, VersionsStory.at(4, 9), "many");
    for (int i = 0; i < 2_000; i += 40) {
      VersionsStory.write(folder, "many/n" + i + ".org", text(i, "DONE") + "* TODO More\n");
    }
    story.commit(folder, VersionsStory.at(5, 9), "some");
    files.today = VersionsStory.FIRST_DAY.plusDays(5);
    files.clock = new SettableClock("2026-03-07T10:00:00", ZoneOffset.UTC);
    open(1000, WindowState.DEFAULT);
    HeadlessFx.run(() -> page().setPeriod(new ChangesPeriod.Today()));
    long start = System.nanoTime();
    run(CommandId.SHOW_CHANGES);
    PulseRecorder.Work filling =
        PulseRecorder.record(
            scene,
            0,
            120,
            i -> {
              if (list().isVisible()) {
                list().scrollTo(i % 50);
              }
            });
    HeadlessFx.waitUntil("changes", () -> page().isReady());
    long there = System.nanoTime();
    assertEquals(50, page().files().size());
    assertTrue(
        fx(() -> page().lookupAll(".changes-row").size()) < 40, "only the lines in sight are made");
    PulseRecorder.Work scrolling =
        PulseRecorder.record(scene, 20, 200, i -> list().scrollTo(i % 50));
    System.out.println(
        "changes of 50 among 2000 notes: there after "
            + (there - start) / 1_000_000
            + " ms at most; while it fills "
            + filling
            + "; scrolling "
            + scrolling);
  }

  private static String text(int number, String state) {
    return "#+title: Note " + number + "\n* " + state + " Look after " + number + "\nSome text.\n";
  }

  // --- Looks ---------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) throws IOException {
    messages = Messages.load(language);
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      open(width, WindowState.DEFAULT);
      received(4, 10);
      HeadlessFx.waitUntil("notice", () -> !notices().isEmpty());
      settle();
      Snapshots.save("changes-notice" + end, scene);
      show(new ChangesPeriod.SinceExchange());
      Snapshots.save("changes-page" + end, scene);
      show(new ChangesPeriod.Since(LocalDate.of(2026, 3, 9)));
      Snapshots.save("changes-empty" + end, scene);
      show(new ChangesPeriod.Yesterday());
      choose(folder.resolve("notes/lost.org"));
      HeadlessFx.waitUntil("text", () -> page().lookup(".changes-deleted").isVisible());
      settle();
      Snapshots.save("changes-deleted" + end, scene);
      run(CommandId.SHOW_WIKI);
      settle();
      Snapshots.save("changes-marks-wiki" + end, scene);

      open(width, WindowState.DEFAULT, Layout.PANES, true);
      received(4, 10);
      HeadlessFx.waitUntil("notice", () -> !notices().isEmpty());
      HeadlessFx.run(() -> window.banners().clear(Banner.Subject.Kind.CHANGES));
      settle();
      Snapshots.save("changes-marks-sidebar" + end, scene);
    }
  }

  @Test
  void thePageHasItsNamesItsKeysAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open(1000, WindowState.DEFAULT);
    received(4, 10);
    show(new ChangesPeriod.SinceExchange());
    HeadlessFx.run(() -> {
      audit.readNames("changes", page());
      audit.readSizes("changes", page());
    });
    audit.measure("changes", scene, scene::getRoot);
    audit.walk("changes", scene, scene::getRoot);
    AccessibilityBaseline.check("changes", audit);
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void aNarrowWindowHasTheWholePage(Language language) {
    messages = Messages.load(language);
    open(760, WindowState.DEFAULT);
    received(4, 10);
    show(new ChangesPeriod.SinceExchange());
    Predicate<Node> cut =
        node ->
            node instanceof Labeled label
                && label.isVisible()
                && NoteWindow.isInSight(label)
                && NoteWindow.all(label)
                    .anyMatch(part ->
                        part instanceof javafx.scene.text.Text text
                            && !text.getText().equals(label.getText())
                            && text.getText().endsWith("…"));
    assertEquals(List.of(), fx(() -> all(page()).filter(cut).toList()));
  }

  private static Stream<Node> all(Node node) {
    return NoteWindow.all(node);
  }
}
