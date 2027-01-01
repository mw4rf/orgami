package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.editor.EditorControl;
import orgami.app.editor.LineMarks;
import orgami.app.history.Against;
import orgami.app.history.ChangeMarks;
import orgami.app.history.PastView;
import orgami.app.history.Sight;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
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
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.preferences.InterfacePreferences;

/** What changed, marked in the text of a version and beside the text of now, in the window. */
@ExtendWith(HeadlessFx.class)
class PageChangesTest {
  private static final String LONG =
      IntStream.rangeClosed(1, 14)
          .mapToObj(i -> "- Item " + i + " of the list of the site\n")
          .collect(Collectors.joining());

  /** Invented. */
  private static final String FIRST =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      DEADLINE: <2026-12-12 Sat>
      The scaffold is up on the south side.
      The ladder is still at the back of the yard.
      ** Old plan of the garden
      A pond and three trees.
      Not decided yet.
      ** Material
      """
          + LONG
          + """
          ** TODO Choose the tiles :shop:
          Grey ones for the floor of the kitchen.
          """;

  private static final String SECOND =
      FIRST
              .replace("DEADLINE: <2026-12-12 Sat>", "DEADLINE: <2026-12-15 Tue>")
              .replace("TODO Visit", "DONE Visit")
              .replace("The ladder is still at the back of the yard.\n", "")
              .replace("** Old plan of the garden\nA pond and three trees.\nNot decided yet.\n", "")
              .replace("Grey ones", "Blue ones")
              .replace(":shop:", ":kitchen:")
          + "** Call the roofer\nBefore the end of the week.\n";
  private static final String THIRD = SECOND.replace("south side", "south side and the west side");
  private static final String NOW = THIRD.replace("TODO Choose", "DONE Choose") + "He is away.\n";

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
    commit(FIRST, "2026-12-02T18:05:00Z");
    commit(SECOND, "2026-12-11T08:12:00Z");
    commit(THIRD, "2026-12-12T14:32:00Z");
    repositories.git(files.root(), "push", "--quiet");
    commit(NOW, "2026-12-12T16:01:00Z");
    files.write("notes/other.org", "* Another\n");
    files.history =
        where -> new GitProcess(repositories.starter(), where, GitEnvironment.inherited());
  }

  private void commit(String text, String date) {
    files.write("notes/house.org", text);
    repositories.git(files.root(), "add", "notes/house.org");
    repositories.git(files.root(), "commit", "--quiet", "--date=" + date, "-m", "change");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  private void open(double width) {
    open(width, 1);
  }

  private void open(double width, double scale) {
    files.preferences(
        "[ui]\nfont_scale = "
            + scale
            + "\n[notes]\nfile_id = false\nroots = [\"notes\"]\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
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
    HeadlessFx.show(window.stage(), width, 760);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    settle();
    HeadlessFx.run(() -> workbench.openFile(house));
    settle();
  }

  private static <T> T fx(Callable<T> question) {
    return NoteWindow.fx(question);
  }

  private PastView past() {
    return workbench.notes().past();
  }

  private ChangeMarks marks() {
    return workbench.notes().marks();
  }

  private EditorControl reader() {
    return past().reader().control();
  }

  private EditorControl today() {
    return workbench.notes().editor().control();
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    settle();
  }

  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
  }

  /** Shows a version, 0 for the last one, and waits for its marks. */
  private void go(int index, Against against) {
    if (!fx(() -> past().isShowing())) {
      run(CommandId.SHOW_HISTORY);
      HeadlessFx.waitUntil(
          "versions", () -> past().versions().size() == 4 && !past().loadingProperty().get());
    }
    HeadlessFx.run(
        () -> past().open(house, past().versions().get(index).id(), new Sight.Nothing(), against));
    HeadlessFx.waitUntil(
        "version",
        () ->
            past().shownProperty().get().filter(past().versions().get(index)::equals).isPresent());
    HeadlessFx.waitUntil("changes", () -> marks().changes().isPresent());
    settle();
  }

  private static List<String> labels(LineMarks marks, int line) {
    return marks.at(line).labels().stream().map(LineMarks.Label::text).toList();
  }

  private static int line(EditorControl control, String text) {
    return fx(
        () -> control.text().substring(0, control.text().indexOf(text)).split("\n", -1).length - 1);
  }

  /** The texts of the labels in sight that have a style. */
  private List<String> shown(String style) {
    return fx(() ->
        scene.getRoot().lookupAll(style).stream()
            .filter(NoteWindow::isInSight)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private void typeInTheBar(KeyCode key) {
    HeadlessFx.run(() -> past().node().lookup(".version-strip").requestFocus());
    HeadlessFx.type(key);
    settle();
  }

  private String place() {
    return String.join("", shown(".time-place"));
  }

  // --- The past --------------------------------------------------------------------

  @Test
  void theChangesOfAVersionAreMarkedInItsText() {
    open(1000);
    go(2, new Against.Before());
    assertEquals(SECOND, fx(() -> reader().text()));
    LineMarks all = fx(() -> reader().marks());
    assertEquals(
        List.of("TODO → DONE", "Deadline 12 → 15 Dec"),
        labels(all, line(reader(), "** DONE Visit")));
    assertEquals(List.of("+kitchen", "−shop"), labels(all, line(reader(), "** TODO Choose")));
    assertEquals(List.of("New"), labels(all, line(reader(), "** Call")));
    assertTrue(
        fx(() ->
                reader().lookupAll(".change-removed").stream()
                    .map(node -> ((javafx.scene.text.Text) node).getText())
                    .toList())
            .contains("The ladder is still at the back of the yard."));
    assertEquals(4, fx(() -> reader().marks().changes().size()));
    // Off, by a key, and on again; it stays off from one version to another.
    typeInTheBar(KeyCode.C);
    assertTrue(fx(() -> reader().marks().isEmpty()));
    go(1, new Against.Before());
    assertTrue(fx(() -> reader().marks().isEmpty()));
    typeInTheBar(KeyCode.C);
    assertEquals(1, fx(() -> reader().marks().changes().size()));
    assertEquals(THIRD, fx(() -> reader().text()));
  }

  @Test
  void aVersionIsComparedWithNowOrWithAnother() {
    open(1000);
    go(2, new Against.Now());
    // From the note of now to that version.
    LineMarks all = fx(() -> reader().marks());
    assertEquals(List.of("DONE → TODO"), labels(all, line(reader(), "** TODO Choose")));
    assertTrue(fx(() -> texts(scene.getRoot().lookup(".choice-button")).contains("Now")));
    HeadlessFx.run(() -> past().setAgainst(new Against.Before()));
    HeadlessFx.waitUntil("compared again", () -> reader().marks().changes().size() == 4);
    var first = fx(() -> past().versions().get(3).id());
    go(1, new Against.Given(first));
    assertEquals(
        List.of("+kitchen", "−shop"),
        labels(fx(() -> reader().marks()), line(reader(), "** TODO Choose")));
    // The first version has nothing before it.
    HeadlessFx.run(() -> past().open(house, first, new Sight.Nothing(), new Against.Before()));
    HeadlessFx.waitUntil("first", () -> FIRST.equals(reader().text()));
    settle();
    assertTrue(fx(() -> reader().marks().isEmpty() && !marks().stepsProperty().get()));
  }

  private String text(String style) {
    return texts(scene.getRoot().lookup(style));
  }

  private static String texts(Node node) {
    StringBuilder all = new StringBuilder();
    if (node instanceof javafx.scene.control.Labeled labeled) {
      all.append(labeled.getText()).append('\n');
    }
    if (node instanceof javafx.scene.Parent parent) {
      parent.getChildrenUnmodifiable().forEach(child -> all.append(texts(child)));
    }
    return all.toString();
  }

  @Test
  void theKeysGoFromAChangeToAnotherAndAround() {
    open(1000);
    go(2, new Against.Before());
    HeadlessFx.run(() -> reader().moveTo(new orgami.app.editor.text.TextPoint(0, 0)));
    int count = fx(() -> reader().marks().changes().size());
    for (int i = 1; i <= count; i++) {
      typeInTheBar(KeyCode.N);
      assertEquals(i + " of " + count, place());
      int at = i - 1;
      assertEquals(
          fx(() -> reader().marks().changes().get(at)),
          fx(() -> reader().selection().caret().line()));
    }
    typeInTheBar(KeyCode.N);
    assertEquals("First again: 1 of " + count, place());
    typeInTheBar(KeyCode.P);
    assertEquals("Last again: " + count + " of " + count, place());
    run(CommandId.PREVIOUS_CHANGE);
    assertEquals(count - 1 + " of " + count, place());
    run(CommandId.NEXT_CHANGE);
    assertEquals(count + " of " + count, place());
  }

  @Test
  void longStretchesWithoutChangeAreHidden() {
    open(1000);
    go(2, new Against.Before());
    int before = fx(() -> reader().lookupAll(".change-gap").size());
    assertEquals(0, before);
    typeInTheBar(KeyCode.F);
    // Of the heading and the fourteen lines, three are left at each end.
    assertEquals(List.of("… 8 lines without change"), gaps());
    go(1, new Against.Before());
    assertFalse(gaps().isEmpty(), "it stays from one version to another");
    typeInTheBar(KeyCode.F);
    assertEquals(List.of(), gaps());
  }

  private List<String> gaps() {
    return fx(() ->
        reader().lookupAll(".change-gap").stream()
            .filter(Label.class::isInstance)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  @Test
  void whatIsRemovedOpensAndIsFoundForWhoTakesItBackAndNothingIsWritten() {
    open(1000);
    go(2, new Against.Before());
    HeadlessFx.run(
        () -> reader().moveTo(new orgami.app.editor.text.TextPoint(lineNow("** Material"), 0)));
    var removed = fx(() -> marks().removedAt(Optional.empty()));
    // The line of the entry above, and the entry.
    assertEquals(2, removed.size());
    assertEquals(
        "** Old plan of the garden\nA pond and three trees.\nNot decided yet.\n",
        fx(() -> marks().changes().orElseThrow().text(removed.getLast())));
    typeInTheBar(KeyCode.O);
    List<Node> struck = fx(() -> List.copyOf(reader().lookupAll(".change-removed")));
    Node opened =
        struck.stream()
            .filter(node -> ((javafx.scene.text.Text) node).getText().startsWith("A pond"))
            .findFirst()
            .orElseThrow();
    assertEquals(
        List.of(removed.getLast()),
        fx(() -> {
          var bounds = opened.localToScene(opened.getLayoutBounds());
          return marks()
              .removedAt(
                  Optional.of(
                      new javafx.geometry.Point2D(bounds.getCenterX(), bounds.getCenterY())));
        }));
    HeadlessFx.run(() -> reader().requestFocus());
    HeadlessFx.type(KeyCode.X, KeyCode.ENTER, KeyCode.BACK_SPACE);
    settle();
    assertEquals(SECOND, fx(() -> reader().text()));
    HeadlessFx.run(past()::backToNow);
    settle();
    assertEquals(List.of(), fx(() -> marks().removedAt(Optional.empty())));
    assertEquals(NOW, files.read(house));
    assertFalse(workbench.notes().isBusy());
  }

  private int lineNow(String text) {
    return reader().text().substring(0, reader().text().indexOf(text)).split("\n", -1).length - 1;
  }

  // --- The present -------------------------------------------------------------------

  private String said() {
    return fx(() -> text(".since-bar"));
  }

  private void since(int choice, String expected) {
    HeadlessFx.run(() ->
        ((ToggleButton)
                scene.getRoot().lookup(".since-bar").lookupAll(".toggle-button").toArray()[choice])
            .fire());
    HeadlessFx.waitUntil(expected, () -> text(".since-bar").contains(expected));
    settle();
  }

  @Test
  void theChangesSinceATimeAreMarkedBesideTheTextOfNow() {
    open(1000);
    run(CommandId.SHOW_CHANGES_SINCE);
    since(1, "version of ");
    LineMarks all = fx(() -> today().marks());
    assertEquals(List.of("TODO → DONE"), labels(all, line(today(), "** DONE Choose")));
    assertTrue(said().contains("3 changes"), said());
    assertEquals(0, fx(() -> today().lookupAll(".change-removed").size()), "no line is added");
    since(0, "what both machines had");
    assertTrue(said().contains("2 changes"), said());
    run(CommandId.NEXT_CHANGE);
    assertTrue(said().contains(" of 2"), said());
    HeadlessFx.click(
        scene, () -> (Node) scene.lookup(".since-bar").lookupAll(".toggle-button").toArray()[2]);
    HeadlessFx.waitUntil("month", () -> scene.lookup(".month-popover .text-field") != null);
    HeadlessFx.run(() -> {
      TextField day = (TextField) scene.lookup(".month-popover .text-field");
      day.requestFocus();
      day.setText("2026-12-03");
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("2 Dec", () -> text(".since-bar").contains("version of"));
    assertEquals(
        List.of("TODO → DONE", "Deadline 12 → 15 Dec"),
        labels(fx(() -> today().marks()), line(today(), "** DONE Visit")));
    HeadlessFx.run(() -> marks().since(new ChangeMarks.Since.Day(LocalDate.of(2026, 1, 1))));
    HeadlessFx.waitUntil("oldest", () -> text(".since-bar").contains("oldest version"));
    // Another note has none of it.
    HeadlessFx.run(() -> workbench.openFile(files.root().resolve("notes/other.org")));
    HeadlessFx.waitUntil("closed", () -> !marks().isSinceShown());
    assertTrue(fx(() -> today().marks().isEmpty()));
  }

  @Test
  void whatIsTypedIsMarkedAWhileLaterAndTheMarksGoWithTheirLines() {
    open(1000);
    run(CommandId.SHOW_CHANGES_SINCE);
    since(1, "3 changes");
    int heading = line(today(), "** DONE Choose");
    HeadlessFx.run(() -> {
      today().moveTo(new orgami.app.editor.text.TextPoint(1, 0));
      LineMarks before = today().marks();
      today().type("* New one\n");
      // Within the key nothing is found again: the marks have only moved.
      assertEquals(before.at(heading), today().marks().at(heading + 1));
      assertFalse(today().marks().at(1).isChange());
    });
    HeadlessFx.waitUntil("marked", () -> today().marks().at(1).isChange());
    assertEquals(List.of("New"), labels(fx(() -> today().marks()), 1));
    assertEquals(List.of("TODO → DONE"), labels(fx(() -> today().marks()), heading + 1));
    HeadlessFx.run(
        () -> scene.getRoot().lookup(".since-bar").lookup(".toggle-button").requestFocus());
    HeadlessFx.type(KeyCode.ESCAPE);
    settle();
    assertFalse(fx(() -> marks().isSinceShown()));
    assertTrue(fx(() -> today().marks().isEmpty()));
  }

  /** The last exchange is that of the page of the changes, whatever was sent since. */
  @Test
  void theLastExchangeIsTheOneThatWasReceivedLast() {
    open(1000);
    String second = repositories.git(files.root(), "rev-parse", "HEAD~2");
    String third = repositories.git(files.root(), "rev-parse", "HEAD~1");
    run(CommandId.SHOW_CHANGES_SINCE);
    since(0, "what both machines had");
    assertTrue(said().contains("2 changes"), said());
    assertEquals(
        List.of(), labels(fx(() -> today().marks()), line(today(), "The scaffold")), "sent");

    HeadlessFx.run(() -> workbench.changes().news().received(second, third));
    since(0, "what this computer had before it");
    assertTrue(said().contains("3 changes"), said());

    // That of another folder is of no use here.
    HeadlessFx.run(() -> workbench.changes().news().received("a".repeat(40), "b".repeat(40)));
    since(0, "what both machines had");
    assertTrue(said().contains("2 changes"), said());
  }

  @Test
  void aNoteThatWasNeverExchangedSaysIt() {
    repositories.git(files.root(), "branch", "--unset-upstream");
    open(1000);
    run(CommandId.SHOW_CHANGES_SINCE);
    since(0, "never exchanged");
    assertTrue(fx(() -> today().marks().isEmpty()));
  }

  @Test
  void theBarOfTheChangesGivesItsPlaceToAVersion() {
    open(1000);
    run(CommandId.SHOW_CHANGES_SINCE);
    since(1, "3 changes");
    go(2, new Against.Before());
    assertFalse(fx(() -> scene.getRoot().lookup(".since-bar").isVisible()));
    assertEquals(4, fx(() -> reader().marks().changes().size()));
    run(CommandId.SHOW_CHANGES_SINCE);
    assertTrue(fx(() -> scene.getRoot().lookup(".since-bar").isVisible()));
    assertFalse(fx(() -> past().pastProperty().get()));
    assertEquals(3, fx(() -> today().marks().changes().size()));
  }

  // --- Looks ------------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    messages = Messages.load(language);
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      open(width);
      go(2, new Against.Before());
      Snapshots.save("changes-past" + end, scene);
      HeadlessFx.run(() -> marks().foldedProperty().set(true));
      HeadlessFx.run(
          () -> reader().moveTo(new orgami.app.editor.text.TextPoint(lineNow("** Material"), 0)));
      HeadlessFx.run(() -> reader().openRemovedAtCaret());
      HeadlessFx.run(() -> reader().goToChange(lineNow("** TODO Choose")));
      settle();
      Snapshots.save("changes-folded" + end, scene);
      run(CommandId.SHOW_CHANGES_SINCE);
      HeadlessFx.run(() -> marks().since(new ChangeMarks.Since.Yesterday()));
      HeadlessFx.waitUntil("marks", () -> marks().stepsProperty().get());
      settle();
      Snapshots.save("changes-since" + end, scene);
      HeadlessFx.run(window.stage()::hide);
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {1000, 760})
  void theAgesAreBesideTheMarksOnThePage(int width) {
    open(width);
    HeadlessFx.run(() -> workbench.editWhole(house, () -> {}));
    settle();
    run(CommandId.TOGGLE_TEXT_AGE);
    HeadlessFx.waitUntil("ages", () -> today().ageOf(0).isPresent());
    settle();
    Snapshots.save("page-text-age-" + width, scene);
    run(CommandId.SHOW_CHANGES_SINCE);
    HeadlessFx.run(() -> marks().since(new ChangeMarks.Since.Yesterday()));
    HeadlessFx.waitUntil("marks", () -> marks().stepsProperty().get());
    settle();
    Snapshots.save("page-text-age-changes-" + width, scene);

    List<Bounds> ages = placesOf(".line-age");
    List<Bounds> bars = placesOf(".change-mark");
    assertFalse(ages.isEmpty() || bars.isEmpty());
    Bounds text = fx(() -> today().localToScene(today().getBoundsInLocal()));
    for (Bounds age : ages) {
      assertTrue(age.getMinX() >= text.getMinX(), age + " in " + text);
      assertTrue(bars.stream().noneMatch(age::intersects), "a mark over an age: " + age);
    }
  }

  private List<Bounds> placesOf(String style) {
    return fx(() ->
        today().lookupAll(style).stream()
            .filter(NoteWindow::isInSight)
            .map(node -> node.localToScene(node.getBoundsInLocal()))
            .toList());
  }

  @Test
  void theMarksHaveTheirWordsTheirFormsAndTheirContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open(1000);
    go(2, new Against.Before());
    HeadlessFx.run(() -> marks().foldedProperty().set(true));
    settle();
    audit(audit, "changes of a version");
    // Where lines that are new and lines that changed are in sight together.
    HeadlessFx.run(() -> reader().goToChange(lineNow("** TODO Choose")));
    settle();
    audit(audit, "changes of a version");
    run(CommandId.SHOW_CHANGES_SINCE);
    since(1, "3 changes");
    audit(audit, "changes since");
    AccessibilityBaseline.check("changes", audit);
  }

  private void audit(AccessibilityAudit audit, String page) {
    HeadlessFx.run(() -> {
      audit.readNames(page, past().node());
      audit.readMarks(page, past().node());
      audit.readSizes(page, past().node());
    });
    audit.measure(page, scene, scene::getRoot);
    audit.walk(page, scene, scene::getRoot);
  }

  @Test
  void aNarrowWindowHasAllOfBothBars() {
    messages = Messages.load(Language.FRENCH);
    open(760);
    go(2, new Against.Before());
    assertWithin(".time-bar");
    run(CommandId.SHOW_CHANGES_SINCE);
    HeadlessFx.run(() -> marks().since(new ChangeMarks.Since.Yesterday()));
    HeadlessFx.waitUntil("marks", () -> marks().stepsProperty().get());
    run(CommandId.NEXT_CHANGE);
    assertWithin(".since-bar");
  }

  /** Nothing that the bar says of a version is cut, whatever the room: it takes another row. */
  @ParameterizedTest
  @CsvSource({
    "640, ENGLISH, 1.0",
    "640, FRENCH, 1.0",
    "760, ENGLISH, 1.0",
    "760, FRENCH, 1.0",
    "640, ENGLISH, 1.3",
    "640, FRENCH, 1.3",
    "760, ENGLISH, 1.3",
    "760, FRENCH, 1.3"
  })
  void nothingThatTheBarSaysIsCut(double width, Language language, double scale) {
    messages = Messages.load(language);
    open(width, scale);
    go(2, new Against.Before());
    assertWithin(".time-bar");
    assertWhole(messages.text("history.origin.this-machine"));
    Snapshots.save(
        "changes-fit-"
            + (int) width
            + "-"
            + language.name().toLowerCase(Locale.ROOT)
            + "-"
            + (int) (scale * 100),
        scene);
    HeadlessFx.run(past()::backToNow);
    settle();
    assertWithin(".time-bar");
    assertWhole(messages.text("history.now.shown"));
  }

  /** In the row or in the menu at its end, whatever the room. */
  @ParameterizedTest
  @CsvSource({
    "640, ENGLISH",
    "640, FRENCH",
    "760, ENGLISH",
    "760, FRENCH",
    "1000, ENGLISH",
    "1000, FRENCH"
  })
  void theBarTurnsTheAgeOfTheTextOnAndOff(double width, Language language) {
    messages = Messages.load(language);
    open(width);
    run(CommandId.SHOW_HISTORY);
    HeadlessFx.waitUntil("versions", () -> past().versions().size() == 4);
    settle();
    HeadlessFx.waitUntil(
        "enabled", () -> !window.commands().get(CommandId.TOGGLE_TEXT_AGE).disabled().get());
    assertFalse(fx(() -> ageInMenuOrRow().on()));
    HeadlessFx.run(() -> ageInMenuOrRow().fire());
    HeadlessFx.waitUntil("ages", () -> today().ageOf(0).isPresent());
    settle();
    assertTrue(fx(() -> ageInMenuOrRow().on()));
    assertTrue(fx(() -> window.textAgeProperty().get()));
    assertWithin(".time-bar");
    assertWhole(messages.text("history.now.shown"));
    Snapshots.save(
        "bar-age-" + (int) width + "-" + language.name().toLowerCase(Locale.ROOT), scene);

    // The past has no ages, and the command says why.
    go(2, new Against.Before());
    assertTrue(fx(() -> ageInMenuOrRow().disabled()));
    assertEquals(
        messages.text("palette.reason.age-past"), fx(() -> ageButton().getAccessibleHelp()));
    assertWithin(".time-bar");
    HeadlessFx.run(past()::backToNow);
    settle();
    assertFalse(fx(() -> ageInMenuOrRow().disabled()));
    // From elsewhere: the bar follows. From the bar again: off.
    run(CommandId.TOGGLE_TEXT_AGE);
    assertFalse(fx(() -> ageInMenuOrRow().on()));
    HeadlessFx.run(() -> ageInMenuOrRow().fire());
    assertTrue(fx(() -> ageInMenuOrRow().on()));
    HeadlessFx.run(() -> ageInMenuOrRow().fire());
    assertFalse(fx(() -> ageInMenuOrRow().on()));
    assertFalse(fx(() -> window.textAgeProperty().get()));
  }

  /** The age of the text as the bar offers it now. */
  private record Offered(boolean on, boolean disabled, Runnable action) {
    void fire() {
      action.run();
    }
  }

  private ToggleButton ageButton() {
    return NoteWindow.all(scene.getRoot().lookup(".time-bar"))
        .filter(ToggleButton.class::isInstance)
        .map(ToggleButton.class::cast)
        .filter(one -> one.getText().equals(messages.text("command.toggle-text-age")))
        .findFirst()
        .orElseThrow();
  }

  private Offered ageInMenuOrRow() {
    ToggleButton button = ageButton();
    if (button.isVisible()) {
      return new Offered(button.isSelected(), button.isDisabled(), button::fire);
    }
    MenuButton more = (MenuButton) scene.getRoot().lookup(".time-more");
    assertTrue(more.isVisible());
    CheckMenuItem item =
        more.getItems().stream()
            .filter(one -> button.getText().equals(one.getText()))
            .map(CheckMenuItem.class::cast)
            .findFirst()
            .orElseThrow();
    return new Offered(
        item.isSelected(),
        item.isDisable(),
        () -> {
          // As the menu does for a click.
          item.setSelected(!item.isSelected());
          item.fire();
        });
  }

  /** Where there is no room for it beside the line of time, it is under it. */
  @ParameterizedTest
  @EnumSource(Language.class)
  void aLongNameOfAnotherAuthorIsUnderTheLine(Language language) {
    String author = "Marguerite Beauregard of the workshop by the lake";
    files.write("notes/house.org", NOW + "Tomorrow.\n");
    repositories.git(files.root(), "add", "notes/house.org");
    repositories.git(
        files.root(),
        "commit",
        "--quiet",
        "--author=" + author + " <other@example.invalid>",
        "--date=2026-12-12T18:01:00Z",
        "-m",
        "update");
    messages = Messages.load(language);
    open(640, 1.3);
    run(CommandId.SHOW_HISTORY);
    HeadlessFx.waitUntil("versions", () -> past().versions().size() == 5);
    HeadlessFx.run(() ->
        past()
            .open(
                house,
                past().versions().getFirst().id(),
                new Sight.Nothing(),
                new Against.Before()));
    HeadlessFx.waitUntil("changes", () -> marks().changes().isPresent());
    settle();
    assertWithin(".time-bar");
    assertWhole(author);
    Bounds line = boundsIn(fx(() -> scene.getRoot().lookup(".version-strip")));
    Node where =
        fx(() ->
            scene.getRoot().lookup(".time-bar").lookupAll(".time-when").stream()
                .filter(NoteWindow::isInSight)
                .findFirst()
                .orElseThrow());
    assertTrue(boundsIn(where).getMinY() >= line.getMaxY() - 0.5, "under the line");
    HeadlessFx.run(() -> window.stage().setWidth(1400));
    settle();
    assertWhole(author);
    assertFalse(fx(() -> NoteWindow.isInSight(where)), "beside it, once there is room");
  }

  /** Says what the bar has to say of where the version comes from, and all of each part. */
  private void assertWhole(String origin) {
    List<Label> said =
        fx(() ->
            Stream.of(".time-when", ".time-name", ".time-read-only", ".time-changes")
                .flatMap(kind -> scene.getRoot().lookup(".time-bar").lookupAll(kind).stream())
                .filter(NoteWindow::isInSight)
                .map(Label.class::cast)
                .toList());
    assertEquals(1, said.stream().filter(label -> label.getText().contains(origin)).count());
    for (Label label : said) {
      String drawn =
          fx(() -> ((javafx.scene.text.Text) label.lookup(".text")).getText()).replace("\n", "");
      assertEquals(label.getText(), drawn, "it is cut");
      assertTrue(
          fx(() -> label.getHeight() >= label.prefHeight(label.getWidth()) - 0.5),
          label.getText() + " has lost a line");
      Bounds bar = boundsIn(label.getParent());
      Bounds own = boundsIn(label);
      assertTrue(own.getMaxY() <= bar.getMaxY() + 0.5, label.getText() + " is over what follows");
    }
    for (int i = 1; i < said.size(); i++) {
      assertFalse(
          boundsIn(said.get(i - 1)).intersects(inner(boundsIn(said.get(i)))),
          said.get(i).getText() + " is over another");
    }
  }

  private static Bounds inner(Bounds of) {
    return new javafx.geometry.BoundingBox(
        of.getMinX() + 1, of.getMinY() + 1, of.getWidth() - 2, of.getHeight() - 2);
  }

  private static Bounds boundsIn(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  private void assertWithin(String style) {
    Node bar = fx(() -> scene.getRoot().lookup(style));
    fx(() -> {
      double end = scene.getWidth();
      int seen = 0;
      // One class at a time: a lookup takes no list of selectors, and finds nothing with one.
      for (String kind : List.of(".button", ".toggle-button", ".label", ".choice-button")) {
        for (Node node : bar.lookupAll(kind)) {
          if (NoteWindow.isInSight(node)) {
            seen++;
            double right = node.localToScene(node.getLayoutBounds()).getMaxX();
            assertTrue(right <= end + 0.5, node + " ends at " + right + " of " + end);
          }
        }
      }
      assertTrue(seen > 2, style + " has " + seen + " parts in sight");
      return null;
    });
  }
}
