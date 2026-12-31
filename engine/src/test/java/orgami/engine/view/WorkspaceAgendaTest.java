package orgami.engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.Files;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.AgendaDump;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.query.GroupKey;
import orgami.engine.view.AgendaItem.Kind;
import orgami.engine.view.ViewResult.Row;
import orgami.orgcore.timestamp.ClockTime;

/** The rows of the views are the lines of the agenda of Emacs. */
class WorkspaceAgendaTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
  private static final Set<Kind> LOG = Set.of(Kind.CLOSED, Kind.CLOCK, Kind.STATE);

  /** An item has every fact of the line of the dump, and no two kinds are confused. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void theItemsAreTheLinesOfEmacs(AgendaDump dump) {
    FileOutline file = FileOutline.of(dump.file());
    List<AgendaItem> items =
        WorkspaceAgenda.of(List.of(file), dump.agendaPreferences())
            .items(
                List.of(file),
                dump.first(),
                dump.first().plusDays(dump.length() - 1L),
                dump.today());

    assertEquals(
        String.join("\n", lines(dump, dump.length())),
        String.join("\n", items.stream().flatMap(item -> line(item).stream()).toList()));
    if (dump.hasOtherExpressions()) {
      assertTrue(items.stream().anyMatch(item -> item.kind() == Kind.DIARY));
    }
    items.forEach(item ->
        assertEquals(
            item.kind() == Kind.DIARY || text(item).matches("(?s)(<|&)?%%\\(.*"),
            item.isComputed()));
  }

  /** As if the preferences had said it, in place of what they say. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void theLogIsChosenForOneQuestion(AgendaDump dump) {
    List<FileOutline> files = List.of(FileOutline.of(dump.file()));
    WorkspaceAgenda agenda = WorkspaceAgenda.of(files, dump.agendaPreferences());
    LocalDate last = dump.first().plusDays(dump.length() - 1L);
    for (Set<LogRecordKind> kinds :
        List.of(Set.<LogRecordKind>of(), Set.of(LogRecordKind.CLOSED))) {
      List<AgendaItem> expected =
          WorkspaceAgenda.of(files, dump.agendaPreferences().withLogMode(kinds))
              .items(files, dump.first(), last, dump.today());

      WorkspaceAgenda other = agenda.withLog(kinds);
      assertEquals(expected, other.items(files, dump.first(), last, dump.today()));
      // Nothing is examined again.
      assertSame(agenda.dates(files.getFirst()), other.dates(files.getFirst()));
      List<AgendaItem> closed = expected.stream().filter(i -> i.kind() == Kind.CLOSED).toList();
      assertTrue(kinds.contains(LogRecordKind.CLOSED) || closed.isEmpty());
      // The other lines are the same ones, in the same order.
      assertEquals(
          agenda.items(files, dump.first(), last, dump.today()).stream()
              .filter(item -> !LOG.contains(item.kind()))
              .toList(),
          expected.stream().filter(item -> !LOG.contains(item.kind())).toList());
    }
  }

  /** What reads no inactive date sees the lines that the key would not add, whatever it says. */
  @Test
  void inactiveDatesCanBeLeftOut() {
    String text = "* A [2026-12-02 Wed]\n[2026-12-01 Tue] <2026-12-02 Wed>--<2026-12-03 Thu>\n";
    List<FileOutline> files = List.of(FileOutline.of(Files.file("a.org", "", text)));
    AgendaPreferences off = AgendaPreferences.DEFAULTS;
    WorkspaceAgenda without = WorkspaceAgenda.of(files, off);
    WorkspaceAgenda with = WorkspaceAgenda.of(files, off.withInactiveTimestamps(true));

    List<AgendaItem> expected = without.items(files, TODAY, TODAY, TODAY);
    assertEquals(List.of(Kind.RANGE), expected.stream().map(AgendaItem::kind).toList());
    assertEquals(
        3,
        with.items(files, TODAY.minusDays(1), TODAY, TODAY).stream()
            .filter(item -> item.kind() == Kind.INACTIVE)
            .count());
    assertEquals(expected, with.withoutInactive().items(files, TODAY, TODAY, TODAY));
  }

  /** The runs start on their own today, as the views do, and last as long as Upcoming. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "demo.org.upcoming | 3 | 5",
        "demo.org.all-done-upcoming | 12 | 21",
        "demo.org | 1 | 1",
      })
  void theBuiltInViewsOfTheDemoFileAreTheAgendaOfEmacs(String run, int today, int upcoming) {
    AgendaDump dump = AgendaDump.read("fixtures/demo/" + run + ".agenda");
    Preferences preferences = dump.preferences();
    List<FileOutline> files = List.of(FileOutline.of(dump.file()));
    ViewEvaluator evaluator =
        new ViewEvaluator(preferences, WorkspaceAgenda.of(files, dump.agendaPreferences()));
    List<ViewPreferences> views = Views.of(Preferences.DEFAULTS);

    ViewResult.Block day =
        evaluator.evaluate(views.get(0), files, dump.today()).blocks().getFirst();
    ViewResult.Block days =
        evaluator.evaluate(views.get(1), files, dump.today()).blocks().getFirst();

    assertEquals(lines(dump, 1), rows(day));
    assertEquals(lines(dump, 14), rows(days));
    assertEquals(List.of(today, upcoming), List.of(rows(day).size(), rows(days).size()));
    for (ViewResult.Group group : days.groups()) {
      for (Row row : group.rows()) {
        assertEquals(
            group.key(), new GroupKey.Day(row.item().flatMap(AgendaItem::day).orElseThrow()));
      }
    }
  }

  // --- Order between files ---------------------------------------------------

  /** Time and urgency come first; what is equal follows the order of the files, day by day. */
  @Test
  void equalItemsAreInTheOrderOfTheFiles() {
    FileOutline one =
        outline(
            "one.org", "* 1a <2026-12-02 Wed>\n* 1b <2026-12-02 Wed 9:00>\n* 1c <2026-12-03>\n");
    FileOutline two =
        outline(
            "two.org",
            "* 2a <2026-12-02 Wed>\n* 2b <2026-12-02 Wed 9:00>\n"
                + "* TODO [#A] 2c <2026-12-02 Wed>\n* 2d <2026-12-03>\n");
    WorkspaceAgenda agenda = WorkspaceAgenda.of(List.of(one, two), AgendaPreferences.DEFAULTS);

    assertEquals("1b 2b 2c 1a 2a 1c 2d", titles(agenda, List.of(one, two)));
    assertEquals("2b 1b 2c 2a 1a 2d 1c", titles(agenda, List.of(two, one)));
  }

  private static String titles(WorkspaceAgenda agenda, List<FileOutline> files) {
    return String.join(
        " ",
        agenda.items(files, TODAY, TODAY.plusDays(1), TODAY).stream()
            .map(item -> item.entry().title().replaceAll("^(..).*", "$1"))
            .toList());
  }

  /** TODAY is a Wednesday, a week after the first date and eight days after the second. */
  @Test
  void aReminderSaysThatARepeatIsDueToday() {
    List<FileOutline> files =
        List.of(
            outline(
                "a.org",
                "* TODO a\nSCHEDULED: <2026-11-25 Wed 9:30 .+1w>\n"
                    + "* TODO b\nDEADLINE: <2026-11-25 Wed +1w>\n"
                    + "* TODO c\nSCHEDULED: <2026-11-24 Tue 9:30 ++1w>\n"));
    List<AgendaItem> items =
        WorkspaceAgenda.of(files, AgendaPreferences.DEFAULTS).items(files, TODAY, TODAY, TODAY);

    Map<String, Optional<Optional<ClockTime>>> due = new TreeMap<>();
    items.forEach(item ->
        due.put(item.entry().title(), item.due().map(found -> found.time().map(TimeOfDay::start))));
    assertEquals(
        Map.of(
            "a", Optional.of(Optional.of(new ClockTime(9, 30))),
            "b", Optional.of(Optional.empty()),
            "c", Optional.empty()),
        due);
  }

  // --- Habits ----------------------------------------------------------------

  @Test
  void habitsAreOnEveryDayOnlyForTheOneWhoAsks() {
    List<FileOutline> files =
        List.of(
            outline(
                "a.org",
                "* TODO a\nSCHEDULED: <2026-12-03 Thu .+1d>\n:PROPERTIES:\n:STYLE: habit\n:END:\n"));
    WorkspaceAgenda agenda = WorkspaceAgenda.of(files, AgendaPreferences.DEFAULTS);
    LocalDate last = TODAY.plusDays(3);

    assertEquals(List.of(), agenda.items(files, TODAY, last, TODAY));
    AgendaSource every = agenda.withHabitsOnEveryDay();
    assertEquals(
        List.of(TODAY.plusDays(1), TODAY.plusDays(2), last),
        every.items(files, TODAY, last, TODAY).stream()
            .map(item -> item.day().orElseThrow())
            .toList());
    // The graph is that of today, whatever the day of the item.
    assertEquals(
        List.of(TODAY),
        every.items(files, TODAY, last, TODAY).stream()
            .map(item -> item.habit().orElseThrow().today())
            .distinct()
            .toList());
  }

  /** Org needs a repeater, which an expression has not (oracle agenda/habits-refused.org). */
  @Test
  void aComputedDateMakesNoHabit() {
    List<FileOutline> files =
        List.of(
            outline(
                "a.org",
                "* TODO a\nSCHEDULED: <%%(diary-float t 4 1)>\n"
                    + ":PROPERTIES:\n:STYLE: habit\n:END:\n"));

    List<AgendaItem> items =
        WorkspaceAgenda.of(files, AgendaPreferences.DEFAULTS)
            .items(files, TODAY, TODAY.plusDays(6), TODAY);

    assertEquals(
        List.of(LocalDate.of(2026, 12, 3)),
        items.stream().map(item -> item.day().orElseThrow()).toList());
    assertEquals(Optional.empty(), items.getFirst().habit());
  }

  // --- Expressions of the diary ----------------------------------------------

  @Test
  void anExpressionThatIsNotReadIsARowWithoutDay() {
    List<FileOutline> files =
        List.of(outline("a.org", "* a\n<%%(diary-unknown t 4 2)>\n* b <2026-12-02 Wed>\n"));
    ViewEvaluator evaluator =
        new ViewEvaluator(
            Preferences.DEFAULTS, WorkspaceAgenda.of(files, AgendaPreferences.DEFAULTS));

    ViewResult.Block upcoming =
        evaluator.evaluate(Views.of(Preferences.DEFAULTS).get(1), files, TODAY).blocks().getFirst();

    assertEquals(
        List.of(new GroupKey.Day(TODAY), new GroupKey.Missing()),
        upcoming.groups().stream().map(ViewResult.Group::key).toList());
    AgendaItem item = upcoming.groups().getLast().rows().getFirst().item().orElseThrow();
    assertEquals(Kind.DIARY, item.kind());
    assertEquals(
        "<%%(diary-unknown t 4 2)>", files.getFirst().file().document().source().text(item.span()));
  }

  // --- Files that are kept ---------------------------------------------------

  @Test
  void onlyTheFilesThatChangedAreExaminedAgain() {
    FileOutline same = outline("same.org", "* a <2026-12-02 Wed>\n");
    FileOutline before = outline("changed.org", "* b <2026-12-02 Wed>\n");
    FileOutline after = outline("changed.org", "* c <2026-12-02 Wed>\n");
    WorkspaceAgenda first = WorkspaceAgenda.of(List.of(same, before), AgendaPreferences.DEFAULTS);

    WorkspaceAgenda second = first.update(List.of(same, after));

    assertSame(first.dates(same), second.dates(same));
    assertSame(second.dates(after), second.dates(after));
    // The former state is as it was, and a file that is not kept is examined at each call.
    assertSame(first.dates(before), first.dates(before));
    assertNotSame(second.dates(before), second.dates(before));
    assertEquals("a  c ", titles(second, List.of(same, after)));
  }

  @Test
  void theDescriptionHasNoContent() {
    List<FileOutline> files = List.of(outline("a.org", "* secret <2026-12-02 Wed>\n"));
    WorkspaceAgenda agenda = WorkspaceAgenda.of(files, AgendaPreferences.DEFAULTS);

    assertEquals("WorkspaceAgenda[files=1]", agenda.toString());
    assertEquals(
        "[AgendaItem[day=Optional[2026-12-02], kind=TIMESTAMP, span="
            + agenda.items(files, TODAY, TODAY, TODAY).getFirst().span()
            + "]]",
        agenda.items(files, TODAY, TODAY, TODAY).toString());
  }

  // --- Helpers ---------------------------------------------------------------

  private static FileOutline outline(String path, String text) {
    return FileOutline.of(Files.file(path, "", text));
  }

  private static List<String> rows(ViewResult.Block block) {
    return block.groups().stream()
        .flatMap(group -> group.rows().stream())
        .flatMap(row -> line(row.item().orElseThrow()).stream())
        .toList();
  }

  /** Returns the items of the first days of a dump from its today, or of all, with their day. */
  private static List<String> lines(AgendaDump dump, int length) {
    LocalDate first = length == dump.length() ? dump.first() : dump.today();
    LocalDate day = null;
    List<String> lines = new ArrayList<>();
    for (String line : dump.comparable()) {
      if (line.startsWith("day: ")) {
        day = LocalDate.parse(line.substring(5));
      } else if (!day.isBefore(first) && day.isBefore(first.plusDays(length))) {
        // An item has no time that is of another day; Emacs writes that of a habit.
        lines.add(
            day
                + " "
                + (line.startsWith("item: scheduled-reminder ") && line.endsWith(" habit=yes")
                    ? line.replaceAll(" (time|minutes)=\\S+", "")
                    : line));
      }
    }
    return lines;
  }

  private static String text(AgendaItem item) {
    return item.entry().file().document().source().text(item.span());
  }

  /** Writes the lines of a dump from the item alone; nothing for an expression that is not read. */
  private static Optional<String> line(AgendaItem item) {
    boolean record =
        switch (item.kind()) {
          case CLOSED, CLOCK, STATE -> true;
          default -> false;
        };
    boolean reminder =
        switch (item.kind()) {
          case SCHEDULED_REMINDER, DEADLINE_WARNING, DEADLINE_OVERDUE -> true;
          default -> false;
        };
    if (item.kind() == Kind.DIARY) {
      return Optional.empty();
    }
    EntryInfo entry = item.entry();
    StringBuilder line = new StringBuilder(item.day().orElseThrow() + " item: ");
    boolean inactive = item.kind() == Kind.INACTIVE;
    line.append(
        inactive
            ? item.date().isPresent() ? "timestamp" : "range"
            : item.kind().name().toLowerCase(Locale.ROOT).replace('_', '-'));
    line.append(" entry=" + (entry.line() + 1) + " line=" + lineOf(item));
    item.date().ifPresent(date -> line.append(" date=" + date));
    if (reminder) {
      line.append(" days=" + item.distance());
    }
    item.part().ifPresent(part -> line.append(" part=" + part.day() + "/" + part.days()));
    item.time()
        .ifPresent(time ->
            line.append(
                String.format(
                    Locale.ROOT, " time=%02d:%02d", time.start().hour(), time.start().minute())));
    item.time()
        .flatMap(TimeOfDay::minutes)
        .ifPresent(minutes -> line.append(" minutes=" + minutes));
    if (!record) {
      entry
          .keyword()
          .ifPresent(keyword ->
              line.append(" keyword=" + keyword + " state=")
                  .append(entry.state().orElseThrow().name().toLowerCase(Locale.ROOT)));
    }
    if (text(item).startsWith("%%(") || text(item).startsWith("<%%(")) {
      line.append(" diary=yes");
    }
    item.habit().ifPresent(_ -> line.append(" habit=yes"));
    if (inactive) {
      line.append(" inactive=yes");
    }
    item.text()
        .map(AgendaDump::textLine)
        .ifPresent(text -> line.append("\n" + item.day().get() + " " + text));
    // A habit may also be on today before its date.
    assertEquals(
        !reminder
            && item.date()
                .filter(date -> !date.equals(item.day().get()))
                .filter(date -> item.habit().isEmpty() || date.isBefore(item.day().get()))
                .isPresent(),
        item.repeat());
    return Optional.of(line.toString());
  }

  private static int lineOf(AgendaItem item) {
    return item.entry().file().document().source().positionAt(item.span().start()).line() + 1;
  }
}
