package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PageSubject;
import orgami.app.note.Passage;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;

/** What is under the note of a day (plan/UI.md §3, "Under the note"). The files are invented. */
@ExtendWith(HeadlessFx.class)
class UnderNoteTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 3);
  private static final String NOTE =
      """
      #+title: 2027-02-03
      Frost on the panes this morning, and the birds were at the feeder before the sun was up.
      """;
  private static final String POND =
      """
      #+title: The pond
      The ice was measured, as [[file:../days/2027-02-03.org][the note of that morning]] says.
      * Depth
      Nothing yet.
      """;
  private static final String HOUSE =
      """
      #+title: House by the lake
      * Roof
      ** TODO Order the slates
      SCHEDULED: <2027-02-05 Fri>
      The quote came on [2027-02-03 Wed], with the samples of the quarry.
      ** Gutters
      They were seen on [2027-02-03 Wed 10:00], and hold.
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path pond;
  private Path house;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock("2027-02-03T11:26:00", ZoneOffset.UTC);
    pond = files.write("notes/pond.org", "#+title: The pond\nIce.\n");
    house = files.write("house.org", "* Roof\nWhole.\n");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  /** One of each kind, and two years. */
  private void writeAll() {
    files.write("days/2027-02-03.org", NOTE);
    pond = files.write("notes/pond.org", POND);
    house = files.write("house.org", HOUSE);
    files.write(
        "notes/birds.org",
        "#+title: Birds\n* Feeder\nFilled again, see 2027-02-03 for the list.\n");
    files.write(
        "days/2026-02-03.org",
        "#+title: 2026-02-03\nRain all day, and the *first* snowdrops by the gate.\n");
    files.write("days/2024-02-03.org", "#+title: 2024-02-03\n");
  }

  // --- Support ---------------------------------------------------------------

  /** Where the notes of the days are. */
  private String daily = "directory = \"days\"";

  private String preferences(String more) {
    return more
        + "\n[notes]\nfile_id = false\n[notes.daily]\n"
        + daily
        + "\n"
        + "[workspace]\nroots = ["
        + TestWorkspace.quoted(files.root())
        + "]"
        + EntryWindow.ALL;
  }

  private void open(double width, String more) {
    files.preferences(preferences(more));
    session = files.session(Optional.empty());
    show(width, WindowState.DEFAULT);
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitUnder();
  }

  private void show(double width, WindowState state) {
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, 760);
    scene = fx(() -> window.stage().getScene());
  }

  private void open() {
    open(1000, "");
  }

  private void change(String more) {
    files.preferences(preferences(more));
    HeadlessFx.run(session::refresh);
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private void awaitUnder() {
    HeadlessFx.waitUntil(
        "under the note",
        () -> fx(() -> page().getScene() != null && page().isReady() && page().under().isReady()));
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitDay(LocalDate day) {
    HeadlessFx.waitUntil(
        "day " + day,
        () -> fx(() -> page().day().filter(one -> one.day().equals(day)).isPresent()));
    awaitUnder();
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void go(LocalDate day) {
    HeadlessFx.run(() -> page().days().requestFocus());
    long steps = day.toEpochDay() - fx(() -> page().day().orElseThrow().day()).toEpochDay();
    for (long i = 1; i <= Math.abs(steps); i++) {
      HeadlessFx.type(steps < 0 ? KeyCode.LEFT : KeyCode.RIGHT);
      awaitDay(day.minusDays(steps - i * Long.signum(steps)));
    }
  }

  /** What a screen reader says of the rows and the buttons, from the top. */
  private List<String> said() {
    return fx(() ->
        page().under().stops().stream()
            .filter(EntryWindow::isInSight)
            .map(Node::getAccessibleText)
            .toList());
  }

  /** The titles of the rows, or their years. */
  private List<String> names() {
    return texts("under-note-name");
  }

  private List<String> texts(String style) {
    return fx(() ->
        page().under().lookupAll("." + style).stream()
            .filter(EntryWindow::isInSight)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private void awaitNames(String... names) {
    HeadlessFx.waitUntil("rows", () -> names().equals(List.of(names)));
  }

  private ButtonBase row(String name) {
    return fx(() ->
        page().under().stops().stream()
            .filter(one ->
                one.lookup(".under-note-name") instanceof Label label
                    && label.getText().equals(name))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no row " + name)));
  }

  private String shownFile() {
    return fx(() ->
            page().pane().shownProperty().get().map(one -> one.file().getFileName().toString()))
        .orElse("");
  }

  // --- What is listed --------------------------------------------------------

  @Test
  void bothListsSayTheirKindsTheirPagesAndTheLines() {
    writeAll();
    open();
    awaitNames("The pond", "Order the slates", "Gutters", "Feeder", "2026", "2024");
    assertEquals(List.of("Linked to this day", "On this day"), texts("page-links-title"));
    assertEquals(List.of("4", "2"), texts("under-note-count"));
    assertEquals(List.of("Links", "Dates", "Mentions"), texts("under-note-kind"));
    assertEquals(
        List.of(
            "the note of that morning", "[2027-02-03 Wed]", "[2027-02-03 Wed 10:00]", "2027-02-03"),
        texts("under-note-named"));
    String shown = TestWorkspace.shown("notes/pond.org");
    assertEquals(
        List.of(
            "Link in The pond, "
                + shown
                + ", The ice was measured, as the note of that morning says.",
            "Date in Order the slates, house.org › Roof, The quote came on [2027-02-03 Wed], with"
                + " the samples of the quarry.",
            "Date in Gutters, house.org › Roof, They were seen on [2027-02-03 Wed 10:00], and"
                + " hold.",
            "Mention in Feeder, "
                + TestWorkspace.shown("notes/birds.org")
                + ", Filled again, see 2027-02-03 for the list.",
            "Note of 3 Feb 2026, 1 year ago, Rain all day, and the first snowdrops by the"
                + " gate.",
            "Note of 3 Feb 2024, 3 years ago, Empty"),
        said());
    assertEquals(List.of(), fx(() -> page().pane().links()), "the lists say it once");
  }

  /** {@code ui.journal.linked} and {@code ui.journal.on_this_day}: nothing at all is left. */
  @Test
  void eachListCanBeTurnedOffAlone() {
    writeAll();
    open(1000, "[ui.journal]\nlinked = []\non_this_day = false\n");
    assertFalse(fx(() -> page().under().isVisible()));
    assertFalse(fx(() -> EntryWindow.isInSight(page().pane().lookup(".page-links-scroll"))));

    change("[ui.journal]\nlinked = [\"links\"]\non_this_day = false\n");
    awaitNames("The pond");
    assertEquals(List.of(), texts("under-note-kind"), "one kind needs no name");
    change("[ui.journal]\nlinked = [\"dates\"]\non_this_day = false\n");
    awaitNames("Order the slates", "Gutters");
    change("[ui.journal]\nlinked = [\"mentions\"]\non_this_day = false\n");
    awaitNames("Feeder");
    change("[ui.journal]\nlinked = []\n");
    awaitNames("2026", "2024");
    assertEquals(List.of("On this day"), texts("page-links-title"));
    change("[ui.journal]\non_this_day = false\n[links]\nmentions = false\n");
    awaitNames("The pond", "Order the slates", "Gutters");
  }

  @Test
  void aLinkTypedInAnotherNoteIsThereAfterTheSave() {
    files.write("days/2027-02-03.org", NOTE);
    open();
    assertFalse(fx(() -> page().under().isVisible()));
    HeadlessFx.run(() ->
        workbench.edit(
            Passage.wholeFile(
                session.stateProperty().get().content().outline(pond).orElseThrow())));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().length());
      editor.requestFocus();
    });
    type("See [[2027-02-03]].");
    run(CommandId.SAVE);
    HeadlessFx.waitUntil("saved", () -> files.read(pond).contains("[[2027-02-03]]"));
    run(CommandId.SHOW_JOURNAL);
    awaitDay(TODAY);
    awaitNames("The pond");
    assertEquals(List.of("2027-02-03"), texts("under-note-named"));
  }

  private void type(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .mapToObj(Character::toString)
            .forEach(letter ->
                Event.fireEvent(
                    scene.getFocusOwner(),
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        letter,
                        letter,
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
    HeadlessFx.awaitLayout(scene);
  }

  @Test
  void aDateIsThereAsLongAsItIsWritten() {
    files.write("days/2027-02-03.org", NOTE);
    open();
    files.edit(house, "Whole.", "Seen on [2027-02-03 Wed].");
    files.refresh(session, house);
    awaitNames("Roof");
    files.edit(house, "Seen on [2027-02-03 Wed].", "Whole.");
    files.refresh(session, house);
    HeadlessFx.waitUntil("gone", () -> !page().under().isVisible());
  }

  /** The three ways to name a day, none of which needs a note. */
  @ParameterizedTest
  @ValueSource(
      strings = {"[[2027-02-10]]", "[[file:../days/2027-02-10.org][then]]", "[2027-02-10 Wed]"})
  void aDayWithoutANoteListsWhatNamesIt(String link) {
    files.write("notes/pond.org", "#+title: The pond\nAgain on " + link + ".\n");
    open();
    go(LocalDate.of(2027, 2, 10));
    awaitNames("The pond");
    assertTrue(fx(() -> page().pane().isDraft()), "the pale page is there too");
    assertFalse(files.root().resolve("days").toFile().exists(), "looking makes nothing");
  }

  @Test
  void aDayOfADateTreeWithoutItsHeadingListsWhatNamesIt() {
    files.write("journal.org", "* 2027\n");
    files.write(
        "notes/pond.org",
        "#+title: The pond\nOn [[file:../journal.org::*2027-02-10 Wednesday][that day]].\n");
    daily = "mode = \"datetree\"";
    open();
    go(LocalDate.of(2027, 2, 10));
    awaitNames("The pond");
  }

  @Test
  void theLeapDayHasTheNotesOfLeapYears() {
    files.today = LocalDate.of(2028, 2, 29);
    for (String day : List.of("2024-02-29", "2023-03-01", "2020-02-29", "2027-02-28")) {
      files.write("days/" + day + ".org", "#+title: " + day + "\nA day.\n");
    }
    open();
    awaitNames("2024", "2020");
    assertEquals(List.of("4 years ago", "8 years ago"), texts("under-note-place"));
  }

  // --- Folds -------------------------------------------------------------------

  private List<String> heads() {
    return fx(() -> page().under().heads().stream().map(Node::getAccessibleText).toList());
  }

  private ButtonBase head(int index) {
    return fx(() -> page().under().heads().get(index));
  }

  private boolean isExpanded(int index) {
    return fx(() -> (Boolean) head(index).queryAccessibleAttribute(AccessibleAttribute.EXPANDED));
  }

  private Set<String> kept() {
    return fx(() -> window.state().journal().under());
  }

  @Test
  void aListFoldsToItsHeadByThePointer() {
    writeAll();
    open();
    awaitNames("The pond", "Order the slates", "Gutters", "Feeder", "2026", "2024");
    assertEquals(
        List.of("Linked to this day, 4 lines, open", "On this day, 2 lines, open"), heads());
    HeadlessFx.click(scene, () -> head(0));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("2026", "2024"), names());
    assertEquals(List.of(), texts("under-note-kind"));
    assertEquals(List.of("4", "2"), texts("under-note-count"));
    assertEquals(
        List.of("Linked to this day, 4 lines, folded", "On this day, 2 lines, open"), heads());
    assertFalse(isExpanded(0));
    assertTrue(isExpanded(1));
    assertEquals(Set.of("linked"), kept());

    // Also when what is listed changes, and on another day.
    files.write("notes/birds.org", "#+title: Birds\nNothing.\n");
    HeadlessFx.run(session::refresh);
    HeadlessFx.waitUntil("less", () -> texts("under-note-count").equals(List.of("3", "2")));
    assertEquals(List.of("2026", "2024"), names());
    go(TODAY.minusYears(1).plusDays(364));
    go(TODAY);
    awaitNames("2026", "2024");
    HeadlessFx.click(scene, () -> head(0));
    awaitNames("The pond", "Order the slates", "Gutters", "2026", "2024");
    assertEquals(Set.of(), kept());
  }

  @Test
  void aListFoldsByTheKeysOfAPart() {
    writeAll();
    open();
    awaitNames("The pond", "Order the slates", "Gutters", "Feeder", "2026", "2024");
    HeadlessFx.run(() -> row("Feeder").requestFocus());
    HeadlessFx.type(KeyCode.TAB);
    ButtonBase head = head(1);
    assertTrue(fx(head::isFocused), "Tab goes to the head");
    for (KeyCode[] keys :
        List.of(
            new KeyCode[] {KeyCode.LEFT, KeyCode.RIGHT},
            new KeyCode[] {KeyCode.ENTER, KeyCode.ENTER},
            new KeyCode[] {KeyCode.SPACE, KeyCode.SPACE})) {
      HeadlessFx.type(keys[0]);
      HeadlessFx.awaitLayout(scene);
      assertEquals(Set.of("on-this-day"), kept(), "folded by " + keys[0]);
      assertFalse(names().contains("2026"));
      if (keys[0] == KeyCode.LEFT) {
        HeadlessFx.type(KeyCode.LEFT);
        assertEquals(Set.of("on-this-day"), kept(), "Left only folds");
      }
      HeadlessFx.type(keys[1]);
      HeadlessFx.awaitLayout(scene);
      assertEquals(Set.of(), kept(), "unfolded by " + keys[1]);
      assertTrue(names().contains("2026"));
      assertTrue(fx(head::isFocused), "the keyboard stays");
    }
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(fx(row("2026")::isFocused));
  }

  @Test
  void theNoteHasTheRoomOfListsThatAreFoldedAndTheyStaySo() {
    writeAll();
    files.write(
        "days/2027-02-03.org", "#+title: 2027-02-03\n" + "One line of the day.\n\n".repeat(30));
    open();
    HeadlessFx.run(() -> window.stage().setHeight(700));
    awaitUnder();
    awaitNames("The pond", "Order the slates", "Gutters", "Feeder", "2026", "2024");
    double before = fx(() -> page().pane().page().getHeight());
    HeadlessFx.click(scene, () -> head(0));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(scene, () -> head(1));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> page().pane().page().getHeight()) > before);
    assertRoomForTheNote();
    WindowState left = fx(() -> window.state());
    assertEquals(Set.of("linked", "on-this-day"), left.journal().under());
    HeadlessFx.run(window.stage()::hide);

    show(1000, left);
    HeadlessFx.run(() -> window.stage().setHeight(700));
    awaitUnder();
    HeadlessFx.waitUntil("heads", () -> heads().size() == 2);
    assertEquals(
        List.of("Linked to this day, 4 lines, folded", "On this day, 2 lines, folded"), heads());
    assertEquals(List.of(), names());
    HeadlessFx.awaitLayout(scene);
    assertRoomForTheNote();
  }

  /** Both heads are whole, and the note has its title and eight lines. */
  private void assertRoomForTheNote() {
    HeadlessFx.run(() -> {
      Node text = page().pane().page();
      Node lists = page().pane().lookup(".page-links-scroll");
      Bounds in = lists.localToScene(lists.getLayoutBounds());
      Bounds last = head(1).localToScene(head(1).getLayoutBounds());
      assertTrue(last.getMaxY() <= in.getMaxY() + 1, last + " in " + in);
      Bounds page = text.localToScene(text.getLayoutBounds());
      Node pencil = page().pane().lookup(".page-pencil");
      double title = pencil.localToScene(pencil.getLayoutBounds()).getMaxY() - page.getMinY();
      double lines = (page.getHeight() - title) / (1.5 * 17);
      assertTrue(lines >= 8, lines + " lines");
    });
  }

  @Test
  void manyLinesAreShownWhenTheyAreAskedFor() {
    writeMany();
    open();
    assertEquals(10, names().size());
    assertEquals(List.of("24"), texts("under-note-count"));
    ButtonBase all = fx(() -> page().under().stops().getLast());
    assertEquals("Show all (24)", fx(all::getText));
    assertEquals("Show all: Links, 24", fx(all::getAccessibleText));
    HeadlessFx.run(all::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("all", () -> names().size() == 24);
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> page().under().stops().get(10).isFocused()), "the keyboard goes on");

    // Another state of the files keeps them, and the keyboard.
    files.edit(house, "Whole.", "Dry.");
    files.refresh(session, house);
    awaitUnder();
    assertEquals(24, names().size());
    assertTrue(fx(() -> page().under().stops().get(10).isFocused()));

    change("[links]\nshown = 12\n");
    HeadlessFx.waitUntil("fewer", () -> names().size() == 12);
    assertEquals(List.of("12 more"), texts("page-links-more"));
  }

  private void writeMany() {
    files.write("days/2027-02-03.org", NOTE);
    files.write(
        "notes/log.org",
        IntStream.rangeClosed(1, 24)
            .mapToObj(i ->
                "* Reading "
                    + i
                    + "\nThe gauge of [[2027-02-03]] stood at "
                    + i
                    + " centimetres.\n")
            .collect(Collectors.joining("", "#+title: Log\n", "")));
  }

  // --- Where the rows lead ---------------------------------------------------

  /** From a row that led to another day. */
  private void back() {
    run(CommandId.PLACE_BACK);
    awaitFirst();
  }

  /** From a row that led to a page that is not of the Journal. */
  private void backToTab() {
    run(CommandId.SHOW_JOURNAL);
    awaitFirst();
  }

  private void awaitFirst() {
    awaitDay(TODAY);
    awaitNames("The pond", "Order the slates", "Gutters", "Feeder", "2026", "2024");
  }

  @Test
  void aRowLeadsToItsPlaceAndIsAStep() {
    writeAll();
    open();
    HeadlessFx.click(scene, () -> row("The pond").lookup(".under-note-name"));
    HeadlessFx.waitUntil(
        "note in the Wiki",
        () ->
            fx(() ->
                workbench.wikiView().getScene() != null
                    && workbench
                        .wikiView()
                        .pane()
                        .shownProperty()
                        .get()
                        .map(PageSubject::file)
                        .equals(Optional.of(pond))));
    backToTab();

    // An entry with a date is read on its day.
    HeadlessFx.run(row("Order the slates")::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    awaitDay(LocalDate.of(2027, 2, 5));
    HeadlessFx.waitUntil(
        "entry",
        () ->
            fx(() -> page().isEntryOpen() ? page().entry().map(EntryInfo::title).orElse("") : "")
                .equals("Order the slates"));
    assertFalse(fx(() -> page().under().isVisible()), "an entry has its own links");
    back();

    // One without is in its file.
    HeadlessFx.run(row("Gutters")::requestFocus);
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.waitUntil("outline", () -> workbench.outline().node().getScene() != null);
    backToTab();

    HeadlessFx.run(row("2026")::fire);
    awaitDay(LocalDate.of(2026, 2, 3));
    HeadlessFx.waitUntil("note", () -> shownFile().equals("2026-02-03.org"));
    back();
    run(CommandId.PLACE_FORWARD);
    awaitDay(LocalDate.of(2026, 2, 3));
  }

  // --- Back and Forward --------------------------------------------------------

  private boolean isEnabled(CommandId id) {
    return fx(() -> !window.commands().get(id).disabled().get());
  }

  private LocalDate day() {
    return fx(() -> page().day().orElseThrow().day());
  }

  private void goToDate(LocalDate day) {
    run(CommandId.GO_TO_DATE);
    HeadlessFx.run(() -> ((TextField) scene.getFocusOwner()).setText(day.toString()));
    HeadlessFx.type(KeyCode.ENTER);
    awaitDay(day);
  }

  private void place(CommandId id, LocalDate day) {
    run(id);
    awaitDay(day);
  }

  @Test
  void everyWayToADayIsAStep() {
    files.write("days/2027-02-03.org", NOTE + "Again on [[2027-02-20]].\n");
    open();
    assertFalse(isEnabled(CommandId.PLACE_BACK));
    assertFalse(isEnabled(CommandId.PLACE_FORWARD));
    assertEquals(
        "No page before this one",
        fx(() -> window.commands().get(CommandId.PLACE_BACK).disabledReason().orElse("")));

    HeadlessFx.click(
        scene,
        () ->
            EntryWindow.all(page().pane())
                .filter(node -> node.getStyleClass().contains("page-run"))
                .filter(node -> node instanceof Text text && text.getText().contains("2027-02-20"))
                .findFirst()
                .orElseThrow());
    LocalDate linked = LocalDate.of(2027, 2, 20);
    awaitDay(linked);
    LocalDate asked = LocalDate.of(2027, 5, 1);
    goToDate(asked);
    run(CommandId.GO_FORWARD);
    awaitDay(asked.plusWeeks(1));
    run(CommandId.GO_TODAY);
    awaitDay(TODAY);
    assertFalse(isEnabled(CommandId.PLACE_FORWARD));

    place(CommandId.PLACE_BACK, asked.plusWeeks(1));
    place(CommandId.PLACE_BACK, asked);
    place(CommandId.PLACE_BACK, linked);
    place(CommandId.PLACE_BACK, TODAY);
    assertFalse(isEnabled(CommandId.PLACE_BACK));
    place(CommandId.PLACE_FORWARD, linked);
    place(CommandId.PLACE_FORWARD, asked);

    // Another state of the files is no place, and what was ahead is still there.
    files.edit(house, "Whole.", "Dry.");
    files.refresh(session, house);
    awaitUnder();
    assertTrue(isEnabled(CommandId.PLACE_FORWARD));

    // To go elsewhere from here leaves what was ahead.
    LocalDate other = LocalDate.of(2027, 7, 14);
    goToDate(other);
    assertFalse(isEnabled(CommandId.PLACE_FORWARD));
    place(CommandId.PLACE_BACK, asked);
    place(CommandId.PLACE_FORWARD, other);
  }

  @Test
  void theNoteIsSavedBeforeBackLeavesIt() {
    Path note = files.write("days/2027-02-03.org", NOTE);
    open();
    goToDate(LocalDate.of(2027, 2, 20));
    goToDate(TODAY);
    HeadlessFx.run(() -> page().pane().focusPage());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("editor", () -> fx(() -> page().pane().isEditor()));
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().length());
      editor.requestFocus();
    });
    type("Thaw at noon.");
    run(CommandId.PLACE_BACK);
    awaitDay(LocalDate.of(2027, 2, 20));
    assertTrue(files.read(note).endsWith("Thaw at noon.\n"), "saved when the day is left");
    assertTrue(
        fx(() -> scene.getFocusOwner() != null && EntryWindow.isInSight(scene.getFocusOwner())),
        "the keyboard is somewhere");
    place(CommandId.PLACE_FORWARD, TODAY);
  }

  @Test
  void theyAreOfTheJournalAndTheWikiOnly() {
    files.write("days/2027-02-03.org", NOTE);
    open();
    goToDate(LocalDate.of(2027, 2, 20));
    run(CommandId.SHOW_AGENDA);
    HeadlessFx.waitUntil("elsewhere", () -> !isEnabled(CommandId.PLACE_BACK));
    assertEquals(
        "On the Journal and Wiki pages only",
        fx(() -> window.commands().get(CommandId.PLACE_BACK).disabledReason().orElse("")));
    run(CommandId.SHOW_JOURNAL);
    awaitDay(day());
    HeadlessFx.waitUntil("again", () -> isEnabled(CommandId.PLACE_BACK));
  }

  /** What another day says is read in the note of that day. */
  @Test
  void aRowOfAnotherDayLeadsToThatDay() {
    files.write("days/2027-02-03.org", NOTE);
    files.write(
        "days/2027-01-12.org", "#+title: 2027-01-12\nText.\n* Plans\nMore on [[2027-02-03]].\n");
    open();
    awaitNames("Plans");
    HeadlessFx.run(row("Plans")::fire);
    awaitDay(LocalDate.of(2027, 1, 12));
    HeadlessFx.waitUntil("note", () -> shownFile().equals("2027-01-12.org"));
    assertFalse(fx(() -> page().isEntryOpen()));
  }

  @Test
  void aNoteOfADayIsNamedInWords() {
    files.write("days/2027-02-03.org", NOTE);
    files.write("days/2027-01-12.org", "#+title: 2027-01-12\nMore on [[2027-02-03]].\n");
    open();
    awaitNames("Journal of 12 January");
  }

  /** The page of an entry has what links to it, as before, and the note its lists again after. */
  @Test
  void thePageOfAnEntryHasLinksToHere() {
    files.write("days/2027-02-03.org", NOTE);
    files.write(
        "house.org",
        "* TODO Clean\nSCHEDULED: <2027-02-03 Wed>\n:PROPERTIES:\n:CUSTOM_ID: c\n:END:\n");
    files.write(
        "notes/pond.org", "#+title: The pond\n[[file:../house.org::#c]] and [[2027-02-03]].\n");
    open();
    awaitNames("The pond");
    HeadlessFx.run(() ->
        page()
            .openEntry(
                page().day().orElseThrow().entries().stream()
                    .map(line -> line.entry())
                    .findFirst()
                    .orElseThrow()));
    HeadlessFx.waitUntil("links", () -> fx(() -> page().pane().links().size() == 1));
    assertFalse(fx(() -> page().under().isVisible()));
    HeadlessFx.run(() -> page().showNote());
    awaitNames("The pond");
    HeadlessFx.waitUntil("no others", () -> fx(() -> page().pane().links().isEmpty()));
  }

  // --- The keyboard, screen readers, images ------------------------------------

  @Test
  void theRowsHaveTheirNamesTheirKeysAndTheirContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    writeAll();
    open();
    audit("both lists", audit);
    go(LocalDate.of(2027, 2, 4));
    files.write("house.org", HOUSE.replace("2027-02-03", "2027-02-04"));
    files.refresh(session, house);
    awaitNames("Order the slates", "Gutters");
    audit("a day without a note", audit);
    AccessibilityBaseline.check("journal-under", audit);
  }

  private void audit(String name, AccessibilityAudit audit) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readNames(name, scene.getRoot());
      audit.readSizes(name, scene.getRoot());
    });
    audit.measure(name, scene, scene::getRoot);
    audit.walk(name, scene, scene::getRoot);
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "1000, FRENCH", "760, ENGLISH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    String end = "-" + width + "-" + language.name().substring(0, 2).toLowerCase(Locale.ROOT);
    writeAll();
    files.write(
        "notes/quarry.org",
        """
        #+title: The quarry behind the hill
        * Prices of the slates and of the ridge tiles, by the lot
        The letter that came with the samples was written by the foreman himself, who asks that \
        we answer [[2027-02-03]] point by point, before the end of the month if that can be done.
        * Next visit
        We go again on [[2027-02-10]], with the measures of the roof.
        """);
    open(width, "");
    Snapshots.save("journal-under-full" + end, scene);
    HeadlessFx.run(() -> page().under().setFolded(Set.of("linked", "on-this-day")));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-under-folded" + end, scene);
    HeadlessFx.run(() -> page().under().setFolded(Set.of()));
    HeadlessFx.awaitLayout(scene);
    go(LocalDate.of(2027, 2, 10));
    Snapshots.save("journal-under-no-note" + end, scene);
    go(TODAY);
    change("[ui.journal]\nlinked = [\"links\"]\non_this_day = false\n");
    awaitNames("The pond", "Prices of the slates and of the ridge tiles, by the lot");
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-under-links" + end, scene);
    writeMany();
    change("");
    files.refresh(session, files.root().resolve("notes/log.org"));
    HeadlessFx.waitUntil("many", () -> fx(() -> page().under().stops().size() > 12));
    awaitUnder();
    HeadlessFx.run(() -> page().under().stops().get(9).requestFocus());
    HeadlessFx.type(KeyCode.TAB);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-under-many" + end, scene);
  }
}
