package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.WorkspaceAgenda;

/** The entries closed on a day, in all the views of the calendar. */
@ExtendWith(HeadlessFx.class)
class ClosedEntriesTest extends ShownView<Control> {
  private static final TimelinePeriod WEEK = new TimelinePeriod(MONDAY, MONDAY.plusDays(6));

  /** On Monday what is planned, on Tuesday what is done, with and without a time. */
  private static final String TEXT =
      """
      * TODO Walk
      <2026-03-02 Mon 09:00-10:30>
      * DONE Letter
      CLOSED: [2026-03-02 Mon 14:00] SCHEDULED: <2026-03-02 Mon 11:00>
      * DONE Old
      CLOSED: [2026-03-03 Tue]
      * DONE Call :tag:
      CLOSED: [2026-03-03 Tue 16:15]
      :LOGBOOK:
      CLOCK: [2026-03-03 Tue 09:00]--[2026-03-03 Tue 10:00] =>  1:00
      :END:
      * TODO Tax
      DEADLINE: <2026-03-03 Tue>
      * TODO Paint
      SCHEDULED: <2026-03-03 Tue>
      """;

  private static final Preferences WITH_DONE =
      new PreferencesReader().read("[agenda]\nskip_scheduled_if_done = false\n").preferences();

  /** Whatever the preferences say of the log, the views show closed entries when asked to. */
  private static final Preferences LOGGED =
      new PreferencesReader()
          .read("[agenda]\nlog_mode = [\"closed\", \"clock\", \"state\"]\n")
          .preferences();

  // --- Help ------------------------------------------------------------------

  /** The four questions about the same file and day. */
  private record Views(
      MonthGridModel month, TimeGridModel week, YearModel year, TimelineModel timeline) {}

  private static Views views(
      FileOutline file, Preferences with, LocalDate first, LocalDate today, boolean closed) {
    return views(file, with, first, today, closed, Language.ENGLISH);
  }

  private static Views views(
      FileOutline file,
      Preferences with,
      LocalDate first,
      LocalDate today,
      boolean closed,
      Language language) {
    List<FileOutline> files = List.of(file);
    WorkspaceAgenda agenda = WorkspaceAgenda.of(files, with.agenda());
    MonthGridRequest month =
        new MonthGridRequest(
            YearMonth.from(first.plusDays(6)), Filter.NONE, with, files, agenda, today);
    TimeGridRequest week = new TimeGridRequest(first, 7, Filter.NONE, with, files, agenda, today);
    YearRequest year = new YearRequest(Year.from(first), Filter.NONE, with, files, agenda, today);
    TimelineRequest timeline =
        new TimelineRequest(
            new TimelinePeriod(first, first.plusDays(41)), Filter.NONE, with, files, agenda, today);
    Messages messages = Messages.load(language);
    EntryColors colors = EntryColors.byCategory();
    // Without a word about it, the closed entries are not there.
    return CompletableFuture.supplyAsync(() ->
            closed
                ? new Views(
                    month.withClosed(true).evaluate(messages, colors),
                    week.withClosed(true).evaluate(messages, colors),
                    year.withClosed(true).evaluate(),
                    timeline.withClosed(true).evaluate(messages, colors))
                : new Views(
                    month.evaluate(messages, colors),
                    week.evaluate(messages, colors),
                    year.evaluate(),
                    timeline.evaluate(messages, colors)))
        .join();
  }

  private static Views text(boolean closed) {
    return views(SampleAgenda.outline(WITH_DONE, TEXT), WITH_DONE, MONDAY, MONDAY, closed);
  }

  private static String names(Stream<GridItem> items) {
    return items
        .map(item -> item.row().plainTitle() + (item.isClosed() ? " closed" : ""))
        .collect(Collectors.joining(", "));
  }

  private static Stream<GridItem> all(TimeGridModel model) {
    return model.days().stream().flatMap(GridDay::items);
  }

  // --- Without them ------------------------------------------------------------

  /** The digests were made with the commit before the closed entries came (c0255be2). */
  private static void assertAsBefore(Views views, String month, String week, String year) {
    assertEquals(
        List.of(month, week, year),
        List.of(
            ModelDigest.of(views.month()),
            ModelDigest.of(views.week()),
            ModelDigest.of(views.year())));
    assertTrue(
        views.timeline().days().stream()
            .flatMap(day -> day.items().stream())
            .noneMatch(GridItem::isClosed));
  }

  @Test
  void theDemoFileIsShownAsBefore() {
    assertAsBefore(
        views(
            SampleGrid.demoFile(),
            SampleGrid.demoPreferences(),
            SampleGrid.DEMO_WEEK,
            SampleGrid.DEMO_TODAY,
            false),
        "b4cca0f2a69920f6",
        "fc92f41fac15de0d",
        "3b2342bf320c7c0c");
  }

  @Test
  void manyEntriesAreShownAsBefore() {
    assertAsBefore(
        views(
            SampleAgenda.outline(
                Preferences.DEFAULTS, SampleMonth.entries(500, LocalDate.of(2026, 2, 23))),
            Preferences.DEFAULTS,
            MONDAY,
            MONDAY,
            false),
        "98a219b807012441",
        "1f9be6511ed5388e",
        "d0c9cd92ce720a09");
    assertAsBefore(
        views(
            SampleAgenda.outline(Preferences.DEFAULTS, SampleGrid.week(500)),
            Preferences.DEFAULTS,
            MONDAY,
            MONDAY,
            false),
        "5dcbd25f2d137933",
        "594b06d0239ab250",
        "0b103b4de8d19fd4");
  }

  /** Also with a log mode in the preferences, which is that of the lists. */
  @Test
  void theLogOfThePreferencesIsLeftOutAsBefore() {
    LocalDate today = LocalDate.of(2026, 3, 11);
    // The figures are from before the dates of the diary were shown: this one is not read.
    FileOutline file =
        SampleAgenda.outline(LOGGED, SampleMonth.REPEATERS.replace("diary-float t 4 2", "unknown"));
    assertAsBefore(
        views(file, LOGGED, MONDAY.plusDays(7), today, false),
        "d0575ca664b86608",
        "db227d3206d21a18",
        "aacf640225a6c04b");
    assertNotEquals(
        "d0575ca664b86608",
        ModelDigest.of(views(file, LOGGED, MONDAY.plusDays(7), today, true).month()));
  }

  // --- With them ---------------------------------------------------------------

  @Test
  void theyAreOnTheirDayInEachView() {
    Views off = text(false);
    Views on = text(true);
    LocalDate tuesday = MONDAY.plusDays(1);

    assertEquals("Walk, Letter", names(off.timeline().days().getFirst().items().stream()));
    // Planned and closed on the same day: there twice, as in the log of Emacs.
    assertEquals(
        "Walk, Letter, Letter closed", names(on.timeline().days().getFirst().items().stream()));
    assertEquals("Paint, Tax", names(off.timeline().days().get(1).items().stream()));
    assertEquals(
        "Call closed, Old closed, Paint, Tax", names(on.timeline().days().get(1).items().stream()));
    assertEquals(
        names(on.timeline().days().get(1).items().stream()),
        names(on.month().days().get(7 + 1).items().stream()));

    GridDay grid = on.week().days().get(1);
    assertEquals(tuesday, grid.date());
    assertEquals("Call closed", names(grid.timed().stream().map(item -> item.key())));
    assertEquals(tuesday.atTime(16, 15), grid.timed().getFirst().start());
    assertEquals(Optional.empty(), grid.timed().getFirst().end());
    assertEquals("Tax", names(grid.deadlines().stream()));
    assertEquals(
        List.of("Old closed", "Paint"),
        Stream.of(names(grid.allDay().stream()).split(", ")).sorted().toList());

    assertEquals(List.of(2, 2), List.of(off.year().count(MONDAY), off.year().count(tuesday)));
    assertEquals(List.of(3, 4), List.of(on.year().count(MONDAY), on.year().count(tuesday)));
  }

  /** The engine says what is closed on a day; the views add nothing and leave nothing out. */
  @Test
  void theyAreThoseOfTheLogOfTheEngine() {
    FileOutline file = SampleGrid.demoFile();
    Preferences demo = SampleGrid.demoPreferences();
    LocalDate first = SampleGrid.DEMO_WEEK;
    Views on = views(file, demo, first, SampleGrid.DEMO_TODAY, true);
    List<AgendaItem> expected =
        WorkspaceAgenda.of(List.of(file), demo.agenda().withLogMode(Set.of(LogRecordKind.CLOSED)))
            .items(List.of(file), first, first.plusDays(41), SampleGrid.DEMO_TODAY)
            .stream()
            .filter(item -> item.day().isPresent())
            .filter(item -> item.kind() == AgendaItem.Kind.CLOSED || SampleMonth.isInCalendar(item))
            .toList();

    assertTrue(expected.stream().anyMatch(item -> item.kind() == AgendaItem.Kind.CLOSED));
    assertEquals(
        expected,
        on.timeline().days().stream()
            .flatMap(day -> day.items().stream())
            .map(GridItem::reason)
            .toList());
    // The month has the same ones on the same days, and so has the year.
    for (TimelineDay day : on.timeline().days()) {
      assertEquals(day.items().size(), on.year().count(day.date()));
      on.month().days().stream()
          .filter(shown -> shown.date().equals(day.date()))
          .forEach(shown ->
              assertEquals(
                  day.items().stream().map(GridItem::reason).toList(),
                  shown.items().stream().map(GridItem::reason).toList()));
    }
  }

  @Test
  void aScreenReaderSaysThatTheyAreClosed() {
    String timed = "DONE, Call, closed, Tuesday 3 March 2026, 16:15, tag, demo";
    String whole = "DONE, Old, closed, Tuesday 3 March 2026, demo";
    Views on = text(true);
    for (Stream<GridItem> items :
        List.of(
            on.timeline().days().get(1).items().stream(),
            on.month().days().get(8).items().stream(),
            all(on.week()))) {
      List<String> said = items.map(GridItem::description).toList();
      assertTrue(said.contains(timed), said::toString);
      assertTrue(said.contains(whole), said::toString);
    }
  }

  // --- On the screen -------------------------------------------------------------

  private Control make(String name, Views views, Language language) {
    Messages messages = Messages.load(language);
    return switch (name) {
      case "timeline" -> {
        TimelineView view = new TimelineView(messages);
        view.show(views.timeline());
        yield view;
      }
      case "month" -> {
        MonthGridView view = new MonthGridView(messages);
        view.show(views.month());
        yield view;
      }
      default -> {
        TimeGridView view = new TimeGridView(messages, () -> MONDAY.atTime(9, 0));
        view.show(views.week());
        yield view;
      }
    };
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void theirChipsHaveAStyleOfTheirOwn(Language language) {
    FileOutline file = SampleAgenda.outline(WITH_DONE, TEXT);
    Views on = views(file, WITH_DONE, MONDAY, MONDAY, true, language);
    Views off = views(file, WITH_DONE, MONDAY, MONDAY, false, language);
    for (String name : List.of("timeline", "month", "week")) {
      show(() -> make(name, on, language), 1000, 800);
      List<EntryChip> chips = visible(EntryChip.class);
      assertEquals(7, chips.size(), name);
      for (EntryChip chip : chips) {
        boolean closed = chip.item().isClosed();
        assertEquals(closed, states(chip).contains("closed"));
        assertEquals(closed, isSeen(chip, ".chip-check"));
        assertFalse(closed && isSeen(chip, ".chip-bar"));
        assertFalse(closed && states(chip).contains("deadline"));
        assertFalse(closed && states(chip).contains("repeat"));
        assertEquals(
            closed,
            chip.getAccessibleRoleDescription()
                .equals(Messages.load(language).text("calendar.item.closed")));
      }
      Snapshots.save("closed-" + name + "-" + language.name().toLowerCase(Locale.ROOT), scene);
      // The same nodes then show what is not closed.
      on(() -> {
        switch (view) {
          case TimelineView timeline -> timeline.show(off.timeline());
          case MonthGridView month -> month.show(off.month());
          case TimeGridView week -> week.show(off.week());
          default -> throw new AssertionError();
        }
      });
      chips = visible(EntryChip.class);
      assertEquals(4, chips.size(), name);
      for (EntryChip chip : chips) {
        assertFalse(states(chip).contains("closed"));
        assertFalse(isSeen(chip, ".chip-check"));
        assertEquals(!states(chip).contains("deadline"), isSeen(chip, ".chip-bar"));
      }
    }
  }

  private static boolean isSeen(EntryChip chip, String part) {
    Node node = HeadlessFx.call(() -> chip.lookup(part));
    return node != null && node.isVisible();
  }

  @Test
  void theColumnOfTheTimesSaysItWithoutATime() {
    show(() -> make("timeline", text(true), Language.ENGLISH), 700, 600);

    assertEquals(
        List.of("16:15", "Closed"),
        visible(TimelineEntry.class).stream()
            .filter(entry -> entry.item().isClosed())
            .filter(entry -> !entry.item().row().plainTitle().equals("Letter"))
            .map(entry -> HeadlessFx.call(() -> ((Label) entry.lookup(".timeline-time")).getText()))
            .sorted()
            .toList());
  }

  @Test
  void theMenuOfADaySaysItToo() {
    List<GridItem> items = text(true).month().days().get(8).items();
    List<String> lines =
        HeadlessFx.call(() ->
            EntryMenu.lines(items, Messages.load(Language.ENGLISH), item -> {}).stream()
                .map(MenuItem::getText)
                .toList());

    assertTrue(lines.contains("16:15  Closed  DONE  Call"), lines::toString);
    assertTrue(lines.contains("Closed  DONE  Old"), lines::toString);
    assertTrue(lines.contains("Deadline  TODO  Tax"), lines::toString);
  }

  /** An entry that is there twice on a day: the selection stays on the line that it was on. */
  @Test
  void theSelectionStaysOnTheClosingDate() {
    Views before = text(true);
    TimelineModel after = text(true).timeline();
    GridItem closed =
        before.timeline().days().getFirst().items().stream()
            .filter(GridItem::isClosed)
            .findFirst()
            .orElseThrow();
    GridItem same =
        after
            .sameOn(
                MONDAY,
                closed,
                after.days().getFirst().items().stream()
                    .filter(GridItem::isClosed)
                    .map(item -> GridItem.of(item.row().entry()))
                    .findFirst()
                    .orElseThrow())
            .orElseThrow();

    assertTrue(same.isClosed());
  }

  @Test
  void aWeekWithoutThemIsNotLonger() {
    assertEquals(
        List.of(MONDAY),
        SampleTimeline.model(
                "* DONE a\nCLOSED: [2026-03-04 Wed]\n* b\n" + stamp(MONDAY, ""), WEEK, MONDAY)
            .days()
            .stream()
            .map(TimelineDay::date)
            .toList());
  }
}
