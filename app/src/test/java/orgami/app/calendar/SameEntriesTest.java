package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.model.TagFilter;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.DayView;
import orgami.app.views.ListPage;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;

/**
 * A filter of the sidebar and the preferences on what is done count the same everywhere: the days,
 * the month, the year, the list by day and the list of a day have what the agenda of the engine
 * gives for each day. With the closed entries, those of its log are there too, but for the list of
 * a day, which follows the preferences. Its reminders are left out, except those of a late date of
 * which a repeat is due today.
 */
@ExtendWith(HeadlessFx.class)
class SameEntriesTest {
  private static final YearMonth MONTH = YearMonth.of(2026, 3);
  private static final Messages ENGLISH = Messages.load(Language.ENGLISH);

  private static final String GARDEN =
      """
      #+CATEGORY: Garden
      #+FILETAGS: :green:
      * TODO Weed :shade:
      SCHEDULED: <2026-03-02 Mon 08:30 +2d>
      * DONE Dig :shade:
      CLOSED: [2026-03-11 Wed 10:00] SCHEDULED: <2026-03-11 Wed>
      * Fair
      <2026-03-10 Tue>--<2026-03-13 Fri>
      ** DONE Stand :shade:
      DEADLINE: <2026-03-11 Wed 12:00>
      * DONE Visit
      <2026-03-12 Thu 14:00-15:00>
      * Night :shade:
      <2026-03-10 Tue 21:00>--<2026-03-11 Wed 06:30>
      """;

  private static final String HOUSE =
      """
      #+CATEGORY: House
      * TODO Roof :shade:
      DEADLINE: <2026-03-11 Wed>
      * TODO Water :shade:
      SCHEDULED: <2026-03-08 Sun 07:00 +3d>
      * TODO Rent
      DEADLINE: <2026-03-04 Wed +1w>
      * TODO Late
      SCHEDULED: <2026-03-05 Thu>
      * TODO Paint
      :PROPERTIES:
      :CATEGORY: Garden
      :END:
      SCHEDULED: <2026-03-12 Thu 09:00>
      """;

  private static final Map<Filter, Predicate<EntryInfo>> FILTERS =
      Map.of(
          Filter.NONE,
          _ -> true,
          Filter.NONE.toggleCategory("Garden"),
          entry -> entry.category().equals("Garden"),
          Filter.NONE.with(new TagFilter(false, List.of("shade"), List.of())),
          entry -> entry.tags().contains("shade"),
          Filter.NONE
              .toggleCategory("Garden")
              .with(new TagFilter(false, List.of("green", "shade"), List.of())),
          entry ->
              entry.category().equals("Garden")
                  && entry.tags().containsAll(List.of("green", "shade")));

  @TempDir private Path directory;

  static Stream<String> settings() {
    return Stream.of(
        "",
        "skip_scheduled_if_done = true\nskip_deadline_if_done = true\nskip_timestamp_if_done = true",
        "week_start = \"sunday\"\nskip_deadline_if_done = true");
  }

  @ParameterizedTest
  @MethodSource("settings")
  void everyViewShowsTheSameEntriesOnTheSameDays(String settings) {
    try (TestWorkspace files = new TestWorkspace(directory)) {
      files.today = LocalDate.of(2026, 3, 11);
      files.write("garden.org", GARDEN);
      files.write("house.org", HOUSE);
      files.preferences(
          "[workspace]\nroots = ["
              + TestWorkspace.quoted(files.root())
              + "]\n[agenda]\n"
              + settings
              + "\n");
      SessionState state = files.open().stateProperty().get();

      FILTERS.forEach((filter, accepted) ->
          CompletableFuture.runAsync(
                  () -> {
                    assertSame(state, filter, accepted, false);
                    assertSame(state, filter, accepted, true);
                  })
              .join());
    }
  }

  private static void assertSame(
      SessionState state, Filter filter, Predicate<EntryInfo> accepted, boolean closed) {
    MonthGridModel month =
        MonthGridRequest.of(MONTH, filter, state)
            .withClosed(closed)
            .evaluate(ENGLISH, EntryColors.byCategory());
    YearModel year =
        YearRequest.of(Year.of(MONTH.getYear()), filter, state).withClosed(closed).evaluate();
    TimelineModel timeline =
        TimelineRequest.of(TimelinePeriod.around(MONTH.atDay(15)), filter, state)
            .withClosed(closed)
            .evaluate(ENGLISH, EntryColors.byCategory());
    AgendaSource agenda = state.content().agenda();
    if (closed) {
      agenda = agenda.withLog(Set.of(LogRecordKind.CLOSED));
    }
    int all = 0;
    int records = 0;
    for (LocalDate day = MONTH.atDay(1); MONTH.equals(YearMonth.from(day)); day = day.plusDays(1)) {
      Map<EntryInfo, Integer> expected =
          entries(
              agenda.items(state.content().listedFiles(), day, day, state.today()).stream()
                  .filter(item ->
                      SampleMonth.isInCalendar(item) || item.kind() == AgendaItem.Kind.CLOSED)
                  .map(AgendaItem::entry)
                  .filter(accepted));
      String where = filter + ", " + day + ", closed " + closed;
      LocalDate on = day;

      assertEquals(
          expected,
          shown(TimeGridRequest.of(day, 1, filter, state).withClosed(closed), day),
          where);
      assertEquals(
          expected,
          shown(TimeGridRequest.of(day.minusDays(3), 7, filter, state).withClosed(closed), day),
          where);
      assertEquals(
          expected,
          entries(
              timeline.days().stream()
                  .filter(shown -> shown.date().equals(on))
                  .flatMap(shown -> shown.items().stream())
                  .map(item -> item.row().entry())),
          where);
      assertEquals(
          expected,
          entries(
              month.days().get(month.indexOf(day)).items().stream()
                  .map(item -> item.row().entry())),
          where);
      assertEquals(expected.values().stream().mapToInt(count -> count).sum(), year.count(day));
      if (!closed) {
        assertEquals(expected, listed(DayView.request(day, filter, state)), where);
      }
      all += expected.size();
      records +=
          (int)
              month.days().get(month.indexOf(day)).items().stream()
                  .filter(GridItem::isClosed)
                  .count();
    }
    assertEquals(closed ? 1 : 0, records);
    assertTrue(all > 0);
    // The sample has late dates that are due today, and one that is only late.
    assertEquals(filter.isEmpty() ? 2 : filter.category().isEmpty() ? 1 : 0, due(month, state));
  }

  private static long due(MonthGridModel month, SessionState state) {
    return month.days().get(month.indexOf(state.today())).items().stream()
        .filter(item -> item.reason().due().isPresent())
        .count();
  }

  private static Map<EntryInfo, Integer> shown(TimeGridRequest request, LocalDate day) {
    return entries(
        request.evaluate(ENGLISH, EntryColors.byCategory()).days().stream()
            .filter(shown -> shown.date().equals(day))
            .flatMap(GridDay::items)
            .map(item -> item.row().entry()));
  }

  /** The list of today has the other reminders besides, which are on no day of a calendar. */
  private static Map<EntryInfo, Integer> listed(ListPage.Request request) {
    return entries(
        CalendarItems.reasons(
                new ViewEvaluator(request.preferences(), request.agenda())
                    .evaluate(
                        request.filter().in(request.view(), request.preferences()),
                        request.files(),
                        request.today()))
            .stream()
            .filter(SampleMonth::isInCalendar)
            .map(AgendaItem::entry));
  }

  private static Map<EntryInfo, Integer> entries(Stream<EntryInfo> entries) {
    Map<EntryInfo, Integer> counts = new IdentityHashMap<>();
    entries.forEach(entry -> counts.merge(entry, 1, Integer::sum));
    return counts;
  }
}
