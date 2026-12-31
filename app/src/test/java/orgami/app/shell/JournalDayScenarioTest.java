package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.text.Text;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.DayStream;
import orgami.app.journal.JournalLevel;
import orgami.app.journal.JournalPage;
import orgami.app.journal.SearchKind;
import orgami.app.note.CompletionSource.Suggestion;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.DateChanges;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.When;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The demonstration of plan/M14.md from its first step to its last, in one window, on a copy of the
 * sample with a few invented files beside it. After each step every file is what the step asked
 * for, and no other byte has changed; and the page shows it.
 */
@ExtendWith(HeadlessFx.class)
class JournalDayScenarioTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 2);

  private static final String QUOTES = "Compare the quotes of the painters";
  private static final String BENCH = "Sand the bench";
  private static final String NOTARY = "Remind the notary";
  private static final String GLAZIER = "Pay the glazier";
  private static final String INSURANCE = "Pay the insurance of the building site";
  private static final String SLATES = "Order the slates";
  private static final String DIGGER = "Ask who lends a small digger";
  private static final String BOOKS = "Return the books of the library";

  /** The sample wants an identifier for every entry of a file that is written: they are there. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000001
      :END:
      ** TODO Compare the quotes of the painters
      SCHEDULED: <2027-02-02 Tue>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000002
      :END:
      Two of them have seen the hall.

      - [X] The one of the village
      - [ ] The one of the town
      ** TODO Sand the bench :bench:
      SCHEDULED: <2027-02-02 Tue>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000003
      :END:
      ** TODO Remind the notary
      SCHEDULED: <2027-01-29 Fri>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000004
      :END:
      ** TODO Pay the glazier
      SCHEDULED: <2027-01-31 Sun>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000005
      :END:
      ** TODO Pay the insurance of the building site
      DEADLINE: <2027-02-01 Mon>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000006
      :END:
      ** TODO Order the slates
      SCHEDULED: <2027-02-05 Fri 10:00>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000007
      :END:
      The offer came on [2027-02-02 Tue], with the samples of the quarry.
      ** DONE Review of the drawings
      CLOSED: [2027-02-01 Mon 09:45] SCHEDULED: <2027-02-01 Mon 08:30-09:15>
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000008
      :END:
      :LOGBOOK:
      CLOCK: [2027-02-01 Mon 08:30]--[2027-02-01 Mon 09:45] =>  1:15
      :END:
      ** ONGOING Oil for the bench :bench:
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000009
      :END:
      ** TODO Wax for the bench :bench:
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000014
      :END:
      """;

  private static final String PLAN =
      """
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000010
      :END:
      #+title: Plan of the lake room
      The window goes to the south, where the frost stays longest.
      """;

  private static final String YESTERDAY =
      """
      #+title: 2027-02-01
      Rain all day.
      * TODO Ask who lends a small digger
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000011
      :END:
      The one of last year was too wide for the gate.
      * DONE Sweep the cellar
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000012
      :END:
      """;

  private static final String FRIDAY =
      """
      #+title: 2027-01-29
      The ice holds.
      * TODO Return the books of the library
      :PROPERTIES:
      :ID:       10000000-0000-4000-8000-000000000013
      :END:
      """;

  private static final String AUTUMN =
      """
      #+title: 2026-11-03
      The first frost of the year, and the last apples.
      """;

  private static final String WEEK = "#+title: 2027-W05\nThe week of the painters.\n";

  /** The keys of the demonstration: a part of one's own, and two properties of the day. */
  private static final String OWN_PART =
      """
        [[ui.journal.section]]
        name = "On the bench"
        query = "tag:bench"
        on = "today"
      """;

  private static final String OWN_PROPERTIES =
      """

      [[property]]
      key = "Mood"
      type = "enum"
      values = ["good", "fair", "low"]

      [[property]]
      key = "Sleep"
      type = "duration"
      """;

  /** The sample has no notes of weeks: they are on for the level Week. */
  private static final String WEEKLY =
      "\n[notes.weekly]\nmode = \"file\"\ndirectory = \"journal/weeks\"\n"
          + "file_name = \"{xxxx}-W{ww}.org\"\n";

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private JournalWindow at;
  private Path house;
  private Path today;
  private Path yesterday;
  private Path friday;

  @AfterEach
  void close() {
    if (at != null) {
      at.close();
    }
    files.close();
  }

  // --- The window --------------------------------------------------------------

  private void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse("2027-02-02T09:30:00Z"), ZoneOffset.UTC);
    Sample.FIRST.copyTo(files);
    String chosen = files.read(files.preferencesFile());
    String own =
        chosen
            .replaceFirst("(?m)^( *\\[\\[ui\\.journal\\.section]])$", OWN_PART.strip() + "\n$1")
            .replaceFirst(
                "(?m)^\\[notes\\.daily]$", "[notes.daily]\nproperties = [\"Mood\", \"Sleep\"]");
    assertNotEquals(chosen, own);
    files.preferences(own + WEEKLY + OWN_PROPERTIES);
    house = files.write("agenda/house.org", HOUSE);
    files.write("notes/plan.org", PLAN);
    yesterday = files.write("journal/2027-02-01.org", YESTERDAY);
    friday = files.write("journal/2027-01-29.org", FRIDAY);
    files.write(
        "journal/2027-01-05.org", "#+title: 2027-01-05\n" + "Snow on the hill.\n\n".repeat(30));
    files.write(
        "journal/2026-12-20.org", "#+title: 2026-12-20\n" + "A walk to the mill.\n\n".repeat(30));
    files.write("journal/2026-11-03.org", AUTUMN);
    files.write("journal/weeks/2027-W05.org", WEEK);
    today = files.root().resolve("journal/2027-02-02.org");
    at = new JournalWindow(files, messages);
  }

  private JournalPage page() {
    return at.page();
  }

  private void assertDay(LocalDate day) {
    at.awaitPage();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    assertEquals(day, fx(() -> page().day().orElseThrow().day()));
  }

  /** The names of the parts with something in them, from the top. */
  private List<String> parts() {
    return at.texts("day-column-title");
  }

  private List<EntryInfo> entries(NamedPart part) {
    return fx(() ->
        page().day().flatMap(day -> day.part(part)).stream()
            .flatMap(one -> one.entries().stream())
            .map(one -> one.entry())
            .toList());
  }

  private int count(NamedPart part) {
    return entries(part).size();
  }

  /** The entries of the invented files in a part; the sample has its own. */
  private List<String> own(NamedPart part) {
    return entries(part).stream()
        .filter(one -> !one.file().path().equals(files.demo()))
        .map(EntryInfo::title)
        .toList();
  }

  private Button button(String text) {
    return fx(() ->
        at.inSight()
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(one -> text.equals(one.getText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no button " + text)));
  }

  private void press(String text) {
    Button button = button(text);
    HeadlessFx.waitUntil(text, () -> !button.isDisabled());
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(at.scene);
  }

  private String sheet() {
    HeadlessFx.waitUntil("sheet", () -> at.isThere("sheet-title"));
    HeadlessFx.awaitLayout(at.scene);
    return at.texts("sheet-title").getFirst();
  }

  private void choose(String text) {
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    HeadlessFx.run(() -> {
      ContextMenu menu = menu().orElseThrow();
      MenuItem item =
          menu.getItems().stream()
              .filter(one -> text.equals(one.getText()))
              .findFirst()
              .orElseThrow(() -> new AssertionError("no choice " + text));
      menu.hide();
      item.fire();
    });
    HeadlessFx.awaitLayout(at.scene);
  }

  private static Optional<ContextMenu> menu() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .filter(Window::isShowing)
            .findFirst());
  }

  private void openLine(String title) {
    HeadlessFx.click(at.scene, () -> at.titleOf(title));
    HeadlessFx.waitUntil("open", () -> fx(() -> at.line(title).lookup(".open-line") != null));
    at.awaitPage();
  }

  // --- The scenario ------------------------------------------------------------------------

  @Test
  void theDemonstrationOfTheJournalOfADay() {
    prepare();
    at.open(1000, 800);
    theWindowOpensOnToday();
    typeInTheEmptyNote();
    linkToANoteAndToTomorrow();
    addAnEntry();
    openALine();
    moveLateToToday();
    carryOver();
    dropOnTheHours();
    setAProperty();
    goToALinkedDayAndBack();
    week();
    allDays();
    search();
    threePanes();
  }

  /** The Journal of today: the day in parts at the left, its note at the right. */
  private void theWindowOpensOnToday() {
    assertDay(TODAY);
    assertEquals(
        List.of("Journal"),
        fx(() ->
            at.inSight("top-bar-tab")
                .map(ToggleButton.class::cast)
                .filter(ToggleButton::isSelected)
                .map(Labeled::getText)
                .toList()));
    assertEquals(List.of("2"), at.texts("day-column-number"));
    List<String> wanted = List.of("To do", "Late", "Under way", "Earlier notes", "On the bench");
    assertEquals(wanted, parts().stream().filter(wanted::contains).toList(), parts().toString());
    assertEquals(List.of(QUOTES, BENCH), own(NamedPart.TO_DO));
    assertEquals(List.of(BOOKS, DIGGER), own(NamedPart.EARLIER_NOTES));
    assertTrue(own(NamedPart.LATE).containsAll(List.of(NOTARY, GLAZIER)));
    HeadlessFx.run(() -> {
      Bounds column = inScene(page().lookup(".day-column"));
      Bounds note = inScene(page().pane());
      assertTrue(note.getMinX() >= column.getMaxX(), "the note is at the right of the day");
      assertTrue(note.getWidth() > column.getWidth(), "and has the most of the page");
    });
    assertTrue(fx(() -> page().pane().isDraft()), "a pale page: today has no note");
    assertFalse(Files.exists(today));
    at.assertNothingElse("to open the window writes nothing");
  }

  private static Bounds inScene(Node node) {
    return node.localToScene(node.getLayoutBounds());
  }

  private static final Pattern NEW_NOTE =
      Pattern.compile(
          "(:PROPERTIES:\n:ID: {7}[0-9a-f-]{36}\n:END:\n#\\+title: 2027-02-02\n)(.*)",
          Pattern.DOTALL);

  /** What the template gives, whose identifier is a new one. */
  private String template;

  private void typeInTheEmptyNote() {
    HeadlessFx.run(page().pane()::focusPage);
    at.write("Frost on the panes this morning.");
    HeadlessFx.waitUntil("the file", () -> Files.exists(today));
    HeadlessFx.waitUntil(
        "editor", () -> fx(() -> at.workbench.notes().editor().focusedProperty().get()));
    at.run(CommandId.SAVE);
    HeadlessFx.waitUntil("the sentence", () -> files.read(today).contains("morning."));
    String text = files.read(today);
    Matcher made = NEW_NOTE.matcher(text);
    assertTrue(made.matches(), text);
    template = made.group(1);
    assertEquals("Frost on the panes this morning.\n", made.group(2));
    at.awaitText(today, text);
    at.assertNothingElse("the note of today alone is new");
    assertTrue(fx(() -> page().pane().isEditor()), "one goes on writing");
    assertEquals(List.of("Saved"), at.texts("status-text"));
  }

  @SuppressWarnings("unchecked")
  private List<String> suggestions() {
    return fx(() -> {
      var list = (ListView<Suggestion>) at.scene.getRoot().lookup(".completion-rows");
      return list == null ? List.of() : list.getItems().stream().map(Suggestion::label).toList();
    });
  }

  private void linkToANoteAndToTomorrow() {
    at.write(" The panes are in [[lake room");
    HeadlessFx.waitUntil("the note", () -> suggestions().equals(List.of("Plan of the lake room")));
    at.type(KeyCode.ENTER);
    awaitWritten("][Plan of the lake room]]");
    at.write(". To be measured [[tomorrow");
    HeadlessFx.waitUntil("the day", () -> !suggestions().isEmpty());
    assertEquals("Wednesday 3 February 2027", suggestions().getFirst());
    at.type(KeyCode.ENTER);
    awaitWritten("][Wednesday 3 February 2027]]");
    at.write(".");
    at.type(KeyCode.ESCAPE);
    at.awaitText(
        today,
        template
            + "Frost on the panes this morning. The panes are in"
            + " [[id:10000000-0000-4000-8000-000000000010][Plan of the lake room]]."
            + " To be measured [[file:2027-02-03.org][Wednesday 3 February 2027]].\n");
    at.assertNothingElse("the links are in the note, and tomorrow has no file yet");
    HeadlessFx.waitUntil("read", () -> !fx(() -> page().pane().isEditor()));
    at.awaitSaid(page().pane(), "Plan of the lake room");
    assertFalse(at.says(page().pane(), "[["), "the links are shown as links");
  }

  /** A link is looked for off the thread of the interface before it is written. */
  private void awaitWritten(String end) {
    HeadlessFx.waitUntil("link", () -> at.workbench.notes().editor().text().endsWith(end + "\n"));
  }

  private void addAnEntry() {
    HeadlessFx.click(at.scene, () -> at.scene.lookup(".journal-add"));
    at.write("TODO Call the plumber");
    at.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("the entry", () -> files.read(today).contains("plumber"));
    String before = at.known(today);
    String text = files.read(today);
    assertEquals(before + "* TODO 09:30 Call the plumber\n", withoutNewIdentifier(text));
    at.awaitText(today, text);
    at.assertNothingElse("the entry is in the note of today");
    at.awaitSaid(page().pane(), "Call the plumber");
    assertTrue(fx(() -> field().isFocused() && field().getText().isEmpty()), "for the next one");
    assertTrue(at.isThere("page-task"), "it has a box to mark it done");
  }

  /** The preferences of the sample want an identifier for an entry: another one each time. */
  private static String withoutNewIdentifier(String text) {
    return text.replaceFirst("(plumber\n):PROPERTIES:\n:ID: {7}[0-9a-f-]{36}\n:END:\n$", "$1");
  }

  private TextField field() {
    return (TextField) at.scene.lookup(".journal-add");
  }

  private void openALine() {
    openLine(QUOTES);
    at.awaitSaid(page(), "Two of them have seen the hall.");
    assertTrue(at.says(page().pane(), "Frost on the panes"), "the note stays beside it");
    HeadlessFx.run(() -> ((CheckBox) at.node("task-box", "The one of the town")).fire());
    String checked = HOUSE.replace("- [ ] The one of the town", "- [X] The one of the town");
    at.awaitText(house, checked);
    at.assertNothingElse("the box is checked in its entry");
    assertTrue(at.isThere("open-line"), "the line is still open");

    String scheduled =
        scheduled(
            entry(QUOTES),
            checked,
            new When(OrgDate.of(TODAY.plusDays(1)), Optional.empty(), Optional.empty()));
    assertTrue(scheduled.contains(QUOTES + "\nSCHEDULED: <2027-02-03 Wed>\n"));
    press("Schedule");
    choose("Tomorrow");
    at.awaitText(house, scheduled);
    at.assertNothingElse("it is scheduled for tomorrow");
    assertEquals(List.of(BENCH), own(NamedPart.TO_DO), "it has left the day");
    assertFalse(at.isThere("open-line"));
  }

  /** The sample has late tasks of its own: they are moved too, and said by their number only. */
  private void moveLateToToday() {
    Map<Path, String> before = Map.of(house, at.known(house), files.demo(), at.known(files.demo()));
    Map<Path, String> after = new HashMap<>(before);
    List<EntryInfo> late = entries(NamedPart.LATE).stream().filter(this::isMovable).toList();
    assertEquals(4, late.size());
    for (EntryInfo entry : late) {
      after.compute(entry.file().path(), (_, text) -> forToday(entry, text));
    }
    assertTrue(after.get(house).contains(NOTARY + "\nSCHEDULED: <2027-02-02 Tue>\n"));
    assertTrue(after.get(house).contains(GLAZIER + "\nSCHEDULED: <2027-02-02 Tue>\n"));
    int lines = count(NamedPart.LATE);
    press("To Today");
    assertEquals("Move 4 unfinished entries to today?", sheet());
    at.assertNothingElse("nothing is written before the answer");
    at.type(KeyCode.ENTER);
    after.forEach(at::awaitText);
    at.assertNothingElse("the late tasks are for today, the deadline is where it was");
    assertEquals(List.of(BENCH, NOTARY, GLAZIER), own(NamedPart.TO_DO));
    assertEquals(lines - 4, count(NamedPart.LATE));
    assertTrue(own(NamedPart.LATE).contains(INSURANCE));

    at.run(CommandId.UNDO);
    before.forEach(at::awaitText);
    at.assertNothingElse("one step brings all of it back");
    assertEquals(lines, count(NamedPart.LATE));
    assertEquals(List.of(BENCH), own(NamedPart.TO_DO));
  }

  private boolean isMovable(EntryInfo entry) {
    return DateChanges.planned(new SelectedEntry(entry), PlanningKeyword.SCHEDULED).isPresent();
  }

  /** What Schedule makes of the file of an entry for today; its times stay. */
  private String forToday(EntryInfo entry, String text) {
    var stamp =
        DateChanges.planned(new SelectedEntry(entry), PlanningKeyword.SCHEDULED)
            .flatMap(DateChanges::stamp)
            .orElseThrow();
    return scheduled(entry, text, new When(OrgDate.of(TODAY), stamp.start(), stamp.end()));
  }

  /** What Schedule makes of the file of an entry: the date, and what the sample records of it. */
  private String scheduled(EntryInfo entry, String text, When when) {
    return Sample.after(
        new SetDate(
            PlanningKeyword.SCHEDULED,
            when,
            Optional.empty(),
            Optional.empty(),
            new NoteInput.Unasked()),
        at.session.stateProperty().get().preferences(),
        entry.file().path(),
        text,
        Sample.index(entry),
        TODAY.atTime(9, 30));
  }

  private EntryInfo entry(String title) {
    return Sample.only(at.session, one -> one.title().equals(title));
  }

  private void carryOver() {
    press("Carry Over");
    assertEquals("Move 2 open tasks to the note of today?", sheet());
    at.type(KeyCode.ENTER);
    String moved =
        FRIDAY.substring(FRIDAY.indexOf("* TODO"))
            + YESTERDAY.substring(YESTERDAY.indexOf("* TODO"), YESTERDAY.indexOf("* DONE"));
    at.awaitText(today, at.known(today) + moved);
    at.awaitText(friday, FRIDAY.substring(0, FRIDAY.indexOf("* TODO")));
    at.awaitText(
        yesterday,
        YESTERDAY.substring(0, YESTERDAY.indexOf("* TODO"))
            + YESTERDAY.substring(YESTERDAY.indexOf("* DONE")));
    at.assertNothingElse("the open tasks are in the note of today, byte for byte");
    assertEquals(0, count(NamedPart.EARLIER_NOTES));
    assertFalse(parts().contains("Earlier notes"), "a part with nothing is not there");
    at.awaitSaid(page().pane(), DIGGER);
    assertTrue(at.says(page().pane(), BOOKS));
  }

  private void dropOnTheHours() {
    assertFalse(at.isThere("grid-viewport"));
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    assertTrue(at.isThere("grid-viewport"));
    at.assertNothingElse("to show the hours writes nothing");
    String timed =
        scheduled(
            entry(BENCH),
            at.known(house),
            new When(
                OrgDate.of(TODAY),
                Optional.of(new ClockTime(15, 0)),
                Optional.of(new ClockTime(16, 0))));
    assertTrue(timed.contains(BENCH + " :bench:\nSCHEDULED: <2027-02-02 Tue 15:00-16:00>\n"));
    scrollTheHours(15);
    at.drag(at.titleOf(BENCH), hour(page().hours().grid(), 15.02), true);
    at.awaitText(house, timed);
    at.assertNothingElse("the bench has its hour");
    HeadlessFx.waitUntil("bar", () -> at.isThere("entry-chip"));
    assertTrue(at.node("entry-chip", BENCH).getAccessibleText().contains("15:00"));
    assertEquals(List.of(BENCH), own(NamedPart.SCHEDULE));
    at.run(CommandId.TOGGLE_JOURNAL_HOURS);
    assertTrue(at.texts("journal-row-time").toString().contains("15:00"));
    assertTrue(at.isThere("day-now-time"), "the line of now, over what is still to come");
    at.assertNothingElse("the list again");
  }

  /** With the wheel over the hours, until one of them is in the middle of what is seen of them. */
  private void scrollTheHours(double hour) {
    Node seen = fx(() -> page().hours().grid().lookup(".grid-viewport"));
    Point2D middle = JournalWindow.centre(seen);
    double delta = middle.getY() - hour(page().hours().grid(), hour).getY();
    HeadlessFx.run(() ->
        Event.fireEvent(
            seen,
            new ScrollEvent(
                ScrollEvent.SCROLL,
                middle.getX(),
                middle.getY(),
                middle.getX(),
                middle.getY(),
                false,
                false,
                false,
                false,
                false,
                false,
                0,
                delta,
                0,
                delta,
                ScrollEvent.HorizontalTextScrollUnits.NONE,
                0,
                ScrollEvent.VerticalTextScrollUnits.NONE,
                0,
                0,
                new PickResult(seen, middle.getX(), middle.getY()))));
    HeadlessFx.awaitLayout(at.scene);
  }

  /** Returns the place of an hour in the grid of one day. */
  private static Point2D hour(Node grid, double hour) {
    return fx(() -> {
      List<Node> all =
          grid.lookupAll(".hour-line").stream()
              .sorted((a, b) -> Double.compare(a.getLayoutY(), b.getLayoutY()))
              .toList();
      double top = all.getFirst().localToScene(0, 0).getY();
      double height = all.get(2).getLayoutY() - all.get(1).getLayoutY();
      return new Point2D(inScene(all.get(1)).getCenterX(), top + hour * height);
    });
  }

  private void setAProperty() {
    assertEquals(List.of("Mood", "Sleep"), at.texts("journal-property-name"));
    assertEquals(List.of("—", "—"), at.texts("journal-property-value"));
    HeadlessFx.click(
        at.scene, () -> at.inSight("journal-property-value").findFirst().orElseThrow());
    HeadlessFx.waitUntil("editor", () -> at.scene.lookup(".property-editor") != null);
    HeadlessFx.run(() -> {
      MenuButton list = (MenuButton) at.scene.lookup(".property-editor .choice-button");
      MenuItem good =
          list.getItems().stream()
              .filter(one -> "good".equals(one.getText()))
              .findFirst()
              .orElseThrow();
      list.hide();
      good.fire();
    });
    at.awaitText(today, at.known(today).replaceFirst(":END:\n", ":Mood:     good\n:END:\n"));
    at.assertNothingElse("the property is in the drawer of the note");
    HeadlessFx.waitUntil(
        "shown", () -> at.texts("journal-property-value").equals(List.of("good", "—")));
  }

  private void goToALinkedDayAndBack() {
    List<String> rows = at.texts("under-note-name");
    assertEquals(List.of(SLATES), rows);
    ButtonBase row =
        fx(() ->
            page().under().stops().stream()
                .filter(one ->
                    one.lookup(".under-note-name") instanceof Label name
                        && name.getText().equals(SLATES))
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(row::fire);
    assertDay(LocalDate.of(2027, 2, 5));
    assertTrue(
        fx(() -> page().selectedEntries().stream().anyMatch(one -> one.title().equals(SLATES))));
    at.run(CommandId.PLACE_BACK);
    assertDay(TODAY);
    assertTrue(at.says(page().pane(), "Frost on the panes"));
    at.assertNothingElse("going to a day writes nothing");
  }

  private void week() {
    at.run(CommandId.SHOW_JOURNAL_WEEK);
    assertEquals(JournalLevel.WEEK, fx(() -> page().level()));
    assertEquals(List.of("Week 5"), at.texts("period-name"));
    List<String> days = fx(() -> at.inSight("period-row").map(Node::getAccessibleText).toList());
    assertEquals(7, days.size());
    assertTrue(days.getFirst().contains("1 of 2 done"), days.getFirst());
    assertTrue(days.getFirst().contains("1 hour 15"), days.getFirst());
    var totals = fx(() -> page().period().orElseThrow().totals().summary());
    assertEquals(75, totals.clockedMinutes());
    assertEquals(1, totals.done());
    assertTrue(at.isThere("period-table"), "the table of the properties");
    // The note of the week, and the days that have one under it.
    assertTrue(at.says(page().pane(), "The week of the painters."));
    DayStream row = fx(() -> (DayStream) page().lookup(".period-days .day-stream"));
    assertEquals(List.of(TODAY, TODAY.minusDays(1)), fx(() -> row.datesProperty().get()));
    assertTrue(at.says(row, "Frost on the panes this morning."));
    HeadlessFx.run(() -> row.scrollTo(TODAY.minusDays(1)));
    at.awaitSaid(row, "Rain all day.");
    at.assertNothingElse("the week writes nothing");
  }

  private void allDays() {
    at.run(CommandId.SHOW_JOURNAL_ALL);
    assertEquals(JournalLevel.ALL, fx(() -> page().level()));
    List<LocalDate> dates = fx(() -> page().stream().datesProperty().get());
    assertEquals(
        List.of(
            TODAY,
            LocalDate.of(2027, 2, 1),
            LocalDate.of(2027, 1, 29),
            LocalDate.of(2027, 1, 5),
            LocalDate.of(2026, 12, 20),
            LocalDate.of(2026, 11, 3)),
        dates);
    assertFalse(at.says(page().stream(), "The first frost of the year"));
    // Page after page, as a user scrolls, down to three months before.
    HeadlessFx.run(() -> page().stream().requestFocus());
    for (int i = 0; i < 30 && !at.says(page().stream(), "The first frost of the year"); i++) {
      at.type(KeyCode.PAGE_DOWN);
      at.awaitPage();
    }
    assertTrue(at.says(page().stream(), "The first frost of the year"));
    at.assertNothingElse("scrolling writes nothing");

    HeadlessFx.click(at.scene, () -> words(page().stream(), "The first frost of the year"));
    HeadlessFx.waitUntil("editor", () -> at.workbench.notes().isOpen());
    assertDay(LocalDate.of(2026, 11, 3));
    assertEquals(
        Optional.of(files.root().resolve("journal/2026-11-03.org")),
        fx(() -> at.workbench.notes().file()));
    int caret = fx(() -> at.workbench.notes().editor().caretInFile());
    int start = AUTUMN.indexOf("The first");
    assertTrue(caret > start && caret < AUTUMN.length(), "the caret is where the click was");
    at.type(KeyCode.ESCAPE);
    at.awaitPage();
    at.assertNothingElse("a click in a day writes nothing");
  }

  private static Node words(Node in, String text) {
    return EntryWindow.all(in)
        .filter(EntryWindow::isInSight)
        .filter(node -> node instanceof Text one && one.getText().contains(text))
        .findFirst()
        .orElseThrow();
  }

  /** The Wiki has the word too, and is left out. */
  private void search() {
    at.run(CommandId.SEARCH_JOURNAL);
    var found = at.workbench.foundPage();
    assertEquals(SearchKind.JOURNAL, fx(() -> found.kindProperty().get()));
    HeadlessFx.waitUntil("field", () -> found.field().isFocused());
    at.write("frost");
    HeadlessFx.waitUntil("results", () -> found.isReady() && !results().isEmpty());
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(List.of("2026-11-03.org", "2027-02-02.org"), results().stream().sorted().toList());
    HeadlessFx.run(
        () -> found.list().getSelectionModel().select(results().indexOf("2027-02-02.org")));
    HeadlessFx.waitUntil("preview", () -> at.says(found.node(), "Frost on the panes"));
    HeadlessFx.run(found.field()::requestFocus);
    at.type(KeyCode.ENTER);
    assertDay(TODAY);
    at.assertNothingElse("the search writes nothing");
  }

  private List<String> results() {
    return fx(() ->
        at.workbench.foundPage().list().getItems().stream()
            .map(row ->
                row.entry()
                    .map(EntryInfo::title)
                    .orElseGet(() -> row.file().file().path().getFileName().toString()))
            .toList());
  }

  /** The other layouts keep the page of a day that they had: the note, and its agenda beside it. */
  private void threePanes() {
    files.preferences(
        files.read(files.preferencesFile()).replace("\n[ui]\n", "\n[ui]\nlayout = \"panes\"\n"));
    at.session.refresh();
    TestWorkspace.await(at.session, one -> one.preferences().ui().layout() == Layout.PANES);
    HeadlessFx.awaitLayout(at.scene);
    HeadlessFx.run(at.window.commands().get(CommandId.SHOW_DAY_NOTE)::run);
    Node day = fx(() -> at.workbench.dayPage().node());
    HeadlessFx.waitUntil("day", () -> EntryWindow.isInSight(day));
    HeadlessFx.run(at.window.commands().get(CommandId.GO_TODAY)::run);
    at.awaitPage();
    assertTrue(at.isThere("sidebar-pane") && at.isThere("inspector-pane"));
    assertFalse(at.isThere("top-bar-tab"));
    for (String style :
        List.of(
            "journal-page",
            "week-row",
            "day-column",
            "journal-rows",
            "journal-note-head",
            "journal-properties",
            "journal-add",
            "under-note",
            "writing-bar")) {
      assertFalse(at.isThere(style), "nothing of the Journal: " + style);
    }
    assertEquals(
        Optional.of(today), fx(() -> at.workbench.notes().file()), "the note is in its editor");
    assertTrue(fx(() -> at.workbench.notes().editor().text()).contains("Frost on the panes"));
    HeadlessFx.waitUntil("agenda", () -> fx(() -> at.inSight("entry-row").anyMatch(row -> true)));
    at.assertNothingElse("another layout writes nothing");
  }
}
