package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.DayView;
import orgami.app.views.ListPage;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DayJournal;
import orgami.engine.journal.DayLine;
import orgami.engine.journal.DayPart;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.query.GroupKey;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/**
 * With the two parts that the Journal had first, a day of the engine has the lines of the list of
 * that day, which the other layouts show, with the same words: those with a time by their time,
 * then the others in the order of the list. Two differences are wanted: the lines of the diary
 * without a time name the day and are no lines any more, and an entry that has a line with a time
 * has no other one without.
 */
@ExtendWith(HeadlessFx.class)
class SameLinesTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);
  private static final Messages ENGLISH = Messages.load(Language.ENGLISH);
  private static final Path NOTE = Path.of("journal", "2026-03-11.org");

  private static final String TASKS =
      """
      #+CATEGORY: Garden
      * TODO Weed
      SCHEDULED: <2026-03-02 Mon 08:30 +2d>
      * DONE Dig
      CLOSED: [2026-03-11 Wed 10:00] SCHEDULED: <2026-03-11 Wed>
      * Fair
      <2026-03-10 Tue>--<2026-03-13 Fri>
      * Night
      <2026-03-10 Tue 21:00>--<2026-03-11 Wed 06:30>
      * Short
      <2026-03-11 Wed>--<2026-03-11 Wed>
      * After midnight
      <2026-03-11 Wed 24:30>
      * TODO [#A] Roof
      DEADLINE: <2026-03-11 Wed>
      * TODO Call
      DEADLINE: <2026-03-11 Wed 12:00>
      * TODO Quote
      DEADLINE: <2026-03-14 Sat>
      * TODO Rent
      DEADLINE: <2026-03-04 Wed +1w>
      * TODO Late
      SCHEDULED: <2026-03-05 Thu>
      * TODO Between
      SCHEDULED: <2026-03-05 Thu> DEADLINE: <2026-03-20 Fri>
      * TODO Twice
      <2026-03-12 Thu 09:00> <2026-03-12 Thu 14:00-15:00>
      * TODO Walk
      SCHEDULED: <2026-03-09 Mon .+2d>
      :PROPERTIES:
      :STYLE: habit
      :END:
      * TODO Stretch
      SCHEDULED: <2026-03-11 Wed 07:00 .+1d>
      :PROPERTIES:
      :STYLE: habit
      :END:
      * Work
      CLOCK: [2026-03-11 Wed 09:00]--[2026-03-11 Wed 09:45] =>  0:45
      - State "DONE"       from "TODO"       [2026-03-11 Wed 11:00]
      * TODO Named
      See [2026-03-11 Wed], [2026-03-14 Sat] and [2026-03-08 Sun]--[2026-03-09 Mon].
      * Of Emacs
      <%%(my-days)>
      * TODO Archived :ARCHIVE:
      SCHEDULED: <2026-03-11 Wed>
      """;

  private static final String HOUSE =
      """
      #+CATEGORY: House
      * TODO Paint
      SCHEDULED: <2026-03-11 Wed 08:30-09:30>
      * TODO Water
      SCHEDULED: <2026-03-11 Wed>
      * Anniversary
      %%(diary-anniversary 3 11 2000) Wedding (%d)
      * Class
      %%(diary-date 3 t 2026) 14:00-15:00 Lesson
      * TODO Both
      SCHEDULED: <2026-03-11 Wed>
      <2026-03-11 Wed 16:00>
      """;

  @TempDir private Path directory;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "log_mode = [\"closed\", \"clock\", \"state\"]\nuntimed_last = false",
        "skip_scheduled_if_done = true",
        "inactive_timestamps = true",
      })
  void theTwoFirstPartsHaveTheLinesOfBefore(String agenda) {
    try (TestWorkspace files = new TestWorkspace(directory)) {
      files.today = TODAY;
      files.write("tasks.org", TASKS);
      files.write("house.org", HOUSE);
      files.write(NOTE.toString(), "* TODO Noted\n* TODO Planned\n<2026-03-11 Wed>\n");
      files.preferences(
          """
          [workspace]
          roots = [%s]
          [agenda]
          %s
          [notes.daily]
          mode = "file-per-day"
          directory = "journal"
          tasks = "show"
          [ui.journal]
          parts = ["schedule", "to-do"]
          """
              .formatted(TestWorkspace.quoted(files.root()), agenda));
      SessionState state = files.open().stateProperty().get();
      Map<Filter, Predicate<EntryInfo>> filters =
          Map.of(
              Filter.NONE,
              _ -> true,
              Filter.NONE.toggleCategory("House"),
              entry -> entry.category().equals("House"));

      Set<AgendaItem.Kind> kinds = EnumSet.noneOf(AgendaItem.Kind.class);
      filters.forEach((filter, accepted) ->
          CompletableFuture.runAsync(
                  () -> {
                    for (int i = -12; i <= 12; i++) {
                      assertSame(state, TODAY.plusDays(i), filter, accepted, kinds);
                    }
                  })
              .join());
      // Every kind was compared, but the log and the inactive dates that are not asked for.
      EnumSet<AgendaItem.Kind> left = EnumSet.noneOf(AgendaItem.Kind.class);
      if (!agenda.startsWith("log_mode")) {
        left.addAll(Set.of(AgendaItem.Kind.CLOSED, AgendaItem.Kind.CLOCK, AgendaItem.Kind.STATE));
      }
      if (!agenda.startsWith("inactive")) {
        left.add(AgendaItem.Kind.INACTIVE);
      }
      assertEquals(EnumSet.complementOf(left), kinds);
    }
  }

  private record Shown(EntryRow row, OptionalInt start, OptionalInt end) {}

  /** The rows of the list of a day: those with a time by their time, then the others. */
  private static List<Shown> listed(ListPage.Request request) {
    ViewResult result =
        new ViewEvaluator(request.preferences(), request.agenda())
            .evaluate(
                request.filter().in(request.view(), request.preferences()),
                request.files(),
                request.today());
    List<EntryRow> rows =
        ViewRows.whole(request.preferences(), ENGLISH, request.today()).of(result).items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .toList();
    List<Optional<TimeOfDay>> times =
        result.blocks().stream()
            .flatMap(block -> block.groups().stream())
            .flatMap(group -> group.rows().stream())
            .map(row -> row.item().flatMap(AgendaItem::time))
            .toList();
    assertEquals(times.size(), rows.size());
    List<Shown> timed = new ArrayList<>();
    List<Shown> others = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++) {
      if (times.get(i).isEmpty()) {
        others.add(new Shown(rows.get(i), OptionalInt.empty(), OptionalInt.empty()));
        continue;
      }
      TimeOfDay time = times.get(i).get();
      // An hour of 24 or more is on the next day, on which the agenda has it already.
      int start = time.start().toMinutes() % (24 * 60);
      timed.add(
          new Shown(
              rows.get(i),
              OptionalInt.of(start),
              time.minutes()
                  .map(length -> OptionalInt.of(start + length))
                  .orElse(OptionalInt.empty())));
    }
    timed.sort(Comparator.comparingInt(line -> line.start().getAsInt()));
    timed.addAll(others);
    return timed;
  }

  private static void assertSame(
      SessionState state,
      LocalDate day,
      Filter filter,
      Predicate<EntryInfo> accepted,
      Set<AgendaItem.Kind> kinds) {
    List<Shown> before = listed(DayView.request(day, filter, state));
    DayJournal after =
        DayJournal.of(
            new DayJournal.Request(
                state.content().listedFiles(),
                state.content().agenda(),
                state.preferences(),
                day,
                state.today(),
                0,
                accepted,
                List::of));

    List<Shown> expected =
        before.stream()
            .filter(line -> !line.row().entry().title().equals("Anniversary"))
            .filter(line -> line.start().isPresent() || !line.row().entry().title().equals("Both"))
            .toList();
    List<DayLine> lines = after.parts().stream().map(DayPart::lines).flatMap(List::stream).toList();
    ViewResult.Block block =
        new ViewResult.Block(
            "",
            List.of(),
            List.of(
                new ViewResult.Group(
                    new GroupKey.Everything(),
                    lines.stream().map(DayLine::row).toList(),
                    Optional.empty())),
            Optional.empty(),
            Optional.empty(),
            List.of());
    List<EntryRow> rows =
        ViewRows.whole(state.preferences(), ENGLISH, state.today())
            .of(new ViewResult("", List.of(block)))
            .items()
            .stream()
            .map(EntryRow.class::cast)
            .toList();
    List<Shown> found =
        Stream.iterate(0, i -> i < rows.size(), i -> i + 1)
            .map(i -> new Shown(rows.get(i), lines.get(i).start(), lines.get(i).end()))
            .toList();

    assertEquals(expected, found, day + ", " + filter);
    assertTrue(
        after.parts().stream()
            .allMatch(part -> part.part() == NamedPart.SCHEDULE || part.part() == NamedPart.TO_DO));
    if (day.equals(TODAY)) {
      assertEquals(
          List.of("Wedding (26)"), after.dates().stream().map(DayJournal.DayName::text).toList());
    }
    lines.forEach(line -> kinds.add(line.item().orElseThrow().kind()));
  }
}
