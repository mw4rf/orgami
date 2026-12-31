package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Function;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DateMark;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.PreferencesReader;

/** What the table {@code [lists]} of the preferences changes in the window, while it is open. */
@ExtendWith(HeadlessFx.class)
class ListPreferencesTest {
  /** Invented. */
  private static final String CLUB =
      """
      #+CATEGORY: Club
      #+FILETAGS: :all:
      * TODO [#A] Send the plan :garden:
      SCHEDULED: <2026-12-02 Wed> DEADLINE: <2026-12-05 Sat>
      ** DONE Draw it :paper:
      CLOSED: [2026-11-30 Mon 10:00]
      """;

  private static final String HABIT =
      """
      * TODO Run :health:
      SCHEDULED: <2026-12-01 Tue .+2d/4d>
      :PROPERTIES:
      :STYLE: habit
      :END:
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  /** Writes other preferences while the window is open. */
  private void change(String settings) {
    String text =
        settings
            + "\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL;
    files.preferences(text);
    at.session.refresh();
    var wanted = new PreferencesReader().read(text);
    assertEquals(List.of(), wanted.problems());
    TestWorkspace.await(
        at.session,
        state ->
            state.preferences().lists().equals(wanted.preferences().lists())
                && state.preferences().agenda().equals(wanted.preferences().agenda()));
    HeadlessFx.awaitLayout(at.scene);
  }

  private EntryRow row(String title) {
    return at.rows().stream()
        .filter(row -> row.plainTitle().equals(title))
        .findFirst()
        .orElseThrow();
  }

  private <T> void awaitRow(String title, T wanted, Function<EntryRow, T> of) {
    HeadlessFx.waitUntil(title + ": " + wanted, () -> of.apply(row(title)).equals(wanted));
  }

  private static List<String> tags(EntryRow row) {
    return row.tags().stream().map(tag -> tag.name()).sorted().toList();
  }

  private static List<DateMark.Kind> dates(EntryRow row) {
    return row.dates().stream().map(DateMark::kind).toList();
  }

  private static DateMark.Tone deadline(EntryRow row) {
    return row.dates().stream()
        .filter(date -> date.kind() == DateMark.Kind.DEADLINE)
        .findFirst()
        .orElseThrow()
        .tone();
  }

  private Label title(String text) {
    return EntryWindow.fx(() ->
        at.list().lookupAll(".inline-title > .label").stream()
            .map(Label.class::cast)
            .filter(label -> label.getText().equals(text))
            .findFirst()
            .orElseThrow());
  }

  private boolean isStruck(String text) {
    return EntryWindow.fx(() -> ((Text) title(text).lookup(".text")).isStrikethrough());
  }

  private void click(String title, int times) {
    HeadlessFx.awaitLayout(at.scene);
    Label label = title(title);
    HeadlessFx.run(() -> {
      var middle = label.getLayoutBounds();
      Robot robot = new Robot();
      robot.mouseMove(label.localToScreen(middle.getCenterX(), middle.getCenterY()));
      for (int i = 0; i < times; i++) {
        robot.mouseClick(MouseButton.PRIMARY);
      }
    });
    HeadlessFx.awaitLayout(at.scene);
  }

  private void clickState(String title) {
    HeadlessFx.awaitLayout(at.scene);
    HeadlessFx.click(
        EntryWindow.fx(() -> {
          Node node = title(title);
          while (!node.getStyleClass().contains("entry-row")) {
            node = node.getParent();
          }
          return node.lookup(".keyword-badge");
        }));
  }

  private boolean isEditing() {
    return EntryWindow.fx(() -> at.workbench.notes().node().getScene() != null);
  }

  private boolean isInspecting() {
    return EntryWindow.fx(() -> {
      var pane = at.scene.lookup(".inspector-pane");
      return pane != null && EntryWindow.isInSight(pane);
    });
  }

  // --- What a row shows --------------------------------------------------------

  @Test
  void theTagsOfARowAreItsOwnAllOrNone() {
    at = EntryWindow.of(files, messages, CLUB, "");
    assertEquals(List.of("paper"), tags(row("Draw it")));
    change("lists.tags = \"all\"");
    awaitRow("Draw it", List.of("all", "garden", "paper"), ListPreferencesTest::tags);
    change("lists.tags = \"none\"");
    awaitRow("Draw it", List.of(), ListPreferencesTest::tags);
    change("lists.tags = \"own\"");
    awaitRow("Draw it", List.of("paper"), ListPreferencesTest::tags);
  }

  @Test
  void theCategoryAndThePriorityCanBeLeftOut() {
    at = EntryWindow.of(files, messages, CLUB, "");
    assertEquals("Club", row("Send the plan").category().orElseThrow());
    assertTrue(row("Send the plan").priority().isPresent());
    change("lists.show_category = false");
    awaitRow("Send the plan", false, row -> row.category().isPresent());
    assertTrue(row("Send the plan").priority().isPresent());
    change("lists.show_priority = false");
    awaitRow("Send the plan", false, row -> row.priority().isPresent());
    assertTrue(row("Send the plan").category().isPresent());
    Snapshots.save("lists-without-priority", at.scene);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "\"scheduled\"            | SCHEDULED |",
        "\"deadline\"             | DEADLINE  |",
        "\"closed\"               |           | CLOSED",
        "\"closed\", \"scheduled\"| SCHEDULED | CLOSED"
      })
  void theDatesOfARowAreThoseChosen(String chosen, DateMark.Kind first, DateMark.Kind second) {
    at = EntryWindow.of(files, messages, CLUB, "");
    assertEquals(
        List.of(DateMark.Kind.SCHEDULED, DateMark.Kind.DEADLINE),
        dates(row("Send the plan")).stream().sorted().toList());
    assertEquals(List.of(DateMark.Kind.CLOSED), dates(row("Draw it")));
    change("lists.dates = [" + chosen + "]");
    awaitRow("Send the plan", list(first), ListPreferencesTest::dates);
    awaitRow("Draw it", list(second), ListPreferencesTest::dates);
  }

  private static List<DateMark.Kind> list(DateMark.Kind kind) {
    return kind == null ? List.of() : List.of(kind);
  }

  /** The deadline is three days ahead; without the key, the days of the agenda count. */
  @Test
  void aDeadlineIsNearFromTheDaysChosen() {
    at = EntryWindow.of(files, messages, CLUB, "");
    assertEquals(DateMark.Tone.SOON, deadline(row("Send the plan")));
    change("lists.soon_days = 2");
    awaitRow("Send the plan", DateMark.Tone.NORMAL, ListPreferencesTest::deadline);
    change("lists.soon_days = 3");
    awaitRow("Send the plan", DateMark.Tone.SOON, ListPreferencesTest::deadline);
    change("agenda.deadline_warning_days = 2");
    awaitRow("Send the plan", DateMark.Tone.NORMAL, ListPreferencesTest::deadline);
    change("agenda.deadline_warning_days = 2\nlists.soon_days = 3");
    awaitRow("Send the plan", DateMark.Tone.SOON, ListPreferencesTest::deadline);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theGraphOfAHabitCanBeLeftOut(boolean shown) {
    files.write("a.org", HABIT);
    String day = "\n[[view]]\nname = \"Day\"\n[[view.block]]\nagenda = \"day\"\n";
    at =
        EntryWindow.of(
            files, messages, HABIT, (shown ? "" : "lists.habit_graph = false\n") + day, "Day");
    assertEquals(shown, row("Run").habit().isPresent());
    assertEquals(shown, EntryWindow.fx(() -> !at.list().lookupAll(".habit-graph").isEmpty()));
  }

  // --- How it looks --------------------------------------------------------------

  @Test
  void aFinishedTaskIsPaleStruckOrLikeTheOthers() {
    at = EntryWindow.of(files, messages, CLUB, "");
    var open = EntryWindow.fx(() -> title("Send the plan").getTextFill());
    var pale = EntryWindow.fx(() -> title("Draw it").getTextFill());
    assertNotEquals(open, pale);
    assertFalse(isStruck("Draw it"));
    Snapshots.save("lists-done-dim", at.scene);

    change("lists.done_style = \"strike\"");
    HeadlessFx.waitUntil("struck", () -> isStruck("Draw it"));
    assertFalse(isStruck("Send the plan"));
    assertEquals(pale, EntryWindow.fx(() -> title("Draw it").getTextFill()));
    Snapshots.save("lists-done-strike", at.scene);

    change("lists.done_style = \"plain\"");
    HeadlessFx.waitUntil("plain", () -> !isStruck("Draw it"));
    assertEquals(open, EntryWindow.fx(() -> title("Draw it").getTextFill()));
    Snapshots.save("lists-done-plain", at.scene);

    // The outline of a file has the same look.
    change("lists.done_style = \"strike\"");
    HeadlessFx.run(() -> at.workbench.openFile(at.file));
    HeadlessFx.waitUntil(
        "outline",
        () ->
            at.workbench.outline().outline().list().lookupAll(".done-strike").stream()
                .anyMatch(EntryWindow::isInSight));
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("lists-done-outline", at.scene);
  }

  // --- Clicks ----------------------------------------------------------------------

  /** The bytes are those that Emacs writes for {@code org-todo}. */
  @ParameterizedTest
  @ValueSource(strings = {"edit-structure-todo-next", "edit-structure-todo-first-sequence-end"})
  void aClickOnAStateGivesTheNextOne(String name) throws Exception {
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    String before = EntryWindow.oracle(name, "input.org").replace("<!>", "");
    at = EntryWindow.of(files, messages, before, "lists.keyword_click = \"next\"");
    clickState(at.rows().getFirst().plainTitle());
    at.awaitFile(EntryWindow.oracle(name, "expected.org").replace("<!>", ""));
    at.run(CommandId.UNDO);
    at.awaitFile(before);
  }

  @Test
  void aClickOnAStateShowsTheStatesUnlessThePreferencesSayOtherwise() {
    at = EntryWindow.of(files, messages, CLUB, "");
    clickState("Send the plan");
    HeadlessFx.waitUntil(
        "states", () -> Window.getWindows().stream().anyMatch(ContextMenu.class::isInstance));
    assertEquals(CLUB, files.read(at.file));
    HeadlessFx.type(KeyCode.ESCAPE);
    change("lists.keyword_click = \"next\"");
    clickState("Send the plan");
    HeadlessFx.waitUntil("next", () -> files.read(at.file).contains("* DONE [#A] Send the plan"));
  }

  @Test
  void anEntryOpensWithOneClickOrTwo() {
    at = EntryWindow.of(files, messages, CLUB, "");
    click("Send the plan", 1);
    assertFalse(isEditing());
    change("lists.open_with = \"click\"");
    click("Draw it", 1);
    HeadlessFx.waitUntil("editor", this::isEditing);
  }

  @Test
  void anEntryOpensInTheEditorUnlessThePreferencesSayOtherwise() {
    at = EntryWindow.of(files, messages, CLUB, "");
    click("Send the plan", 2);
    HeadlessFx.waitUntil("editor", this::isEditing);
  }

  @Test
  void anEntryOpensInTheOutlineOfItsFile() {
    at = EntryWindow.of(files, messages, CLUB, "lists.open_in = \"outline\"");
    click("Draw it", 2);
    HeadlessFx.waitUntil(
        "outline",
        () ->
            at.window.shownProperty().get().orElseThrow()
                    instanceof WindowState.ShownFile(Path path)
                && path.equals(at.file)
                && at.workbench.selectedEntriesProperty().get().stream()
                    .anyMatch(entry -> entry.title().equals("Draw it")));
    assertFalse(isEditing());
  }

  @Test
  void anEntryOpensInTheInspector() {
    at = EntryWindow.of(files, messages, CLUB, "lists.open_in = \"inspector\"");
    if (isInspecting()) {
      at.run(CommandId.TOGGLE_INSPECTOR);
      HeadlessFx.waitUntil("away", () -> !isInspecting());
    }
    click("Draw it", 1);
    assertFalse(isInspecting());
    click("Draw it", 2);
    HeadlessFx.waitUntil("inspector", this::isInspecting);
    HeadlessFx.waitUntil(
        "entry",
        () ->
            at.workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().title().equals("Draw it"))
                .isPresent());
    assertFalse(isEditing());
    // It stays when another one is opened.
    click("Send the plan", 2);
    assertTrue(isInspecting());
  }

  // --- The order -------------------------------------------------------------------

  @Test
  void theUsualOrderIsThatOfTheViewsThatNameNone() {
    String more =
        """

        [[view]]
        name = "Ordered"
        [[view.block]]
        query = "done or not done"
        sort = ["-title"]
        """;
    at = EntryWindow.of(files, messages, "* B\n* C\n* A\n", more);
    assertEquals(List.of("B", "C", "A"), titles());
    change("lists.default_sort = [\"title\"]\n" + more);
    HeadlessFx.waitUntil("sorted", () -> titles().equals(List.of("A", "B", "C")));
    SidebarLines.click(at.scene, "Ordered");
    HeadlessFx.waitUntil("its own", () -> titles().equals(List.of("C", "B", "A")));
  }

  private List<String> titles() {
    return at.rows().stream().map(EntryRow::plainTitle).toList();
  }
}
