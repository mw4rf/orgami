package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DayReminders.Rule;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.testing.FakeEventSource;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.query.Days;

/** The events and the reminders of the system among the lines of a list of days. */
class EventRowsTest {
  /** A Wednesday. */
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);

  private static final SystemEvent FAIR =
      SystemEvent.allDay("Fair", TODAY, TODAY, "Town", Optional.empty(), Optional.empty());
  private static final SystemEvent TRAIN =
      SystemEvent.timed(
          "Train",
          TODAY.atTime(10, 0),
          TODAY.atTime(11, 0),
          "Town",
          Optional.empty(),
          Optional.empty());
  private static final SystemReminder SEEDS = SystemReminder.onDay("Seeds", TODAY, "Errands");
  private static final SystemReminder CALL =
      SystemReminder.at("Call", TODAY.atTime(14, 0), "House");
  private static final SystemReminder BOOK =
      SystemReminder.at("Book", TODAY.minusDays(3).atTime(8, 0), "Errands");
  private static final SystemReminder PARCEL =
      SystemReminder.at("Parcel", TODAY.plusDays(1).atTime(9, 0), "Errands");
  private static final SystemReminder WATERED =
      SystemReminder.onDay("Watered", TODAY, "House").withDone(Optional.of(TODAY));

  private static final ListItem ENTRY =
      new EntryRow(
          null,
          Optional.empty(),
          Optional.empty(),
          List.of(),
          "Walk",
          List.of(),
          Optional.empty(),
          List.of(),
          Optional.empty(),
          List.of(),
          Optional.empty(),
          false);

  private final Messages messages = Messages.load(Language.ENGLISH);
  private final FakeEventSource source =
      new FakeEventSource().with(FAIR, TRAIN).with(SEEDS, CALL, BOOK, PARCEL, WATERED);

  private EventRows rows(NamedSpan span, NamedGroup group) {
    return new EventRows(
        new ViewPreferences(
            "view",
            Optional.empty(),
            List.of(
                new ViewPreferences.Block(
                    "", "", Optional.of(span), group, List.of(), List.of(), Optional.empty()))),
        AgendaPreferences.DEFAULTS,
        TODAY,
        messages,
        TODAY);
  }

  private AgendaList in(EventRows rows, Rule rule, ListItem... lines) {
    Days days = rows.days().orElseThrow();
    return rows.in(
        new AgendaList(List.of(lines)),
        source.between(days.first(), days.last()),
        DayReminders.Known.of(source, days.first(), days.last(), TODAY, rule));
  }

  private static List<String> words(AgendaList list) {
    return list.items().stream()
        .map(item ->
            switch (item) {
              case GroupTitle title -> title.name() + ": " + title.count();
              case EventRow row -> "~ " + row.time() + " " + row.title();
              case ReminderRow row -> "o " + row.time() + "|" + row.title() + "|" + row.lateness();
              case EntryRow row -> row.plainTitle();
              default -> item.toString();
            })
        .toList();
  }

  private static GroupTitle title(LocalDate day, int rows) {
    return new GroupTitle(
        0, "day", rows, rows + " entries", Optional.empty(), OptionalInt.empty(), Optional.of(day));
  }

  @Test
  void onADayTheyAreUnderTheEventsAndAboveTheEntriesTheLateOnesLast() {
    assertEquals(
        List.of(
            "~ All day Fair",
            "~ 10:00–11:00 Train",
            "o 14:00|Call|",
            "o |Seeds|",
            "o |Book|3 days ago",
            "Walk"),
        words(in(rows(NamedSpan.DAY, NamedGroup.NONE), Rule.DEFAULT, ENTRY)));
  }

  @Test
  void theRuleSaysWhichOnesADayHas() {
    EventRows rows = rows(NamedSpan.DAY, NamedGroup.NONE);
    source.with(new SystemEvent[0]);
    assertEquals(
        List.of("o 14:00|Call|", "o |Seeds|", "o |Watered|", "Walk"),
        words(in(rows, new Rule(true, 0), ENTRY)));
    assertEquals(
        List.of("o 14:00|Call|", "o |Seeds|", "Walk"), words(in(rows, new Rule(false, 2), ENTRY)));
  }

  /** One that is late is under its own day too, as in the calendar. */
  @Test
  void underTheTitlesOfDaysEachIsCountedApart() {
    assertEquals(
        List.of(
            "day: 1 system reminder",
            "day: 1 entry, 2 system events, 3 system reminders",
            "~ All day Fair",
            "~ 10:00–11:00 Train",
            "o 14:00|Call|",
            "o |Seeds|",
            "o |Book|3 days ago",
            "Walk",
            "day: 1 system reminder",
            "o 9:00|Parcel|"),
        words(in(rows(NamedSpan.MONTH, NamedGroup.DAY), Rule.DEFAULT, title(TODAY, 1), ENTRY))
            .stream()
            .map(line -> line.contains("2026: ") ? "day" + line.substring(line.indexOf(":")) : line)
            .filter(line -> !line.equals("o 8:00|Book|"))
            .toList());
  }

  @Test
  void whereNoTitleSaysTheDayEachIsThereOnceWithItsDate() {
    source.with(new SystemEvent[0]);
    assertEquals(
        List.of(
            "o 11 Mar 14:00|Call|",
            "o 11 Mar|Seeds|",
            "o 12 Mar 9:00|Parcel|",
            "o |Book|3 days ago",
            "Walk"),
        words(in(rows(NamedSpan.MONTH, NamedGroup.NONE), Rule.DEFAULT, ENTRY)));
    assertEquals(
        List.of(
            "o 8 Mar 8:00|Book|",
            "o 11 Mar 14:00|Call|",
            "o 11 Mar|Seeds|",
            "o 12 Mar 9:00|Parcel|",
            "Walk"),
        words(in(rows(NamedSpan.MONTH, NamedGroup.NONE), new Rule(false, 0), ENTRY)));
  }

  @Test
  void withNothingTheListIsTheSame() {
    source.clear();
    EventRows rows = rows(NamedSpan.DAY, NamedGroup.NONE);
    AgendaList list = new AgendaList(List.of(ENTRY));
    assertSame(list, rows.in(list, List.of(), DayReminders.Known.NONE));
    assertSame(
        list,
        rows.in(list, List.of(), DayReminders.Known.of(source, TODAY, TODAY, TODAY, Rule.DEFAULT)));
  }

  /** The keyboard, the selection of everything and the commands go by this. */
  @Test
  void noneIsARow() {
    AgendaList list = in(rows(NamedSpan.DAY, NamedGroup.NONE), new Rule(true, 30), ENTRY);
    assertEquals(1, list.rows());
    assertEquals(list.size() - 1, list.nextRow(0, 1));
    for (int i = 0; i < list.size() - 1; i++) {
      assertFalse(list.isRow(i));
    }
    assertEquals(1, Selection.NONE.all(list).size());
  }

  @Test
  void aRowNamesTheFirstCalendarAndSaysHowManyMoreThereAre() {
    List<FoundIn> others =
        List.of(
            new FoundIn("Work", Optional.of("Office"), Optional.of("#ff2968")),
            new FoundIn("Club", Optional.empty(), Optional.empty()));
    source.with(TRAIN.withAlso(others.subList(0, 1)), FAIR).with(CALL.withAlso(others), SEEDS);
    List<ListItem> items = in(rows(NamedSpan.DAY, NamedGroup.NONE), Rule.DEFAULT).items();
    EventRow fair = (EventRow) items.get(0);
    EventRow train = (EventRow) items.get(1);
    ReminderRow call = (ReminderRow) items.get(2);
    ReminderRow seeds = (ReminderRow) items.get(3);
    assertEquals(new CalendarsShort("Town", ""), fair.calendar());
    assertEquals("", fair.calendars());
    assertEquals(new CalendarsShort("Town", "+1"), train.calendar());
    assertEquals("Town, Work", train.calendars());
    assertEquals(new CalendarsShort("House", "+2"), call.calendar());
    assertEquals("House, Work, Club", call.calendars());
    assertEquals(new CalendarsShort("Errands", ""), seeds.calendar());
    assertEquals("", seeds.calendars());
    assertTrue(train.description().contains("“Town” and “Work”"));
    assertTrue(call.description().contains("lists “House”, “Work” and “Club”"));
  }

  /** What they say never reaches a log. */
  @Test
  void theDescriptionOfARowSaysNothingOfIt() {
    for (ListItem item : in(rows(NamedSpan.DAY, NamedGroup.NONE), Rule.DEFAULT).items()) {
      String text = item.toString().toLowerCase(Locale.ROOT);
      for (String word : List.of("call", "seeds", "book", "house", "errands", "train", "town")) {
        assertFalse(text.contains(word), word);
      }
    }
  }
}
