package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalLevel;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestWorkspace;

/**
 * Looking writes nothing and creates nothing (plan/M14.md, exit criteria): everything of the
 * Journal is opened and walked, and every file and folder of the workspace is what it was, to the
 * byte and to the time of its last change.
 */
@ExtendWith(HeadlessFx.class)
class JournalLookingTest {
  private static final LocalDate TODAY = JournalDays.TODAY;

  /** The notes of the periods are on, and not one of them is there. */
  private static final String PERIODS =
      """
      [notes.weekly]
      mode = "file"
      directory = "weeks"
      [notes.monthly]
      mode = "file"
      directory = "months"
      [notes.yearly]
      mode = "file"
      directory = "years"
      """;

  private static final String PROPERTIES =
      """
      [[property]]
      key = "Mood"
      type = "enum"
      values = ["good", "low"]
      [[property]]
      key = "Sleep"
      type = "duration"
      """;

  private static final String TREE =
      """
      * 2027
      ** 2027-02 February
      *** 2027-02-01 Monday
      Rain all day.
      **** TODO Ask who lends a small digger
      *** 2027-02-03 Wednesday
      Frost on the panes this morning.
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private JournalWindow at;
  private Map<Path, String> before;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    JournalDays.write(files);
    files.write(
        "notes/pond.org",
        "#+title: The pond\nMeasured as [[file:../days/2027-02-03.org][that morning]] says.\n");
    files.write("days/2026-02-03.org", "#+title: 2026-02-03\nThe first snowdrops by the gate.\n");
    files.write("days/2026-11-20.org", "#+title: 2026-11-20\nFog, and no wind at all.\n");
  }

  @AfterEach
  void close() {
    at.close();
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(String mode) {
    boolean tree = mode.equals("datetree");
    if (tree) {
      files.write("journal.org", TREE);
    }
    files.preferences(
        JournalDays.preferences(files, PROPERTIES + PERIODS)
                .replace(
                    "[notes.daily]\n",
                    "[notes.daily]\nproperties = [\"Mood\", \"Sleep\"]\n"
                        + (tree ? "mode = \"datetree\"\ndatetree_file = \"journal.org\"\n" : ""))
            + EntryWindow.ALL);
    before = workspace();
    at = new JournalWindow(files, Messages.load(Language.ENGLISH));
    at.open(1000, 900);
  }

  /** Every file and folder of the workspace; those of the application are its own. */
  private Map<Path, String> workspace() {
    return files.disk().entrySet().stream()
        .filter(one -> one.getKey().startsWith(files.root()))
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private void assertUntouched(String what) {
    at.awaitPage();
    assertEquals(before, workspace(), what);
    assertFalse(at.isEnabled(CommandId.UNDO), what + ": there is nothing to take back");
    assertFalse(fx(at.workbench::hasFailed), what);
  }

  private void assertLevel(JournalLevel level) {
    at.awaitPage();
    assertEquals(level, fx(() -> at.page().level()));
  }

  // --- The walk --------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"file-per-day", "datetree"})
  void lookingWritesNothingAndCreatesNothing(String mode) {
    open(mode);
    assertUntouched("today");
    theDayAndItsLines();
    aDayWithoutANote();
    theWaysToADay();
    thePeriods();
    allDays();
    theAgenda();
    theSearch();
    // What a leaving window saves is not the workspace either.
    at.close();
    files.close();
    assertEquals(before, workspace(), "the end");
  }

  private void theDayAndItsLines() {
    int lines = fx(() -> at.page().day().orElseThrow().entries().size());
    assertTrue(lines > 15, "every part of a day: " + lines);
    // Every head unfolded and every line opened in its place, then closed.
    HeadlessFx.run(at.page()::focusLines);
    at.type(KeyCode.HOME);
    int opened = 0;
    for (int i = 0; i < 2 * lines; i++) {
      at.type(KeyCode.RIGHT);
      at.awaitPage();
      opened += at.isThere("open-line") ? 1 : 0;
      at.type(KeyCode.LEFT, KeyCode.DOWN);
    }
    assertTrue(opened > 15, "lines opened: " + opened);
    assertUntouched("lines opened and closed");
    // The page of one, and back.
    at.type(KeyCode.HOME, KeyCode.ENTER);
    assertTrue(fx(() -> at.page().isEntryOpen()));
    at.type(KeyCode.ESCAPE);
    assertFalse(fx(() -> at.page().isEntryOpen()));
    assertUntouched("the page of an entry");
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    assertTrue(at.isThere("grid-viewport"));
    assertUntouched("the hours");
    HeadlessFx.run(() -> at.page().hours().grid().requestFocus());
    at.type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.UP, KeyCode.ESCAPE);
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    assertUntouched("the list");
    // The caret in a note, and out of it again.
    HeadlessFx.run(at.page().pane()::focusPage);
    at.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("editor", () -> at.workbench.notes().isOpen());
    at.type(KeyCode.DOWN, KeyCode.END, KeyCode.ESCAPE);
    HeadlessFx.waitUntil("read", () -> !fx(() -> at.page().pane().isEditor()));
    assertUntouched("the caret in the note");
  }

  /** The pale page with the caret, the field with nothing in it, a property opened and given up. */
  private void aDayWithoutANote() {
    HeadlessFx.run(() -> at.page().days().requestFocus());
    at.type(KeyCode.RIGHT);
    at.awaitPage();
    HeadlessFx.waitUntil("pale", () -> fx(() -> at.page().pane().isDraft()));
    HeadlessFx.run(at.page().pane()::focusPage);
    at.awaitPage();
    HeadlessFx.click(at.scene, () -> at.scene.lookup(".journal-add"));
    at.type(KeyCode.ENTER, KeyCode.ESCAPE);
    at.run(CommandId.EDIT_DAY_PROPERTIES);
    HeadlessFx.waitUntil(
        "a property",
        () ->
            fx(() -> at.scene.getFocusOwner().getStyleClass().toString())
                .contains("journal-property-value"));
    at.type(KeyCode.TAB, KeyCode.ENTER);
    HeadlessFx.waitUntil("its editor", () -> at.isThere("property-editor"));
    at.type(KeyCode.ESCAPE);
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    assertUntouched("a day without a note");
  }

  private void theWaysToADay() {
    at.run(CommandId.SHOW_SMALL_MONTH);
    at.type(KeyCode.PAGE_UP, KeyCode.PAGE_DOWN, KeyCode.DOWN, KeyCode.ENTER);
    assertUntouched("the small month");
    HeadlessFx.run(at.window.commands().get(CommandId.GO_TO_DATE)::run);
    HeadlessFx.waitUntil("field", () -> at.scene.lookup(".month-popover .text-field") != null);
    HeadlessFx.run(
        () -> ((TextField) at.scene.lookup(".month-popover .text-field")).setText("2028-02-29"));
    at.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "the day",
        () ->
            fx(() -> at.page().day())
                .filter(day -> day.day().equals(LocalDate.of(2028, 2, 29)))
                .isPresent());
    assertUntouched("Go to Date");
    at.run(CommandId.GO_BACK);
    at.run(CommandId.GO_FORWARD);
    at.run(CommandId.PLACE_BACK);
    at.run(CommandId.PLACE_FORWARD);
    at.run(CommandId.GO_TODAY);
    assertUntouched("Back and Forward");
  }

  /** Not one has its note. */
  private void thePeriods() {
    Map<CommandId, JournalLevel> levels = new LinkedHashMap<>();
    levels.put(CommandId.SHOW_JOURNAL_WEEK, JournalLevel.WEEK);
    levels.put(CommandId.SHOW_JOURNAL_MONTH, JournalLevel.MONTH);
    levels.put(CommandId.SHOW_JOURNAL_YEAR, JournalLevel.YEAR);
    for (var level : levels.entrySet()) {
      at.run(level.getKey());
      assertLevel(level.getValue());
      assertTrue(fx(() -> at.page().pane().isDraft()), "pale: " + level.getValue());
      HeadlessFx.run(at.page().pane()::focusPage);
      at.run(CommandId.GO_BACK);
      at.run(CommandId.GO_FORWARD);
      HeadlessFx.run(at.page()::focusContent);
      at.type(KeyCode.DOWN, KeyCode.END, KeyCode.HOME);
      assertUntouched("the level " + level.getValue());
      // A level down, by its first row.
      at.type(KeyCode.ENTER);
      assertUntouched("under the level " + level.getValue());
      at.run(CommandId.GO_TODAY);
    }
  }

  private void allDays() {
    at.run(CommandId.SHOW_JOURNAL_ALL);
    assertLevel(JournalLevel.ALL);
    HeadlessFx.run(() -> at.page().stream().requestFocus());
    at.type(KeyCode.PAGE_DOWN, KeyCode.END, KeyCode.TAB, KeyCode.HOME, KeyCode.TAB);
    assertUntouched("All");
    HeadlessFx.click(at.scene, () -> at.scene.lookup(".stream-day-date"));
    assertLevel(JournalLevel.DAY);
    assertUntouched("a day of All");
  }

  private void theAgenda() {
    at.run(CommandId.SHOW_WEEK);
    HeadlessFx.waitUntil("panel", () -> at.isThere("day-glance"));
    assertUntouched("the panel of the Agenda");
    at.run(CommandId.SHOW_MONTH);
    for (LocalDate day : List.of(TODAY, TODAY.plusDays(1))) {
      HeadlessFx.run(() -> {
        at.workbench.calendar().month().goTo(day);
        at.workbench.calendar().requestFocus();
      });
      at.type(KeyCode.ENTER);
      HeadlessFx.waitUntil("band", () -> fx(() -> at.workbench.openedBand().isPresent()));
      at.awaitPage();
      assertUntouched("the band of a day");
      Node close = fx(() -> at.inSight("band-close").findFirst().orElseThrow());
      HeadlessFx.click(close);
      HeadlessFx.awaitLayout(at.scene);
    }
  }

  private void theSearch() {
    at.run(CommandId.SEARCH_JOURNAL);
    HeadlessFx.waitUntil("field", () -> fx(() -> at.workbench.foundPage().field().isFocused()));
    at.write("morning");
    HeadlessFx.waitUntil(
        "found",
        () ->
            fx(() ->
                at.workbench.foundPage().isReady()
                    && !at.workbench.foundPage().list().getItems().isEmpty()));
    HeadlessFx.awaitLayout(at.scene);
    assertUntouched("the search");
    at.type(KeyCode.ENTER);
    assertLevel(JournalLevel.DAY);
    assertUntouched("what was found");
  }
}
