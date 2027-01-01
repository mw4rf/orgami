package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.calendar.Period;
import orgami.app.controls.PaneLayout;
import orgami.app.history.Received;
import orgami.app.model.CapturePlace;
import orgami.app.model.SidebarOrder;
import orgami.app.model.SidebarOrders;
import orgami.app.model.TagFilter;
import orgami.app.shell.WindowState.Position;
import orgami.app.shell.WindowState.Shown;
import orgami.app.shell.WindowState.ShownCalendar;
import orgami.app.shell.WindowState.ShownFile;
import orgami.app.shell.WindowState.ShownNote;
import orgami.app.shell.WindowState.ShownView;
import orgami.engine.preferences.CalendarPreferences.ReopenAt;
import orgami.engine.preferences.PreferencePath;

class StateFileTest {
  private static final Duration NEVER = Duration.ofHours(1);
  private static final WindowState STATE =
      new WindowState(
          1010,
          720.5,
          Optional.of(new Position(-40, 30)),
          true,
          new PaneLayout(false, 250, true, 300),
          Set.of("tags", "files"),
          Optional.of(new ShownView("To \"bill\"")),
          List.of(
              new CapturePlace(
                  Path.of("/x/a.org").toAbsolutePath(), List.of("To \"bill\"", "Été\\2")),
              new CapturePlace(Path.of("/x/b.org").toAbsolutePath(), List.of())),
          true,
          false,
          new SidebarOrders(SidebarOrder.CHANGED_DESCENDING, SidebarOrder.TITLE_DESCENDING),
          true,
          new TagFilter(true, List.of("a", "é"), List.of("c")));

  @TempDir private Path directory;

  private Path file() {
    return directory.resolve("data/state.toml");
  }

  private StateFile open(Duration calm) {
    return new StateFile(directory.resolve("data"), calm);
  }

  private void write(String text) throws IOException {
    Files.createDirectories(file().getParent());
    Files.writeString(file(), text);
  }

  private void save(WindowState state) {
    try (StateFile opened = open(NEVER)) {
      opened.save(state);
    }
  }

  @Test
  void whatIsSavedIsReadAgain() {
    assertEquals(WindowState.DEFAULT, open(NEVER).read());
    assertFalse(Files.exists(file().getParent()));

    save(STATE);
    assertEquals(STATE, open(NEVER).read());

    WindowState onFile =
        new WindowState(
            STATE.width(),
            STATE.height(),
            STATE.position(),
            false,
            STATE.panes(),
            Set.of(),
            Optional.of(new ShownFile(Path.of("/x/a.org").toAbsolutePath())),
            List.of(),
            false,
            true,
            SidebarOrders.DEFAULT,
            false,
            TagFilter.NONE);
    save(onFile);
    assertEquals(onFile, open(NEVER).read());
  }

  @Test
  void theHeadingsOfTheLastMovesAreWrittenOnceThereAreAny() throws IOException {
    save(STATE);
    assertFalse(Files.readString(file()).contains("[refile]"));
    WindowState moved =
        new WindowState(
            STATE.width(),
            STATE.height(),
            STATE.position(),
            STATE.fullScreen(),
            STATE.panes(),
            STATE.sidebarGroups(),
            STATE.shown(),
            STATE.captured(),
            STATE.closedEntries(),
            STATE.systemEvents(),
            STATE.sidebarOrders(),
            STATE.entriesColumn(),
            STATE.tags(),
            STATE.strip(),
            STATE.columns(),
            STATE.calendar(),
            List.of(new CapturePlace(Path.of("/x/a.org").toAbsolutePath(), List.of("A", "B"))));
    save(moved);
    assertEquals(moved, open(NEVER).read());
    save(STATE);
    assertEquals(List.of(), open(NEVER).read().refiled());
  }

  private static WindowState with(Received received) {
    return new WindowState(
        STATE.width(),
        STATE.height(),
        STATE.position(),
        STATE.fullScreen(),
        STATE.panes(),
        STATE.sidebarGroups(),
        STATE.shown(),
        STATE.captured(),
        STATE.closedEntries(),
        STATE.systemEvents(),
        STATE.sidebarOrders(),
        STATE.entriesColumn(),
        STATE.tags(),
        STATE.strip(),
        STATE.columns(),
        STATE.calendar(),
        STATE.refiled(),
        STATE.journal(),
        received);
  }

  /** Two identifiers for an exchange, whatever the exchange brought. */
  @Test
  void whatWasReceivedIsKeptByTheIdentifiersOfCommitsAlone() throws IOException {
    save(STATE);
    assertFalse(Files.readString(file()).contains("[changes]"), "nothing was exchanged");

    String one = "1".repeat(40);
    String two = "2".repeat(40);
    String three = "3".repeat(40);
    Received.Range first = new Received.Range(one, two);
    Received.Range second = new Received.Range(two, three);
    WindowState received = with(new Received(Optional.of(second), List.of(first, second)));
    save(received);
    assertEquals(received, open(NEVER).read());
    String text = Files.readString(file());
    String table = text.substring(text.indexOf("[changes]"));
    table =
        table.substring(0, table.indexOf("\n[", 1) < 0 ? table.length() : table.indexOf("\n[", 1));
    assertEquals(
        "changes last_exchange unopened",
        table.replaceAll("[0-9a-f]{40} [0-9a-f]{40}", "").replaceAll("[^a-z_]+", " ").strip());

    WindowState opened = with(new Received(Optional.of(second), List.of()));
    save(opened);
    assertEquals(opened, open(NEVER).read());
  }

  /** An exchange that ended after the window is marked by the next one. */
  @Test
  void whatWasReceivedAfterTheEndIsWrittenAtOnce() throws IOException {
    String one = "1".repeat(40);
    String two = "2".repeat(40);
    String three = "3".repeat(40);
    Received.Range first = new Received.Range(one, two);
    WindowState left = with(new Received(Optional.of(first), List.of(first)));
    StateFile file = open(NEVER);
    file.save(left);
    file.close();
    file.saveReceived(two, three);
    Received.Range second = new Received.Range(two, three);
    WindowState both = with(new Received(Optional.of(second), List.of(first, second)));
    assertEquals(both, open(NEVER).read());

    // The same again, no commit before it, and a file that has heard of no window.
    file.saveReceived(two, three);
    file.saveReceived("", three);
    assertEquals(both, open(NEVER).read());
    try (StateFile other = open(NEVER)) {
      other.saveReceived(three, one);
    }
    assertEquals(Optional.of(new Received.Range(three, one)), open(NEVER).read().received().last());
    assertEquals(both.width(), open(NEVER).read().width());
  }

  @Test
  void whatIsNoIdentifierIsNotReceived() throws IOException {
    write(
        "[changes]\nlast_exchange = \"notes/a.org b\"\nunopened = [\"x\", \""
            + "a".repeat(40)
            + " "
            + "b".repeat(40)
            + "\", \""
            + "a".repeat(40)
            + "\"]\n");
    assertEquals(
        new Received(Optional.empty(), List.of(new Received.Range("a".repeat(40), "b".repeat(40)))),
        open(NEVER).read().received());
  }

  @Test
  void theStripIsRememberedApart() throws IOException {
    save(STATE);
    assertFalse(Files.readString(file()).contains("[strip]"), "this window never was one");

    StripFrame frame = new StripFrame(-420, 25, 340, 900);
    WindowState state =
        new WindowState(
            STATE.width(),
            STATE.height(),
            STATE.position(),
            STATE.fullScreen(),
            STATE.panes(),
            STATE.sidebarGroups(),
            STATE.shown(),
            STATE.captured(),
            STATE.closedEntries(),
            STATE.systemEvents(),
            STATE.sidebarOrders(),
            STATE.entriesColumn(),
            STATE.tags(),
            Optional.of(frame),
            ColumnWidths.NONE);
    save(state);
    assertEquals(state, open(NEVER).read());

    write("[strip]\nx = 10\ny = 20\nwidth = 340\n");
    assertEquals(Optional.empty(), open(NEVER).read().strip(), "half a frame is none");
    write("[strip]\nx = 10\ny = 20\nwidth = 9000\nheight = 3\n");
    assertEquals(Optional.of(new StripFrame(10, 20, 520, 400)), open(NEVER).read().strip());
  }

  private static WindowState with(ColumnWidths columns) {
    return new WindowState(
        STATE.width(),
        STATE.height(),
        STATE.position(),
        STATE.fullScreen(),
        STATE.panes(),
        STATE.sidebarGroups(),
        STATE.shown(),
        STATE.captured(),
        STATE.closedEntries(),
        STATE.systemEvents(),
        STATE.sidebarOrders(),
        STATE.entriesColumn(),
        STATE.tags(),
        STATE.strip(),
        columns);
  }

  @Test
  void theWidthsOfTheColumnsAreWrittenOnceTheUserHasGivenThem() throws IOException {
    save(STATE);
    String before = Files.readString(file());
    assertFalse(before.contains("entries_column]") || before.contains("[day_list]"), before);
    assertEquals(ColumnWidths.NONE, open(NEVER).read().columns());

    WindowState entries = with(new ColumnWidths(OptionalDouble.of(312), OptionalDouble.empty()));
    save(entries);
    assertEquals(entries, open(NEVER).read());
    assertTrue(Files.readString(file()).contains("[entries_column]\nwidth = 312"));
    assertFalse(Files.readString(file()).contains("[day_list]"));

    WindowState both = with(new ColumnWidths(OptionalDouble.of(312), OptionalDouble.of(350)));
    save(both);
    assertEquals(both, open(NEVER).read());

    write("[entries_column]\nwidth = \"wide\"\n[day_list]\nwidth = -3\n");
    assertEquals(ColumnWidths.NONE, open(NEVER).read().columns(), "no widths");
  }

  private static WindowState with(CalendarSizes calendar) {
    return new WindowState(
        STATE.width(),
        STATE.height(),
        STATE.position(),
        STATE.fullScreen(),
        STATE.panes(),
        STATE.sidebarGroups(),
        STATE.shown(),
        STATE.captured(),
        STATE.closedEntries(),
        STATE.systemEvents(),
        STATE.sidebarOrders(),
        STATE.entriesColumn(),
        STATE.tags(),
        STATE.strip(),
        STATE.columns(),
        calendar);
  }

  private static WindowState with(JournalChoices journal) {
    return new WindowState(
        STATE.width(),
        STATE.height(),
        STATE.position(),
        STATE.fullScreen(),
        STATE.panes(),
        STATE.sidebarGroups(),
        STATE.shown(),
        STATE.captured(),
        STATE.closedEntries(),
        STATE.systemEvents(),
        STATE.sidebarOrders(),
        STATE.entriesColumn(),
        STATE.tags(),
        STATE.strip(),
        STATE.columns(),
        STATE.calendar(),
        STATE.refiled(),
        journal);
  }

  @Test
  void theFoldsOfTheJournalAreWrittenOnceTheUserHasChangedThem() throws IOException {
    save(STATE);
    assertFalse(Files.readString(file()).contains("[journal]"));
    assertEquals(JournalChoices.NONE, open(NEVER).read().journal());

    // A part of the user has any name.
    WindowState folded = with(new JournalChoices(Set.of("late", "done/past", "To \"wait\" for")));
    save(folded);
    assertEquals(folded, open(NEVER).read());
    assertFalse(folded.journal().toString().contains("wait"));

    WindowState all = with(new JournalChoices(Set.of("late"), "all", true, Set.of("linked")));
    save(all);
    String text = Files.readString(file());
    assertTrue(text.contains("level = \"all\"") && text.contains("hours = true"), text);
    assertTrue(text.contains("under = [\"linked\"]"), text);
    assertEquals(all, open(NEVER).read());
    assertEquals(all, open(NEVER).read());
    WindowState listed = with(new JournalChoices(Set.of("late"), "all", false, Set.of()));
    save(listed);
    assertEquals(listed, open(NEVER).read(), "a list again");

    write("[journal]\nparts = 3\nlevel = 4\nhours = \"yes\"\nunder = true\n");
    assertEquals(JournalChoices.NONE, open(NEVER).read().journal());
  }

  @Test
  void theSizesOfTheCalendarAreWrittenOnceTheUserHasChangedThem() throws IOException {
    save(STATE);
    String before = Files.readString(file());
    assertFalse(before.contains("[agenda_panel]") || before.contains("[calendar]"), before);
    assertEquals(CalendarSizes.NONE, open(NEVER).read().calendar());

    WindowState larger = with(new CalendarSizes(OptionalDouble.of(240), 1, 1.25));
    save(larger);
    assertEquals(larger, open(NEVER).read());
    String after = Files.readString(file());
    assertTrue(after.contains("[agenda_panel]\nheight = 240"), after);
    assertTrue(after.contains("lines_zoom = 1.25") && !after.contains("hours_zoom"), after);

    WindowState usual = with(new CalendarSizes(OptionalDouble.of(240), 1, 1));
    save(usual);
    assertEquals(usual, open(NEVER).read(), "the usual size again");

    write("[agenda_panel]\nheight = \"high\"\n[calendar]\nhours_zoom = -2\nlines_zoom = \"x\"\n");
    assertEquals(CalendarSizes.NONE, open(NEVER).read().calendar(), "no sizes");
  }

  @ParameterizedTest
  @EnumSource
  void eachOrderOfTheSidebarSurvivesARestart(SidebarOrder order) {
    try (StateFile opened = open(NEVER)) {
      WindowState state = opened.read();
      opened.save(
          new WindowState(
              state.width(),
              state.height(),
              state.position(),
              state.fullScreen(),
              state.panes(),
              state.sidebarGroups(),
              state.shown(),
              state.captured(),
              state.closedEntries(),
              state.systemEvents(),
              new SidebarOrders(order, order),
              state.entriesColumn(),
              state.tags(),
              state.strip(),
              state.columns()));
    }
    assertEquals(new SidebarOrders(order, order), open(NEVER).read().sidebarOrders());
  }

  @Test
  void theAgeOfTheTextIsWrittenOnceItWasAskedFor() throws IOException {
    save(STATE);
    assertFalse(Files.readString(file()).contains("text_age"));
    WindowState on = withAge(true);
    save(on);
    assertEquals(on, open(NEVER).read());
    save(withAge(false));
    assertTrue(Files.readString(file()).contains("text_age = false"));
    assertEquals(withAge(false), open(NEVER).read());
  }

  private static WindowState withAge(boolean shown) {
    return new WindowState(
        STATE.width(),
        STATE.height(),
        STATE.position(),
        STATE.fullScreen(),
        STATE.panes(),
        STATE.sidebarGroups(),
        STATE.shown(),
        STATE.captured(),
        STATE.closedEntries(),
        STATE.systemEvents(),
        STATE.sidebarOrders(),
        STATE.entriesColumn(),
        STATE.tags(),
        STATE.strip(),
        STATE.columns(),
        STATE.calendar(),
        STATE.refiled(),
        STATE.journal(),
        STATE.received(),
        shown);
  }

  private static WindowState showing(Shown shown) {
    return new WindowState(
        STATE.width(),
        STATE.height(),
        STATE.position(),
        STATE.fullScreen(),
        STATE.panes(),
        STATE.sidebarGroups(),
        Optional.of(shown),
        STATE.captured(),
        STATE.closedEntries(),
        STATE.systemEvents(),
        STATE.sidebarOrders(),
        STATE.entriesColumn(),
        STATE.tags());
  }

  /** Without the word that says how, the tags of a file are all wanted, and none is left out. */
  @Test
  void aListOfTagsAloneAsksForAllOfThem() throws IOException {
    write("[sidebar]\ntags = [\"b\", \"a\"]\n");
    assertEquals(new TagFilter(false, List.of("a", "b"), List.of()), open(NEVER).read().tags());

    write("[sidebar]\ntags = [\"a\"]\nwithout_tags = [\"a\", 3]\ntags_match = \"other\"\n");
    assertEquals(new TagFilter(false, List.of("a"), List.of()), open(NEVER).read().tags());
  }

  @Test
  void theNoteOfADayIsRememberedWithItsDate() {
    LocalDate seen = LocalDate.of(2024, 2, 29);
    WindowState state = showing(new ShownNote(LocalDate.of(2024, 3, 8), seen));
    save(state);
    assertEquals(state, open(NEVER).read());
    save(showing(new ShownCalendar(Period.Kind.WEEK, seen, seen)));
    assertInstanceOf(ShownCalendar.class, open(NEVER).read().shown().orElseThrow());
  }

  @ParameterizedTest
  @EnumSource
  void theCalendarIsRememberedWithItsDate(Period.Kind kind) {
    LocalDate seen = LocalDate.of(2024, 2, 29);
    WindowState state = showing(new ShownCalendar(kind, LocalDate.of(2024, 3, 8), seen));
    save(STATE);
    save(state);
    assertEquals(state, open(NEVER).read());

    // What is shown next takes its place.
    save(STATE);
    assertEquals(STATE, open(NEVER).read());
  }

  @Test
  void aCalendarIsOnItsDateForTheRestOfTheDay() {
    LocalDate seen = LocalDate.of(2024, 2, 29);
    ShownCalendar shown = new ShownCalendar(Period.Kind.WEEK, LocalDate.of(2024, 3, 8), seen);
    assertEquals(LocalDate.of(2024, 3, 8), shown.dateOn(seen, ReopenAt.SAME_DAY));
    assertEquals(
        LocalDate.of(2024, 3, 1), shown.dateOn(LocalDate.of(2024, 3, 1), ReopenAt.SAME_DAY));
  }

  @Test
  void aCalendarCanAlwaysBeOnTodayOrOnItsDate() {
    LocalDate seen = LocalDate.of(2024, 2, 29);
    LocalDate date = LocalDate.of(2024, 3, 8);
    ShownCalendar shown = new ShownCalendar(Period.Kind.WEEK, date, seen);
    assertEquals(seen, shown.dateOn(seen, ReopenAt.TODAY));
    assertEquals(date, shown.dateOn(seen, ReopenAt.LAST));
    assertEquals(date, shown.dateOn(seen.plusDays(1), ReopenAt.LAST));
  }

  @Test
  void aCalendarWithoutADateIsOnToday() throws IOException {
    write("[last]\nview = \"\"\ncalendar = \"week\"\ndate = \"2024-02-31\"\nseen = 7\n");
    ShownCalendar shown =
        assertInstanceOf(ShownCalendar.class, open(NEVER).read().shown().orElseThrow());
    assertEquals(
        LocalDate.of(2024, 3, 1), shown.dateOn(LocalDate.of(2024, 3, 1), ReopenAt.SAME_DAY));

    write("[last]\nview = \"Waiting\"\ncalendar = \"fortnight\"\n");
    assertEquals(Optional.of(new ShownView("Waiting")), open(NEVER).read().shown());
  }

  @Test
  void theInstantOfTheRemindersIsKeptBesideTheWindow() throws IOException {
    Instant seen = Instant.parse("2026-12-02T09:30:00Z");
    try (StateFile opened = open(NEVER)) {
      assertEquals(Optional.empty(), opened.lastSeen().read());
      opened.lastSeen().save(Optional.of(seen));
    }
    assertEquals(
        "[reminders]\nseen = \"2026-12-02T09:30:00Z\"\n", Files.readString(file()).strip() + "\n");
    assertEquals(WindowState.DEFAULT, open(NEVER).read());

    save(STATE);
    assertEquals(STATE, open(NEVER).read());
    assertEquals(Optional.of(seen), open(NEVER).lastSeen().read());
    try (StateFile opened = open(NEVER)) {
      opened.lastSeen().save(Optional.empty());
    }
    assertEquals(Optional.empty(), open(NEVER).lastSeen().read());
    assertEquals(STATE, open(NEVER).read());

    // What was asked for last counts, written or not; and the session may end after the file.
    StateFile late = open(NEVER);
    late.lastSeen().save(Optional.of(seen));
    assertEquals(Optional.of(seen), late.lastSeen().read());
    assertEquals(Optional.empty(), open(NEVER).lastSeen().read());
    late.lastSeen().save(Optional.empty());
    assertEquals(Optional.empty(), late.lastSeen().read());
    late.close();
    late.lastSeen().save(Optional.of(seen));
    assertEquals(Optional.of(seen), open(NEVER).lastSeen().read());
    assertEquals(STATE, open(NEVER).read());

    write("[reminders]\nseen = \"yesterday\"\n");
    assertEquals(Optional.empty(), open(NEVER).lastSeen().read());
    write("[reminders]\nseen = 3\n");
    assertEquals(Optional.empty(), open(NEVER).lastSeen().read());
  }

  @Test
  void theCalendarAndTheRemindersAreKeptBesideEachOther() {
    Instant told = Instant.parse("2026-12-02T09:30:00Z");
    LocalDate seen = LocalDate.of(2024, 2, 29);
    WindowState state =
        showing(new ShownCalendar(Period.Kind.MONTH, LocalDate.of(2024, 3, 8), seen));
    try (StateFile opened = open(NEVER)) {
      opened.save(state);
      opened.lastSeen().save(Optional.of(told));
    }
    assertEquals(state, open(NEVER).read());
    assertEquals(Optional.of(told), open(NEVER).lastSeen().read());
  }

  @Test
  void theLastOfSeveralChangesIsWrittenOnceTheyStop() throws Exception {
    try (StateFile opened = open(Duration.ofMillis(200))) {
      opened.save(WindowState.DEFAULT);
      opened.save(STATE);
      assertFalse(Files.exists(file()));
      long limit = System.nanoTime() + Duration.ofSeconds(30).toNanos();
      while (!STATE.equals(open(NEVER).read())) {
        assertTrue(System.nanoTime() < limit, "not written");
        Thread.sleep(20);
      }
    }
  }

  @Test
  void otherKeysAndCommentsAreKept() throws IOException {
    write("# mine\nfuture = [1, 2]\n\n[window]\nwidth = 900 # wide\ncolour = \"red\"\n");
    assertEquals(900, open(NEVER).read().width());

    save(STATE);

    String text = Files.readString(file());
    assertTrue(text.startsWith("# mine\nfuture = [1, 2]\n"), text);
    assertTrue(text.contains("width = 1010.0 # wide\n"), text);
    assertTrue(text.contains("colour = \"red\"\n"), text);
    assertEquals(STATE, open(NEVER).read());
  }

  @Test
  void aDamagedFileIsIgnoredAndReplaced() throws IOException {
    write("[window\nwidth = ");
    assertEquals(WindowState.DEFAULT, open(NEVER).read());
    save(STATE);
    assertEquals(STATE, open(NEVER).read());
  }

  /** One value that makes no sense does not cost the others. */
  @Test
  void aWrongValueIsReplacedByItsDefault() throws IOException {
    write(
        """
        sidebar = 3
        [window]
        width = "wide"
        height = 5
        x = 10
        full_screen = 1
        [last]
        file = "relative.org"
        view = "Waiting"
        """);
    WindowState state = open(NEVER).read();
    assertEquals(WindowState.DEFAULT.width(), state.width());
    assertEquals(WindowState.MIN_HEIGHT, state.height());
    assertEquals(Optional.empty(), state.position());
    assertFalse(state.fullScreen());
    assertEquals(PaneLayout.DEFAULT, state.panes());
    assertEquals(Optional.of(new ShownView("Waiting")), state.shown());

    // A key where a table must be: only a new file can hold the state.
    save(STATE);
    assertEquals(STATE, open(NEVER).read());
  }

  @Test
  void aWindowOutOfSightComesBack() {
    Rectangle2D screen = new Rectangle2D(0, 25, 1400, 800);
    assertEquals(STATE, STATE.on(List.of(screen)));
    // The screen on the left is gone.
    assertEquals(
        Optional.empty(), STATE.on(List.of(new Rectangle2D(1400, 0, 1400, 800))).position());
    assertEquals(Optional.empty(), STATE.on(List.of(new Rectangle2D(0, 31, 1400, 800))).position());
    assertEquals(WindowState.DEFAULT, WindowState.DEFAULT.on(List.of(screen)));
  }

  /** A window that no screen can hold might not open at all, at this start and at the next ones. */
  @Test
  void aWindowIsNotLargerThanTheScreens() throws IOException {
    write("[window]\nwidth = 1e12\nheight = 9000000\n");
    WindowState state =
        open(NEVER)
            .read()
            .on(List.of(new Rectangle2D(0, 25, 1400, 800), new Rectangle2D(1400, 0, 1000, 1200)));
    assertEquals(1400, state.width());
    assertEquals(1200, state.height());
  }

  @Test
  void aFileThatCannotBeReadIsLeftAloneAndStopsNothing() throws IOException {
    Files.createDirectories(file().resolve("inside"));
    assertEquals(WindowState.DEFAULT, open(NEVER).read());
    save(STATE);
    assertTrue(Files.isDirectory(file().resolve("inside")));
  }

  // --- What an import sets ----------------------------------------------------

  /** One value for each key of the arrangement, none of them that of {@link #STATE}. */
  private static Map<PreferencePath, Object> everyKey() {
    Map<PreferencePath, Object> values = new LinkedHashMap<>();
    values.put(PreferencePath.of("window", "width"), 900L);
    values.put(PreferencePath.of("window", "height"), 655.5);
    values.put(PreferencePath.of("window", "full_screen"), false);
    values.put(PreferencePath.of("strip", "width"), 345.0);
    values.put(PreferencePath.of("strip", "height"), 800.0);
    values.put(PreferencePath.of("sidebar", "shown"), true);
    values.put(PreferencePath.of("sidebar", "width"), 222.0);
    values.put(PreferencePath.of("sidebar", "groups"), List.of("notes", "a \"b\"\n\u0001'''é"));
    values.put(PreferencePath.of("sidebar", "notes_order"), "a later order");
    values.put(PreferencePath.of("sidebar", "files_order"), "title");
    values.put(PreferencePath.of("inspector", "shown"), false);
    values.put(PreferencePath.of("inspector", "width"), 333.0);
    values.put(PreferencePath.of("entries_column", "width"), 311.0);
    values.put(PreferencePath.of("day_list", "width"), 312.0);
    values.put(PreferencePath.of("agenda_panel", "height"), 210.0);
    values.put(PreferencePath.of("calendar", "hours_zoom"), 1.5);
    values.put(PreferencePath.of("calendar", "lines_zoom"), 1L);
    values.put(PreferencePath.of("last", "closed_entries"), false);
    values.put(PreferencePath.of("last", "text_age"), true);
    values.put(PreferencePath.of("last", "system_events"), false);
    values.put(PreferencePath.of("last", "entries_column"), true);
    values.put(PreferencePath.of("journal", "parts"), List.of());
    values.put(PreferencePath.of("journal", "hours"), true);
    values.put(PreferencePath.of("journal", "under"), List.of("linked"));
    values.put(PreferencePath.of("journal", "level"), "all");
    return values;
  }

  private static WindowState withWidth(double width) {
    return new WindowState(
        width,
        STATE.height(),
        Optional.of(new Position(77, 88)),
        STATE.fullScreen(),
        STATE.panes(),
        STATE.sidebarGroups(),
        Optional.of(new ShownView("Later")),
        STATE.captured(),
        STATE.closedEntries(),
        STATE.systemEvents(),
        STATE.sidebarOrders(),
        STATE.entriesColumn(),
        STATE.tags());
  }

  @Test
  void theKeptValuesStayWhateverTheWindowWantsAndTheRestGoesOn() {
    Instant told = Instant.parse("2026-12-02T09:30:00Z");
    save(STATE);
    try (StateFile opened = open(NEVER)) {
      opened.save(STATE);
      opened.keep(everyKey());
      opened.save(withWidth(1234));
      opened.lastSeen().save(Optional.of(told));
    }
    assertEquals(everyKey(), open(NEVER).arrangement());
    WindowState next = open(NEVER).read();
    assertEquals(900, next.width());
    assertEquals(new PaneLayout(true, 222, false, 333), next.panes());
    assertEquals(Optional.of(new Position(77, 88)), next.position());
    assertEquals(Optional.of(new ShownView("Later")), next.shown());
    assertEquals(STATE.captured(), next.captured());
    assertEquals(STATE.tags(), next.tags());
    assertEquals(Optional.of(told), open(NEVER).lastSeen().read());

    // The next session is free again.
    save(withWidth(1234));
    assertEquals(1234, open(NEVER).read().width());
  }

  /** The arrangement is replaced whole: what the import does not hold is the default again. */
  @Test
  void aKeyThatIsNotKeptLeavesTheFileAndASecondCallTakesThePlaceOfTheFirst() throws IOException {
    Instant told = Instant.parse("2026-12-02T09:30:00Z");
    save(STATE);
    try (StateFile opened = open(NEVER)) {
      opened.lastSeen().save(Optional.of(told));
      opened.keep(Map.of(StateFile.ARRANGEMENT.getFirst(), 900.0));
      opened.keep(Map.of(PreferencePath.of("window", "height"), 655.0));
      opened.save(withWidth(1234));
      assertTrue(opened.flush());
      String text = Files.readString(file());
      opened.save(withWidth(1235));
      assertTrue(opened.flush());
      assertEquals(text, Files.readString(file()), "no write adds to the one before");
    }
    assertEquals(Map.of(PreferencePath.of("window", "height"), 655.0), open(NEVER).arrangement());
    WindowState next = open(NEVER).read();
    assertEquals(WindowState.DEFAULT.width(), next.width());
    assertEquals(WindowState.DEFAULT.panes(), next.panes());
    assertEquals(WindowState.DEFAULT.journal(), next.journal());
    assertEquals(Optional.of(new Position(77, 88)), next.position());
    assertEquals(Optional.of(new ShownView("Later")), next.shown());
    assertEquals(STATE.tags(), next.tags());
    assertEquals(Optional.of(told), open(NEVER).lastSeen().read());
  }

  @Test
  void anEmptyArrangementIsOneToo() {
    save(STATE);
    try (StateFile opened = open(NEVER)) {
      opened.keep(Map.of());
      opened.save(withWidth(1234));
    }
    assertEquals(Map.of(), open(NEVER).arrangement());
    assertEquals(STATE.tags(), open(NEVER).read().tags());
  }

  /** The pause after a change is an hour here. */
  @Test
  void whatWaitsIsWrittenWhenAskedFor() throws IOException {
    try (StateFile opened = open(NEVER)) {
      assertTrue(opened.flush());
      assertFalse(Files.exists(file()), "nothing was said");
      opened.save(STATE);
      assertTrue(opened.flush());
      assertEquals(STATE, open(NEVER).read());
      Files.delete(file());
      Files.createDirectories(file());
      opened.save(withWidth(1234));
      assertFalse(opened.flush(), "a folder is in its place");
      Files.delete(file());
      assertTrue(opened.flush());
      assertEquals(1234, open(NEVER).read().width());
    }
  }

  /** The pause after a change is an hour here: the call does not wait for it. */
  @Test
  void theKeptValuesAreWrittenAtOnceAndNotAgainWithoutAChange() throws Exception {
    try (StateFile opened = open(NEVER)) {
      opened.save(STATE);
      opened.keep(everyKey());
      long limit = System.nanoTime() + Duration.ofSeconds(30).toNanos();
      while (!opened.arrangement().equals(everyKey())) {
        assertTrue(System.nanoTime() < limit, "not written");
        Thread.sleep(20);
      }
      assertEquals(Optional.of(new ShownView("To \"bill\"")), opened.read().shown());
      Files.delete(file());
    }
    assertFalse(Files.exists(file()), "nothing was left to write");

    StateFile closed = open(NEVER);
    closed.close();
    closed.keep(everyKey());
    assertEquals(everyKey(), open(NEVER).arrangement(), "after the end");
  }

  @Test
  void whatIsNoArrangementIsNotKept() {
    try (StateFile opened = open(NEVER)) {
      for (PreferencePath path : StateFile.NOT_CARRIED) {
        assertThrows(IllegalArgumentException.class, () -> opened.keep(Map.of(path, 1.0)));
      }
      for (PreferencePath path : StateFile.ARRANGEMENT) {
        for (Object wrong : List.of(Map.of(), 3, List.of("marked", 1L), Double.NaN)) {
          String message =
              assertThrows(IllegalArgumentException.class, () -> opened.keep(Map.of(path, wrong)))
                  .getMessage();
          assertFalse(message.contains("marked"), message);
        }
        Object other = everyKey().get(path) instanceof String ? true : "marked";
        assertThrows(IllegalArgumentException.class, () -> opened.keep(Map.of(path, other)));
      }
      assertThrows(
          IllegalArgumentException.class,
          () -> opened.keep(Map.of(PreferencePath.of("window", "colour"), "marked")));
    }
    assertFalse(Files.exists(file()));
  }

  @Test
  void theArrangementLeavesOutWhatIsAbsentOrMakesNoSense() throws IOException {
    assertEquals(Map.of(), open(NEVER).arrangement());
    write(
        """
        [window]
        x = 3
        width = 900
        height = "high"
        full_screen = true
        [sidebar]
        width = inf
        groups = ["notes", 3]
        tags = ["a"]
        """);
    assertEquals(
        Map.of(
            PreferencePath.of("window", "width"),
            900L,
            PreferencePath.of("window", "full_screen"),
            true),
        open(NEVER).arrangement());
  }

  /** A key that is added to the file must be put in one of the two lists. */
  @Test
  void everyKeyIsEitherCarriedOrNot() throws IllegalAccessException {
    Set<PreferencePath> keys = new HashSet<>();
    for (Field field : StateFile.class.getDeclaredFields()) {
      if (field.getType() == PreferencePath.class) {
        field.setAccessible(true);
        PreferencePath key = (PreferencePath) field.get(null);
        keys.add(key);
        assertTrue(
            StateFile.ARRANGEMENT.contains(key) != StateFile.NOT_CARRIED.contains(key),
            () -> key + " must be in ARRANGEMENT or in NOT_CARRIED, and not in both");
      }
    }
    assertEquals(keys.size(), StateFile.ARRANGEMENT.size() + StateFile.NOT_CARRIED.size());
    assertEquals(everyKey().keySet(), Set.copyOf(StateFile.ARRANGEMENT));
    assertEquals("window.width", StateFile.ARRANGEMENT_KEYS.getFirst());
    assertEquals(StateFile.ARRANGEMENT.size(), StateFile.ARRANGEMENT_KEYS.size());
  }

  /** The check that opens files must never take a screen; see Main. */
  @Test
  void onlyTheHeadlessPlatformIsOffTheScreen() {
    assertTrue(SmokeCheck.isHeadless("headless"));
    assertFalse(SmokeCheck.isHeadless(null));
    assertFalse(SmokeCheck.isHeadless(""));
    assertFalse(SmokeCheck.isHeadless("mac"));
    // JavaFX takes this one for no name at all and opens the platform of the machine.
    assertFalse(SmokeCheck.isHeadless("Headless"));
  }
}
