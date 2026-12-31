package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.journal.JournalDay.EventLine;
import orgami.app.journal.JournalDay.Group;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PageSubject;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.platform.SystemEvent;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.app.views.DayView;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.store.WritePolicy;

/** The page of the tab Journal in the window (plan/UI.md §3, Journal). */
@ExtendWith(HeadlessFx.class)
class JournalPageTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      ** DONE Review of the drawings
      CLOSED: [2026-12-02 Wed 09:20] SCHEDULED: <2026-12-02 Wed 08:30-09:15>
      ** TODO Visit of the building site
      SCHEDULED: <2026-12-02 Wed 09:30-11:00>
      :PROPERTIES:
      :CUSTOM_ID: visit
      :END:
      The scaffold is up on the south side, and the first beams of the roof
      are there. See also [[*Choose the tiles][the tiles]].

      #+begin_quote
      The light comes from the lake in the morning, so
      the large window stays where it is.
      #+end_quote
      *** Observations
      The floor of the kitchen is /two centimetres/ too low.
      *** To check
      - [X] Way to the yard
      - [ ] Height of the rails
      - [ ] Drain behind the garage
      ** TODO Choose the tiles
      * Work
      ** TODO Call the carpenter
      SCHEDULED: <2026-12-02 Wed 14:00>
      ** Reading group
      <2026-12-02 Wed 18:30-20:00>
      ** TODO Compare the quotes of the painters
      SCHEDULED: <2026-12-02 Wed>
      ** TODO Send the statement of the account
      DEADLINE: <2026-12-04 Fri>
      ** TODO Water the plants of the hall
      SCHEDULED: <2026-11-30 Mon>
      ** TODO Order the wood
      SCHEDULED: <2026-12-03 Thu>
      """;

  private static final String NOTE =
      """
      #+title: 2026-12-02
      The ground was frozen this morning, and the birds were at the feeder before
      the sun was up.

      * Garden
      - [ ] Ask who lends a small digger
      * Evening
      Soup, and an early night.
      """;

  private static final String PLAN =
      """
      #+title: Plan of the lake room
      It depends on [[file:../house.org::#visit][the visit]].
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private SettableClock clock;
  private FakeSystemCalendar calendar;
  private Path house;
  private Path note;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    clock = new SettableClock("2026-12-02T09:40:00", ZoneOffset.UTC);
    files.clock = clock;
    calendar = new FakeSystemCalendar();
    house = files.write("house.org", HOUSE);
    note = files.write("days/2026-12-02.org", NOTE);
    files.write("notes/plan.org", PLAN);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String before, String notes) {
    files.preferences(
        before
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + notes
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
  }

  private void open(double width, double height) {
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
              calendar,
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void open() {
    preferences("", "");
    open(1000, 760);
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private void awaitPage() {
    HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("page", () -> page().isReady());
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .forEach(letter ->
                Event.fireEvent(
                    scene.getFocusOwner(),
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        Character.toString(letter),
                        Character.toString(letter),
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
    HeadlessFx.awaitLayout(scene);
  }

  private JournalDay lines() {
    return fx(() -> page().day().orElseThrow());
  }

  /** The lines of a part, none if the day does not have it. */
  private List<EntryLine> of(NamedPart part) {
    return lines().part(part).map(Group::entries).orElse(List.of());
  }

  private static List<String> titles(List<EntryLine> lines) {
    return lines.stream().map(line -> line.row().plainTitle()).toList();
  }

  /** The line of a title, by what is drawn of it. */
  private Node line(String title) {
    return page().lookupAll(".journal-row").stream()
        .filter(node ->
            node.lookupAll(".journal-row-title").stream()
                .anyMatch(text -> ((Text) text).getText().equals(title)))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no line " + title));
  }

  /** Selects a line, which leaves the page as it is. */
  private void select(String title) {
    // A second click at the same place would be a double click.
    HeadlessFx.click(scene, () -> page().lookup(".day-column-number"));
    HeadlessFx.click(scene, () -> line(title).lookup(".journal-row-title"));
    HeadlessFx.waitUntil("selected", () -> title.equals(chosen()));
    // The click has opened it in its place too: JournalLineTest is about that.
    HeadlessFx.run(() -> page().closeLine());
    awaitPage();
  }

  /** Selects a line and opens the page of its entry in the place of the note. */
  private void openLine(String title) {
    select(title);
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("open", () -> title.equals(shown()));
    awaitPage();
  }

  /** The title of the selected entry; empty for none. */
  private String chosen() {
    return fx(() -> page().entry().map(EntryInfo::title).orElse(""));
  }

  /** The title of the entry of the page; the name of the file for a file. */
  private String shown() {
    return fx(() ->
        page()
            .pane()
            .shownProperty()
            .get()
            .map(subject ->
                switch (subject) {
                  case PageSubject.OfEntry(EntryInfo entry) -> entry.title();
                  case PageSubject.OfFile(Path path) -> path.getFileName().toString();
                })
            .orElse(""));
  }

  private String text(String type) {
    return fx(() -> {
      Node node = scene.lookup(type);
      return node instanceof Label label && EntryWindow.isInSight(label) ? label.getText() : "";
    });
  }

  private boolean isThere(String type) {
    Node node = scene.lookup(type);
    return node != null && EntryWindow.isInSight(node);
  }

  private Node box(String text) {
    return page().pane().lookupAll(".page-box").stream()
        .filter(node -> node.getAccessibleText().startsWith(text))
        .findFirst()
        .orElseThrow();
  }

  /** False too while the page is read again after a write: for a moment it has no box at all. */
  private boolean isChecked(String text) {
    return fx(() ->
        page().pane().lookupAll(".page-box").stream()
            .map(Node::getAccessibleText)
            .anyMatch(name -> name.startsWith(text) && name.contains(", checked")));
  }

  private boolean hasFocus(Node node) {
    return fx(() -> {
      for (Node one = scene.getFocusOwner(); one != null; one = one.getParent()) {
        if (one == node) {
          return true;
        }
      }
      return false;
    });
  }

  private boolean isEditing() {
    return fx(() ->
        page().pane().isEditor()
            && workbench.notes().isOpen()
            && workbench.notes().node().getScene() != null);
  }

  /** Takes another layout; the parts of the old one are in the window until the session has it. */
  private void layout(CommandId id, Layout layout) {
    run(id);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == layout);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitEditor() {
    HeadlessFx.waitUntil("editor", this::isEditing);
    HeadlessFx.waitUntil(
        "keyboard", () -> fx(() -> workbench.notes().editor().focusedProperty().get()));
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitText(Path file, String text) {
    HeadlessFx.waitUntil("written", () -> files.read(file).contains(text));
    awaitPage();
  }

  // --- Preferences -------------------------------------------------------------------

  /** Writes other preferences while the window is open. */
  private void change(String before) {
    preferences(before, "");
    var old = session.stateProperty().get().preferences();
    session.refresh();
    TestWorkspace.await(session, now -> !now.preferences().equals(old));
    awaitPage();
  }

  /** The titles and the headings of the column, in its order. */
  private List<String> column() {
    return fx(() ->
        Stream.of(".journal-row-title", ".day-column-title")
            .flatMap(style -> page().lookupAll(style).stream())
            .filter(EntryWindow::isInSight)
            .sorted(
                Comparator.comparingDouble(
                    node -> node.localToScene(node.getLayoutBounds()).getMinY()))
            .map(node -> node instanceof Text text ? text.getText() : ((Label) node).getText())
            .toList());
  }

  private static final List<String> SCHEDULE =
      List.of(
          "Schedule",
          "Review of the drawings",
          "Visit of the building site",
          "Call the carpenter",
          "Reading group");

  /** {@code ui.journal.parts}: which parts the column of the day has, and in which order. */
  @Test
  void theDayHasThePartsOfThePreferences() {
    open();
    List<String> all =
        Stream.of(
                SCHEDULE,
                List.of("To do", "Compare the quotes of the painters"),
                List.of("Late", "Water the plants of the hall"),
                List.of("Deadlines ahead", "Send the statement of the account"),
                // Folded at first.
                List.of("Done"))
            .flatMap(List::stream)
            .toList();
    assertEquals(all, column());

    // Those of the version before, which give the lines of the others back.
    List<String> todo =
        List.of(
            "To do",
            "Compare the quotes of the painters",
            "Send the statement of the account",
            "Water the plants of the hall");
    change("[ui.journal]\nparts = [\"to-do\", \"schedule\"]\n");
    HeadlessFx.waitUntil("other way round", () -> column().getFirst().equals("To do"));
    assertEquals(
        Stream.concat(todo.stream().sorted(), SCHEDULE.stream().sorted()).toList(),
        Stream.concat(
                column().subList(0, todo.size()).stream().sorted(),
                column().subList(todo.size(), column().size()).stream().sorted())
            .toList());
    // The keyboard goes through them in the order that is seen.
    assertEquals("Reading group", lines().entries().getLast().row().plainTitle());
    Snapshots.save("journal-to-do-first", scene);

    change("[ui.journal]\nparts = [\"schedule\"]\n");
    HeadlessFx.waitUntil("schedule", () -> column().equals(SCHEDULE));
    change("[ui.journal]\nparts = [\"to-do\"]\n");
    HeadlessFx.waitUntil("to do", () -> column().getFirst().equals("To do"));
    assertEquals(Optional.empty(), lines().part(NamedPart.SCHEDULE));
    HeadlessFx.run(() -> page().days().requestFocus());
    goTo(TODAY.plusDays(4));
    assertEquals(messages.text("journal.nothing"), nothing());

    change("");
    HeadlessFx.waitUntil("all", () -> lines().journal().listed().size() == 8);
    assertEquals(messages.text("journal.nothing"), nothing());
    assertEquals(List.of(), column(), "no part without lines");
  }

  private String nothing() {
    return fx(() ->
        page().lookupAll(".label").stream()
            .map(node -> ((Label) node).getText())
            .filter(text ->
                text != null && text.startsWith(messages.text("journal.nothing").substring(0, 7)))
            .findFirst()
            .orElse(""));
  }

  private String place(String title) {
    return lines().entries().stream()
        .filter(line -> line.row().plainTitle().equals(title))
        .findFirst()
        .orElseThrow()
        .place();
  }

  /** {@code agenda.under_way_minutes}: 14:00 has no end, and it is 14:10. */
  @ParameterizedTest
  @CsvSource({"11, true", "10, false", "1, false", "1440, true"})
  void anEntryWithoutEndIsUnderWayAsLongAsThePreferencesSay(int minutes, boolean underWay) {
    clock.set("2026-12-02T14:10:00");
    preferences("agenda.under_way_minutes = " + minutes + "\n", "");
    open(1000, 700);
    assertEquals(
        underWay, fx(() -> line("Call the carpenter").getAccessibleText()).contains("under way"));
  }

  /** {@code ui.journal.line_detail}: what is written under a title. */
  @Test
  void aLineSaysUnderItsTitleWhatThePreferencesWant() {
    open();
    String visit = "Visit of the building site";
    assertEquals("House by the lake", place(visit));
    double height = heightOf(visit);

    change("[ui.journal]\nline_detail = \"category\"\n");
    HeadlessFx.waitUntil("category", () -> place(visit).equals("house"));
    assertTrue(isWritten("house"));
    assertEquals(height, heightOf(visit), 0.5);

    change("[ui.journal]\nline_detail = \"none\"\n");
    HeadlessFx.waitUntil("nothing", () -> place(visit).isEmpty());
    assertFalse(isWritten("house"));
    assertTrue(heightOf(visit) < height, "without the line");
    Snapshots.save("journal-without-places", scene);
  }

  private double heightOf(String title) {
    HeadlessFx.awaitLayout(scene);
    return fx(() -> line(title).getLayoutBounds().getHeight());
  }

  /** Whether a line of the column has this text. */
  private boolean isWritten(String text) {
    HeadlessFx.awaitLayout(scene);
    return fx(() ->
        page().lookupAll(".journal-row").stream()
            .flatMap(row -> NoteWindow.all(row))
            .anyMatch(node ->
                node instanceof Text one && one.getText().equals(text)
                    || node instanceof Label label && text.equals(label.getText())));
  }

  /** {@code ui.page.links_here} and {@code links.shown}. */
  @Test
  void thePageSaysWhatLinksToItAsThePreferencesWant() {
    files.write("notes/other.org", "* One\n[[file:../house.org::#visit]]\n");
    open();
    openLine("Visit of the building site");
    HeadlessFx.waitUntil("links", () -> links().size() == 2);

    change("[links]\nshown = 1\n");
    HeadlessFx.waitUntil("one", () -> links().size() == 1);
    assertTrue(isThere(".page-links-more"));
    change("[ui.page]\nlinks_here = false\n");
    HeadlessFx.waitUntil("none", () -> !isThere(".page-links"));
    change("");
    HeadlessFx.waitUntil("again", () -> links().size() == 2);
  }

  private List<Node> links() {
    return fx(() ->
        page().pane().lookup(".page-links-rows") instanceof Parent rows
                && EntryWindow.isInSight(rows)
            ? rows.getChildrenUnmodifiable().stream()
                .filter(node -> !node.getStyleClass().contains("page-links-more"))
                .toList()
            : List.of());
  }

  /** {@code ui.page.text_width}, for the page and what links to it. */
  @Test
  void theTextOfAPageIsAsWideAsThePreferencesSay() {
    files.write("notes/other.org", "* One\n[[file:../house.org::#visit]]\n");
    open();
    openLine("Visit of the building site");
    HeadlessFx.waitUntil("links", () -> links().size() == 2);
    double[] whole = {left(".page-name"), left(".page-links-title")};
    change("[ui.page]\ntext_width = 24\n");
    HeadlessFx.waitUntil("narrower", () -> left(".page-name") > whole[0] + 20);
    HeadlessFx.awaitLayout(scene);
    assertEquals(left(".page-name") - whole[0], left(".page-links-title") - whole[1], 1);
    Snapshots.save("journal-page-text-width", scene);
    change("");
    HeadlessFx.waitUntil("as before", () -> Math.abs(left(".page-name") - whole[0]) < 1);
  }

  private double left(String type) {
    return fx(() -> {
      Node node = page().pane().lookup(type);
      return node.localToScene(node.getLayoutBounds()).getMinX();
    });
  }

  /** {@code ui.page.sections}: as the file says, the first time; then as the user leaves them. */
  @Test
  void theSectionsOfAPageAreFoldedAsTheFileSaysIfThePreferencesWantIt() {
    house = files.write("house.org", "#+STARTUP: fold\n" + HOUSE);
    open();
    String visit = "Visit of the building site";
    openLine(visit);
    assertTrue(isRead("The floor of the kitchen is two centimetres too low."));

    change("[ui.page]\nsections = \"startup\"\n");
    HeadlessFx.waitUntil("folded", () -> fx(() -> page().pane().lookupAll(".page-box").isEmpty()));
    assertFalse(isRead("The floor of the kitchen is two centimetres too low."));
    assertTrue(isRead("Observations"));
    Snapshots.save("journal-page-folded", scene);
    // What the user opens stays open.
    HeadlessFx.click(scene, () -> page().pane().lookup(".page-triangle"));
    awaitPage();
    assertTrue(isRead("The floor of the kitchen is two centimetres too low."));
    openLine("Call the carpenter");
    openLine(visit);
    assertTrue(isRead("The floor of the kitchen is two centimetres too low."));

    change("");
    HeadlessFx.waitUntil("open", () -> fx(() -> page().pane().lookupAll(".page-box").size() == 3));
  }

  /** Whether a row of the page has this text and is in sight. */
  private boolean isRead(String text) {
    HeadlessFx.awaitLayout(scene);
    return fx(() ->
        page().pane().lookupAll(".page-flow").stream()
            .filter(EntryWindow::isInSight)
            .map(flow ->
                NoteWindow.all(flow)
                    .filter(Text.class::isInstance)
                    .map(node -> ((Text) node).getText())
                    .collect(Collectors.joining()))
            .anyMatch(text::equals));
  }

  // --- The day -----------------------------------------------------------------------

  @Test
  void theLinesAreThoseOfTheListOfTheDay() {
    open();
    assertEquals(
        List.of(
            "Review of the drawings",
            "Visit of the building site",
            "Call the carpenter",
            "Reading group"),
        titles(of(NamedPart.SCHEDULE)));
    assertEquals(
        List.of(
            "Compare the quotes of the painters",
            "Send the statement of the account",
            "Water the plants of the hall"),
        Stream.of(NamedPart.TO_DO, NamedPart.DEADLINES, NamedPart.LATE)
            .flatMap(part -> titles(of(part)).stream())
            .toList());
    for (LocalDate day : List.of(TODAY, TODAY.plusDays(1), TODAY.plusDays(2), TODAY.minusDays(2))) {
      HeadlessFx.run(() -> page().days().requestFocus());
      goTo(day);
      AgendaListView list = workbench.list().list();
      HeadlessFx.run(() ->
          workbench.list().show(DayView.request(day, Filter.NONE, session.stateProperty().get())));
      HeadlessFx.waitUntil(
          "list", () -> list.statusProperty().get() == AgendaListView.Status.READY);
      List<String> expected =
          fx(() ->
              list.listProperty().get().items().stream()
                  .filter(EntryRow.class::isInstance)
                  .map(row -> ((EntryRow) row).plainTitle())
                  .sorted()
                  .toList());
      // What was done is said again in a part of its own.
      List<EntryLine> planned =
          lines().entries().stream().filter(line -> line.part() != NamedPart.DONE).toList();
      assertEquals(expected, titles(planned).stream().sorted().toList(), day.toString());
    }
  }

  private void goTo(LocalDate day) {
    int steps = (int) (day.toEpochDay() - lines().day().toEpochDay());
    for (int i = 0; i < Math.abs(steps); i++) {
      type(steps < 0 ? KeyCode.LEFT : KeyCode.RIGHT);
      awaitPage();
    }
    assertEquals(day, lines().day());
  }

  @Test
  void theWeekGoesByDaysAndByWeeks() {
    open();
    assertEquals("2", text(".day-column-number"));
    assertEquals("Wednesday", text(".day-column-weekday"));
    assertEquals("December 2026", text(".day-column-month"));
    assertFalse(fx(() -> isThere(".page-title")), "the page has its own heading");
    List<Node> days = fx(() -> List.copyOf(page().lookupAll(".week-day")));
    assertEquals(7, days.size());

    HeadlessFx.click(days.get(4));
    awaitPage();
    assertEquals("4", text(".day-column-number"));
    assertTrue(hasFocus(page().days()));
    type(KeyCode.LEFT);
    awaitPage();
    assertEquals("3", text(".day-column-number"));
    assertEquals(List.of("Order the wood"), titles(of(NamedPart.TO_DO)).subList(0, 1));

    run(CommandId.GO_FORWARD);
    awaitPage();
    assertEquals("10", text(".day-column-number"));
    run(CommandId.GO_BACK);
    run(CommandId.GO_BACK);
    awaitPage();
    assertEquals("26", text(".day-column-number"));
    assertEquals("November 2026", text(".day-column-month"));
    run(CommandId.GO_TODAY);
    awaitPage();
    assertEquals("2", text(".day-column-number"));
    type(KeyCode.PAGE_DOWN);
    awaitPage();
    assertEquals("9", text(".day-column-number"));
    type(KeyCode.HOME);
    awaitPage();
    assertEquals("2", text(".day-column-number"));
  }

  @Test
  void theWeekStartsAsThePreferencesSay() {
    preferences("agenda.week_start = \"sunday\"\n", "");
    open(1000, 700);
    assertTrue(
        fx(() -> page().lookupAll(".week-day").iterator().next().getAccessibleText())
            .startsWith("Sunday 29 November"));
  }

  /** No mix of long and short names, and what is said does not depend on the width. */
  @ParameterizedTest
  @EnumSource
  void theDaysOfTheWeekGiveWayTogether(Typeface font) {
    messages = Messages.load(Language.FRENCH);
    preferences(font.in("[ui]\nfont_scale = 1.3\n"), "");
    open(1000, 700);
    List<String> spoken = days(Node::getAccessibleText);
    assertTrue(spoken.getFirst().startsWith("Lundi 30 novembre 2026"), spoken.getFirst());
    int before = Integer.MAX_VALUE;
    for (double width = 1000; width >= 640; width -= 40) {
      double wanted = width;
      HeadlessFx.run(() -> window.stage().setWidth(wanted));
      HeadlessFx.waitUntil("width", () -> scene.getWidth() == wanted);
      HeadlessFx.awaitLayout(scene);
      List<String> shown = days(day -> ((Label) day.lookup(".week-day-name")).getText());
      List<Integer> letters =
          shown.stream().map(name -> name.replaceAll("[ 0-9]", "").length()).distinct().toList();
      assertEquals(1, letters.size(), shown + " at " + width);
      assertTrue(letters.getFirst() <= before, shown + " at " + width);
      before = letters.getFirst();
      assertEquals("", cutDays(), "at " + width);
      assertEquals(spoken, days(Node::getAccessibleText));
    }
    assertTrue(before < 3, "the least width has no room for the names");
  }

  private List<String> days(Function<Node, String> what) {
    return fx(() -> page().lookupAll(".week-day").stream().map(what).toList());
  }

  private String cutDays() {
    return fx(() ->
        page().lookupAll(".week-day-name").stream()
            .map(Label.class::cast)
            .filter(label -> label.getWidth() < label.prefWidth(-1) - 0.5)
            .map(Label::getText)
            .collect(Collectors.joining(", ")));
  }

  @Test
  void theLineOfNowStandsBetweenWhatHasBegunAndTheRest() {
    open();
    assertEquals(
        List.of(
            "Review of the drawings", "Visit of the building site", "9:40", "Call the carpenter"),
        aroundNow().subList(0, 4));
    assertTrue(
        fx(() -> line("Visit of the building site").getAccessibleText()).contains("under way"));
    clock.set("2026-12-02T14:10:00");
    // What the end of a minute does.
    HeadlessFx.run(() -> page().showNow());
    HeadlessFx.awaitLayout(scene);
    assertEquals("14:10", aroundNow().get(3));
    assertFalse(
        fx(() -> line("Visit of the building site").getAccessibleText()).contains("under way"));
    assertTrue(fx(() -> line("Call the carpenter").getAccessibleText()).contains("under way"));
    HeadlessFx.run(() -> page().days().requestFocus());
    type(KeyCode.RIGHT);
    awaitPage();
    assertFalse(aroundNow().contains("14:10"), "another day has no such line");
  }

  /** The lines of the day are the same before and after. */
  @Test
  void theDayFollowsAChangeOfHowDatesAreShown() {
    open();
    assertTrue(aroundNow().contains("9:40"));
    assertTrue(says("2 December 2026"), "the date of the day");
    files.preferences(
        "[dates]\nclock = \"12h\"\nformat = \"numeric\"\n" + files.read(files.preferencesFile()));
    session.refresh();
    HeadlessFx.waitUntil("the lines", () -> says("02/12/2026 2:00 PM"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(aroundNow().contains("9:40 AM"), "the time of the line of now");
    assertFalse(aroundNow().contains("9:40"));
    assertFalse(says("2 December 2026"), "a date in words");
  }

  private boolean says(String text) {
    return fx(() ->
        page().lookupAll("*").stream()
            .map(Node::getAccessibleText)
            .anyMatch(said -> said != null && said.contains(text)));
  }

  @Test
  void onlyAnOpenTaskThatIsUnderWayHasADotInItsRing() {
    files.write(
        "more.org",
        """
        * DONE Paint the door
        SCHEDULED: <2026-12-02 Wed 09:00-10:00>
        * Market
        <2026-12-02 Wed 09:00-12:00>
        """);
    open();
    assertEquals(List.of("Visit of the building site"), marked());
    clock.set("2026-12-02T14:10:00");
    HeadlessFx.run(() -> page().showNow());
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("Call the carpenter"), marked());
  }

  private List<String> marked() {
    return fx(() ->
        page().lookupAll(".journal-row").stream()
            .filter(row -> row.lookup(".day-mark-now") != null)
            .map(row -> ((Text) row.lookup(".journal-row-title")).getText())
            .toList());
  }

  /** What the drawing has: a link by a name, the notes that link here, and what is under way. */
  @ParameterizedTest
  @CsvSource({"ENGLISH, Journal of 12 January", "FRENCH, Journal du 12 janvier"})
  void whatLinksToTheNoteOfTheDayIsNamedInWords(Language language, String name) {
    messages = Messages.load(language);
    files.write(
        "days/2026-12-02.org", NOTE.replace("the sun was up.", "[[Plan of the lake room]]."));
    files.write("days/2026-01-12.org", "#+title: 2026-01-12\nMore on [[file:2026-12-02.org]].\n");
    files.write("notes/plan.org", PLAN + "And [[file:../days/2026-12-02.org][the day]].\n");
    open();
    HeadlessFx.waitUntil("links", () -> page().under().stops().size() >= 2);
    HeadlessFx.awaitLayout(scene);
    List<String> names =
        fx(() ->
            page().under().lookupAll(".under-note-name").stream()
                .map(node -> ((Label) node).getText())
                .toList());
    assertTrue(names.contains(name), () -> "" + names);
    Snapshots.save("journal-names-" + language.name().toLowerCase(Locale.ROOT), scene);
  }

  /** The titles of the lines from the top, and the time of the line of now. */
  private List<String> aroundNow() {
    return fx(() -> {
      List<String> found = new ArrayList<>();
      for (Node node : page().lookup(".journal-rows").lookupAll("*")) {
        if (node.getStyleClass().contains("journal-row-title")) {
          found.add(((Text) node).getText());
        } else if (node.getStyleClass().contains("day-now-time")) {
          found.add(((Label) node).getText());
        }
      }
      return found;
    });
  }

  @Test
  void anEventOfTheSystemIsShownAndIsNoEntry() {
    calendar.with(
        SystemEvent.timed(
            "Zqx train",
            LocalDateTime.parse("2026-12-02T12:10"),
            LocalDateTime.parse("2026-12-02T13:00"),
            "Travel",
            Optional.empty(),
            Optional.empty()));
    preferences("calendar.system_events = true\n", "");
    open(1000, 700);
    HeadlessFx.waitUntil(
        "event",
        () ->
            lines().part(NamedPart.SCHEDULE).orElseThrow().lines().stream()
                .anyMatch(EventLine.class::isInstance));
    awaitPage();
    assertTrue(lines().part(NamedPart.SCHEDULE).orElseThrow().lines().get(2) instanceof EventLine);
    // One of them is done, and there twice.
    assertEquals(8, lines().entries().size());
    assertEquals(1, fx(() -> page().lookupAll(".day-event").size()));
    Snapshots.save("journal-event", scene);
  }

  // --- The lines and the page ----------------------------------------------------------

  /** The note stays while lines are selected; Enter puts the page of one in its place. */
  @Test
  void theNoteOfTheDayGivesWayToALineThatIsOpened() {
    open();
    String visit = "Visit of the building site";
    assertEquals("2026-12-02.org", shown());
    assertEquals("2026-12-02.org", text(".status-file"));
    assertEquals("Saved", text(".status-text"));
    select(visit);
    assertEquals("2026-12-02.org", shown());
    assertEquals("2026-12-02.org", text(".status-file"));
    assertFalse(isThere(".journal-back"));
    assertEquals(
        List.of(visit),
        fx(() ->
            workbench.selectedEntriesProperty().get().stream().map(EntryInfo::title).toList()));

    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("open", () -> visit.equals(shown()));
    awaitPage();
    assertEquals("house.org", text(".status-file"));
    assertTrue(isThere(".journal-back"));
    assertTrue(hasFocus(page().pane().page()));
    assertEquals(
        List.of("Journal", "House by the lake"),
        fx(() ->
            page().pane().page().whereProperty().get().stream().map(one -> one.text()).toList()));

    // While it is open, the page is that of the line that is selected.
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.DOWN);
    HeadlessFx.waitUntil("next", () -> "Call the carpenter".equals(shown()));
    type(KeyCode.UP, KeyCode.UP);
    HeadlessFx.waitUntil("first", () -> "Review of the drawings".equals(shown()));
    type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("note", () -> "2026-12-02.org".equals(shown()));
    assertEquals("Review of the drawings", chosen(), "its line stays selected");
    assertFalse(isThere(".journal-back"));
    type(KeyCode.ESCAPE);
    assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"escape", "button", "step"})
  void theNoteComesBackFromThePageOfALine(String way) {
    open();
    String visit = "Visit of the building site";
    HeadlessFx.run(() -> page().openEntry(entry(visit)));
    HeadlessFx.waitUntil("open", () -> visit.equals(shown()));
    awaitPage();
    assertEquals(visit, chosen());
    switch (way) {
      case "escape" -> type(KeyCode.ESCAPE);
      case "button" -> HeadlessFx.click(scene, () -> page().lookup(".journal-back"));
      default ->
          HeadlessFx.run(
              () -> page().pane().page().whereProperty().get().getFirst().action().run());
    }
    HeadlessFx.waitUntil("note", () -> "2026-12-02.org".equals(shown()));
    awaitPage();
    assertTrue(hasFocus(page().lookup(".journal-rows")));
    assertEquals(visit, chosen());
  }

  private EntryInfo entry(String title) {
    return lines().entries().stream()
        .map(EntryLine::entry)
        .filter(one -> one.title().equals(title))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void theStepsAboveThePageLeadThere() {
    open();
    openLine("Visit of the building site");
    HeadlessFx.run(() -> page().pane().page().whereProperty().get().getFirst().action().run());
    HeadlessFx.waitUntil("note", () -> "2026-12-02.org".equals(shown()));
    openLine("Visit of the building site");
    HeadlessFx.run(() -> page().pane().page().whereProperty().get().getLast().action().run());
    HeadlessFx.waitUntil("outline", () -> workbench.outline().node().getScene() != null);
    HeadlessFx.waitUntil(
        "heading above",
        () ->
            workbench.selectedEntriesProperty().get().stream()
                .anyMatch(entry -> entry.title().equals("House by the lake")));
  }

  @Test
  void whatLinksToALineIsUnderItsPage() {
    open();
    openLine("Visit of the building site");
    HeadlessFx.waitUntil("links", () -> !page().pane().links().isEmpty());
    HeadlessFx.awaitLayout(scene);
    Hyperlink link = fx(() -> page().pane().links().getFirst());
    assertEquals("Plan of the lake room", fx(link::getText));
    HeadlessFx.run(link::fire);
    HeadlessFx.waitUntil("file", () -> "plan.org".equals(text(".status-file")));
  }

  @Test
  void aLinkOfThePageIsFollowedToBeRead() {
    open();
    openLine("Visit of the building site");
    HeadlessFx.click(
        scene,
        () ->
            page().pane().lookupAll(".page-run").stream()
                .filter(node -> node instanceof Text text && text.getText().contains("tiles"))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil(
        "entry",
        () ->
            workbench.outline().node().getScene() != null
                && workbench.selectedEntriesProperty().get().stream()
                    .anyMatch(entry -> entry.title().equals("Choose the tiles")));
    assertFalse(fx(() -> workbench.notes().isOpen()));
  }

  @Test
  void aDayWithoutANoteOffersIt() {
    open();
    HeadlessFx.run(() -> page().days().requestFocus());
    type(KeyCode.RIGHT);
    awaitPage();
    assertEquals("", text(".status-file"));
    HeadlessFx.waitUntil("draft", () -> page().pane().isDraft());
    Path created = files.root().resolve("days/2026-12-03.org");
    assertFalse(created.toFile().exists());
    HeadlessFx.run(page().pane()::focusPage);
    write("Rain");
    awaitEditor();
    HeadlessFx.waitUntil("created", () -> created.toFile().exists());
    awaitText(created, "Rain");
    assertEquals("2026-12-03.org", text(".status-file"));
  }

  @Test
  void withoutNotesOfDaysThePaneWaitsForALine() {
    preferences("", "mode = \"off\"\n");
    open(1000, 700);
    assertEquals("", shown());
    assertEquals("", text(".status-file"));
    openLine("Call the carpenter");
    assertEquals("house.org", text(".status-file"));
  }

  // --- Changes -----------------------------------------------------------------------------

  /** The file is as it was, and the window has read it: what is asked then is of what is there. */
  private void awaitUndone(String before) {
    HeadlessFx.waitUntil("undone", () -> files.read(house).equals(before));
    TestWorkspace.await(
        session,
        state ->
            state.content().outline(house).stream()
                .anyMatch(one -> one.file().document().text().equals(before)));
    awaitPage();
  }

  @Test
  void aBoxOfToDoDoesWhatMarkDoneDoes() {
    open();
    String before = files.read(house);
    HeadlessFx.click(
        scene, () -> line("Compare the quotes of the painters").lookup(".day-mark-box"));
    awaitText(house, "DONE Compare the quotes");
    String boxed = files.read(house);
    run(CommandId.UNDO);
    awaitUndone(before);

    openLine("Compare the quotes of the painters");
    run(CommandId.MARK_DONE);
    awaitText(house, "DONE Compare the quotes");
    assertEquals(files.read(house), boxed);
    assertEquals("Compare the quotes of the painters", shown(), "its page stays");
    run(CommandId.UNDO);
    awaitUndone(before);

    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.SPACE);
    awaitText(house, "DONE Compare the quotes");
    assertEquals(files.read(house), boxed);
  }

  @Test
  void aBoxOfThePageChangesTheBytesThatTheEditorChanges() {
    open();
    String before = files.read(house);
    openLine("Visit of the building site");
    HeadlessFx.click(scene, () -> box("Height of the rails"));
    awaitText(house, "- [X] Height of the rails");
    HeadlessFx.waitUntil("checked", () -> isChecked("Height of the rails"));
    String clicked = files.read(house);
    assertEquals(before.replace("[ ] Height", "[X] Height"), clicked);
    run(CommandId.UNDO);
    awaitUndone(before);

    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().indexOf("Height of"));
    });
    run(CommandId.TOGGLE_CHECKBOX);
    type(KeyCode.ESCAPE);
    awaitText(house, "- [X] Height of the rails");
    assertEquals(clicked, files.read(house));
    HeadlessFx.waitUntil("page", () -> !isEditing());
  }

  /** The note is a file: its boxes are in an entry of it, or before the first one. */
  @Test
  void aBoxBeforeTheFirstHeadlineIsCheckedToo() {
    files.write("days/2026-12-02.org", "- [ ] Bread\n- [ ] Milk\n* Later\n");
    open();
    HeadlessFx.click(scene, () -> box("Milk"));
    awaitText(note, "- [X] Milk");
    assertEquals("- [ ] Bread\n- [X] Milk\n* Later\n", files.read(note));
    HeadlessFx.waitUntil("checked", () -> isChecked("Milk"));
  }

  @Test
  void aRefusedWriteLeavesThePageAsTheFileIs() {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    preferences("", "");
    open(1000, 900);
    openLine("Visit of the building site");
    Map<Path, String> before = files.disk();
    HeadlessFx.click(scene, () -> box("Height of the rails"));
    HeadlessFx.waitUntil("banner", () -> !window.banners().banners().isEmpty());
    awaitPage();
    assertEquals(HOUSE, files.read(house));
    assertEquals(before.get(house), files.disk().get(house));
    assertFalse(isChecked("Height of the rails"));
    HeadlessFx.click(
        scene, () -> line("Compare the quotes of the painters").lookup(".day-mark-box"));
    HeadlessFx.waitUntil("second banner", () -> window.banners().banners().size() == 2);
    awaitPage();
    assertEquals(HOUSE, files.read(house));
    assertTrue(of(NamedPart.TO_DO).stream().noneMatch(line -> line.row().done()));
  }

  // --- The editor in the pane ------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(
      value = KeyCode.class,
      names = {"ENTER", "E"})
  void theEditorTakesThePlaceOfThePageAndGivesItBack(KeyCode key) {
    open();
    openLine("Call the carpenter");
    if (key == KeyCode.ENTER) {
      type(key);
    } else {
      HeadlessFx.click(scene, () -> page().pane().lookup(".page-pencil"));
    }
    awaitEditor();
    assertTrue(fx(() -> page().getScene() != null), "the week and the lines stay");
    assertEquals("house.org", text(".status-file"));
    write("About the stairs.");
    assertEquals("Modified", text(".status-text"));
    type(KeyCode.ESCAPE);
    awaitText(house, "About the stairs.");
    HeadlessFx.waitUntil("page", () -> !isEditing());
    awaitPage();
    assertEquals("Call the carpenter", shown());
    assertEquals("Saved", text(".status-text"));
    HeadlessFx.waitUntil("keyboard", () -> hasFocus(page().pane().page()));
    HeadlessFx.waitUntil(
        "text",
        () ->
            page().pane().lookupAll(".page-run").stream()
                .anyMatch(node ->
                    node instanceof Text text && text.getText().contains("About the stairs.")));
  }

  @Test
  void whatIsTypedIsSavedBeforeAnotherLineIsShown() {
    open();
    openLine("Call the carpenter");
    type(KeyCode.ENTER);
    awaitEditor();
    write("About the stairs.");
    HeadlessFx.click(scene, () -> line("Reading group").lookup(".journal-row-title"));
    awaitText(house, "About the stairs.");
    HeadlessFx.waitUntil("other", () -> "Reading group".equals(shown()) && !isEditing());

    // The same for another day, and for a tab.
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("keyboard", () -> hasFocus(page().pane().page()));
    type(KeyCode.ENTER);
    awaitEditor();
    write("Chapter four.");
    HeadlessFx.click(fx(() -> List.copyOf(page().lookupAll(".week-day")).get(3)));
    awaitText(house, "Chapter four.");
    HeadlessFx.waitUntil("day", () -> "3".equals(text(".day-column-number")));
    assertFalse(isEditing());
  }

  @Test
  void whatCannotBeSavedKeepsTheEditorAndTheLine() {
    open();
    openLine("Call the carpenter");
    type(KeyCode.ENTER);
    awaitEditor();
    write("About the stairs.");
    files.edit(
        house,
        "SCHEDULED: <2026-12-02 Wed 14:00>\n",
        "SCHEDULED: <2026-12-02 Wed 14:00>\nBy hand.\n");
    files.refresh(session, house);
    HeadlessFx.waitUntil("conflict", () -> text(".status-text").startsWith("Not saved: "));
    HeadlessFx.click(scene, () -> line("Reading group").lookup(".journal-row-title"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(isEditing());
    assertEquals("About the stairs.", fx(() -> workbench.notes().editor().text()).strip());
    assertTrue(files.read(house).contains("By hand."));
    assertFalse(files.read(house).contains("About the stairs."));
    assertEquals("Call the carpenter", fx(() -> page().entry().map(EntryInfo::title).orElse("")));
  }

  @Test
  void theTextGoesWithTheLayout() {
    open();
    openLine("Call the carpenter");
    type(KeyCode.ENTER);
    awaitEditor();
    write("About the stairs.");
    layout(CommandId.LAYOUT_PANES, Layout.PANES);
    HeadlessFx.waitUntil("panes", () -> isThere(".window-header"));
    assertEquals("About the stairs.", fx(() -> workbench.notes().editor().text()).strip());
    assertTrue(fx(() -> workbench.notes().node().getScene() != null && page().getScene() == null));
    layout(CommandId.LAYOUT_JOURNAL, Layout.JOURNAL);
    awaitEditor();
    assertEquals("About the stairs.", fx(() -> workbench.notes().editor().text()).strip());
  }

  // --- The keyboard, screen readers ------------------------------------------------------------

  @Test
  void thePageHasItsNamesItsKeysAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open();
    audit("journal of a note", audit);
    openLine("Visit of the building site");
    HeadlessFx.waitUntil("links", () -> !page().pane().links().isEmpty());
    audit("journal of a line", audit);
    HeadlessFx.run(() -> page().days().requestFocus());
    type(KeyCode.RIGHT);
    awaitPage();
    audit("journal without a note", audit);
    AccessibilityBaseline.check("journal-page", audit);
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

  private static boolean isWholeOrAbsent(Node node) {
    return !EntryWindow.isInSight(node)
        || node instanceof Label label && label.getWidth() >= label.prefWidth(-1) - 0.5;
  }

  // --- To be looked at
  // -----------------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "1000, ENGLISH, 1.0, SYSTEM",
    "760, ENGLISH, 1.0, SYSTEM",
    "640, FRENCH, 1.0, SYSTEM",
    "760, ENGLISH, 1.3, SYSTEM",
    "1000, FRENCH, 1.0, SYSTEM",
    "640, FRENCH, 1.0, WIDE",
    "760, ENGLISH, 1.0, WIDE",
    "760, ENGLISH, 1.3, WIDE"
  })
  void images(double width, Language language, double scale, Typeface font) {
    messages = Messages.load(language);
    preferences(font.in("[ui]\nfont_scale = " + scale + "\n"), "");
    open(width, 760);
    String name =
        "journal-"
            + (int) width
            + "-"
            + language.name().toLowerCase(Locale.ROOT)
            + (scale == 1 ? "" : "-large")
            + (font == Typeface.WIDE ? "-wide-font" : "");
    Snapshots.save(name + "-note", scene);
    // It may be under the edge of the lines.
    HeadlessFx.run(() -> page().openEntry(entry("Visit of the building site")));
    awaitPage();
    HeadlessFx.waitUntil("links", () -> !page().pane().links().isEmpty());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save(name + "-line", scene);
    type(KeyCode.ENTER);
    awaitEditor();
    Snapshots.save(name + "-editor", scene);
    for (String part : List.of(".note-title", ".note-place", ".note-header .text-leave")) {
      assertTrue(fx(() -> isWholeOrAbsent(scene.lookup(part))), part + " is cut");
    }
    type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("page", () -> !isEditing());
    HeadlessFx.run(() -> page().days().requestFocus());
    type(KeyCode.RIGHT);
    awaitPage();
    Snapshots.save(name + "-no-note", scene);
    assertEquals("", cutDays(), "no day is cut");
  }
}
