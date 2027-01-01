package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.platform.EventKit.Found;
import orgami.app.platform.EventKit.FoundCalendar;
import orgami.app.platform.EventKit.FoundReminder;
import orgami.app.platform.EventKit.Rgb;
import orgami.app.platform.MacCalendar.Days;
import orgami.app.platform.SystemCalendar.State;

/** What the calendar of macOS decides, without the system: nothing native is called here. */
class MacCalendarTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  /** EventKit as a test wants it. It writes down what it is asked. */
  private static final class FakeKit implements EventKit {
    final Map<String, String> info =
        new HashMap<>(Map.of(MacCalendar.FULL_ACCESS_USAGE, "why", MacCalendar.USAGE, "why"));
    final List<String> calls = new ArrayList<>();
    final List<Found> events = new ArrayList<>();
    long status = 3;
    long afterAsking = 3;
    Optional<RuntimeException> failure = Optional.empty();
    final List<FoundCalendar> calendars = new ArrayList<>();
    Optional<Throwable> calendarFailure = Optional.empty();
    List<EventKitNames> missing = List.of();
    int questionsOfNames;
    final Map<Integer, Long> unanswered = new HashMap<>();
    Runnable changed = () -> {};

    @Override
    public Optional<String> info(String key) {
      return Optional.ofNullable(info.get(key));
    }

    /** It is not in the calls: {@link #questionsOfNames} counts it. */
    @Override
    public List<EventKitNames> missing() {
      questionsOfNames++;
      return missing;
    }

    @Override
    public Map<Integer, Long> unanswered() {
      return unanswered;
    }

    @Override
    public long status(Entity entity) {
      assertSame(Entity.EVENTS, entity);
      calls.add("status");
      return status;
    }

    @Override
    public void watch(Runnable action) {
      calls.add("watch");
      changed = action;
    }

    @Override
    public void ask(Entity entity, Duration limit) {
      assertSame(Entity.EVENTS, entity);
      calls.add("ask");
      status = afterAsking;
    }

    @Override
    public void renew() {
      calls.add("renew");
    }

    @Override
    public List<FoundCalendar> calendars(Entity entity) {
      assertSame(Entity.EVENTS, entity);
      calls.add("calendars");
      switch (calendarFailure.orElse(null)) {
        case null -> {}
        case RuntimeException e -> throw e;
        case Error e -> throw e;
        case Throwable e -> throw new AssertionError(e);
      }
      return calendars;
    }

    /** As the system: what touches the time, its ends included. */
    @Override
    public void read(Instant start, Instant end, Consumer<Found> consumer) {
      calls.add("read");
      failure.ifPresent(e -> {
        throw e;
      });
      events.stream()
          .filter(event ->
              event.end() >= start.getEpochSecond() && event.start() <= end.getEpochSecond())
          .forEach(consumer);
    }

    @Override
    public void readReminders(Duration limit, Consumer<FoundReminder> consumer) {
      throw new AssertionError("the reminders are of another permission");
    }

    @Override
    public void close() {
      calls.add("close");
    }
  }

  private final FakeKit kit = new FakeKit();
  private final MacCalendar calendar = new MacCalendar(kit, () -> PARIS);

  private static double seconds(String instant) {
    return Instant.parse(instant).getEpochSecond();
  }

  private static double seconds(LocalDateTime time) {
    return time.atZone(PARIS).toEpochSecond();
  }

  private static Found timed(String title, double start, double end) {
    return new Found(title, start, end, false, "Home", Optional.empty(), Optional.empty());
  }

  private static Found allDay(double start, double end) {
    return new Found("Fair", start, end, true, "Home", Optional.empty(), Optional.empty());
  }

  // --- Before anything -------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "why, why, true",
    "why, , false",
    ", why, false",
    ", , false",
    "' ', why, false",
    "why, '', false",
  })
  void onlyAnApplicationThatSaysWhyAsksTheSystem(String fullAccess, String access, boolean may) {
    assertEquals(
        may,
        MacCalendar.mayAskTheSystem(Optional.ofNullable(fullAccess), Optional.ofNullable(access)));

    kit.info.put(MacCalendar.FULL_ACCESS_USAGE, fullAccess);
    kit.info.put(MacCalendar.USAGE, access);
    assertEquals(may ? State.ALLOWED : State.NOT_AVAILABLE, calendar.open(true));
    assertEquals(may, !kit.calls.isEmpty());
    calendar.close();
    assertEquals(may, kit.calls.contains("close"));
  }

  @ParameterizedTest
  @CsvSource({
    "0, NOT_ASKED",
    "1, REFUSED",
    "2, REFUSED",
    "3, ALLOWED",
    "4, REFUSED",
    "5, REFUSED",
    "-1, REFUSED",
    "4294967299, REFUSED",
  })
  void eachStatusOfTheSystemIsAState(long status, State state) {
    assertEquals(state, MacCalendar.state(status));
  }

  @Test
  void withANameMissingNothingMoreIsCalled() {
    kit.missing = List.of(EventKitNames.STORE_EVENTS, EventKitNames.STORE_CALENDARS);
    assertEquals(OptionalInt.empty(), calendar.missingName());
    assertEquals(State.NOT_AVAILABLE, calendar.open(true));
    assertEquals(OptionalInt.of(105), calendar.missingName());
    assertEquals(State.NOT_AVAILABLE, calendar.open(false));
    assertEquals(List.of(), calendar.calendars());
    calendar.close();
    assertEquals(State.NOT_AVAILABLE, calendar.open(true));

    assertEquals(List.of(), kit.calls);
    assertEquals(1, kit.questionsOfNames);
  }

  @Test
  void theNamesAreAskedForOnceAndOnlyByAnApplicationThatMayAsk() {
    kit.info.remove(MacCalendar.USAGE);
    calendar.open(true);
    assertEquals(0, kit.questionsOfNames);

    kit.info.put(MacCalendar.USAGE, "why");
    calendar.open(false);
    calendar.close();
    calendar.open(false);
    assertEquals(1, kit.questionsOfNames);
    assertEquals(OptionalInt.empty(), calendar.missingName());
  }

  // --- Access ----------------------------------------------------------------

  @Test
  void theUserIsAskedOnlyIfThatIsAllowed() {
    kit.status = 0;
    assertEquals(State.NOT_ASKED, calendar.open(false));
    assertEquals(List.of("status"), kit.calls);

    kit.calls.clear();
    assertEquals(State.ALLOWED, calendar.open(true));
    assertEquals(List.of("status", "watch", "ask", "status", "renew"), kit.calls);

    kit.calls.clear();
    assertEquals(State.ALLOWED, calendar.open(true));
    assertEquals(List.of("status"), kit.calls);
  }

  @Test
  void anAnswerAfterItsTimeComesAsAChange() {
    kit.status = 0;
    kit.afterAsking = 0;
    List<String> told = new ArrayList<>();
    calendar.setOnChange(() -> told.add("change"));
    assertEquals(State.NOT_ASKED, calendar.open(true));

    kit.status = 3;
    kit.changed.run();
    assertEquals(1, told.size());
    assertEquals(State.ALLOWED, calendar.open(false));
    assertEquals("renew", kit.calls.getLast());
  }

  @Test
  void whoRefusedIsNotAskedAndIsHeardLater() {
    kit.status = 2;
    assertEquals(State.REFUSED, calendar.open(true));
    assertEquals(List.of("status", "watch"), kit.calls);
    kit.status = 3;
    assertEquals(State.ALLOWED, calendar.open(false));
    assertEquals(List.of("status", "watch", "status", "renew"), kit.calls);
  }

  @Test
  void nothingIsToldAfterTheEndAndItCanBeginAgain() {
    List<String> told = new ArrayList<>();
    calendar.setOnChange(() -> told.add("change"));
    calendar.close();
    assertEquals(List.of(), kit.calls);

    calendar.open(false);
    kit.changed.run();
    assertEquals(1, told.size());
    calendar.close();
    kit.changed.run();
    assertEquals(1, told.size());

    calendar.open(false);
    kit.changed.run();
    assertEquals(2, told.size());
    assertEquals(List.of("status", "watch", "close", "status", "watch"), kit.calls);
  }

  // --- Reading ---------------------------------------------------------------

  @Test
  void manyYearsAreReadInPiecesWithoutAGap() {
    LocalDate last = DAY.plusYears(9);
    List<Days> pieces = MacCalendar.pieces(DAY, last);

    assertEquals(3, pieces.size());
    assertEquals(DAY, pieces.getFirst().first());
    assertEquals(last, pieces.getLast().last());
    for (int i = 0; i < pieces.size(); i++) {
      Days days = pieces.get(i);
      assertEquals(i == 0, days.isFirst());
      assertTrue(ChronoUnit.DAYS.between(days.first(), days.last()) < 4 * 365);
      if (i > 0) {
        assertEquals(pieces.get(i - 1).last().plusDays(1), days.first());
      }
    }
    assertEquals(List.of(new Days(DAY, DAY, true)), MacCalendar.pieces(DAY, DAY));
    LocalDate whole = DAY.plusDays(4 * 365 - 1);
    assertEquals(List.of(new Days(DAY, whole, true)), MacCalendar.pieces(DAY, whole));
    assertEquals(2, MacCalendar.pieces(DAY, whole.plusDays(1)).size());
    assertEquals(List.of(), MacCalendar.pieces(DAY, DAY.minusDays(1)));
  }

  /** The system gives what lies over the end of a piece twice, and what only touches the days. */
  @Test
  void eachEventIsThereOnceAndOnItsDays() throws IOException {
    LocalDateTime seam = DAY.plusDays(4 * 365).atStartOfDay();
    LocalDate last = DAY.plusYears(5);
    kit.events.add(
        timed("Before", seconds(DAY.minusDays(1).atTime(22, 0)), seconds(DAY.atStartOfDay())));
    kit.events.add(
        timed("Into", seconds(DAY.minusDays(1).atTime(22, 0)), seconds(DAY.atTime(1, 0))));
    kit.events.add(timed("Over", seconds(seam.minusHours(1)), seconds(seam.plusHours(1))));
    kit.events.add(timed("At", seconds(seam), seconds(seam.plusHours(1))));
    kit.events.add(timed("Always", seconds(DAY.minusYears(1).atStartOfDay()), 4e9));
    kit.events.add(
        timed(
            "After",
            seconds(last.plusDays(1).atStartOfDay()),
            seconds(last.plusDays(1).atTime(1, 0))));

    assertEquals(
        List.of("Into", "Over", "Always", "At"),
        calendar.events(DAY, last).stream().map(SystemEvent::title).toList());
    assertEquals(List.of("read", "read"), kit.calls);
  }

  @Test
  void aFailureSaysNothingOfTheEvents() {
    kit.failure = Optional.of(new IllegalStateException("native call"));
    IOException failure =
        assertThrows(IOException.class, () -> calendar.events(DAY, DAY.plusDays(1)));
    assertSame(kit.failure.get(), failure.getCause());

    Found found = new Found("Zqx", 0, 0, false, "Zqx", Optional.empty(), Optional.of("Zqx"));
    StringWriter trace = new StringWriter();
    failure.printStackTrace(new PrintWriter(trace, true));
    assertFalse((found + trace.toString()).contains("Zqx"));
  }

  @Test
  void theCalendarsAreThoseOfTheSystem() {
    kit.calendars.add(
        new FoundCalendar("Home", Optional.of(new Rgb(0, 0, 1)), Optional.of("Cloud")));
    kit.calendars.add(new FoundCalendar("", Optional.empty(), Optional.empty()));
    assertEquals(List.of(), calendar.calendars());
    assertEquals(List.of(), kit.calls);

    calendar.open(false);
    assertEquals(
        List.of(
            new CalendarInfo(
                "Home",
                Optional.of("Cloud"),
                Optional.of("#0000ff"),
                CalendarInfo.Kind.EVENTS,
                CalendarInfo.Origin.SYSTEM),
            new CalendarInfo(
                "",
                Optional.empty(),
                Optional.empty(),
                CalendarInfo.Kind.EVENTS,
                CalendarInfo.Origin.SYSTEM)),
        calendar.calendars());
    calendar.close();
    assertEquals(List.of(), calendar.calendars());
    assertEquals(0, calendar.failedCalendarReadings());
  }

  @Test
  void calendarsThatCannotBeReadLeaveTheEvents() throws IOException {
    kit.events.add(timed("Walk", seconds(DAY.atTime(9, 0)), seconds(DAY.atTime(10, 0))));
    calendar.open(false);
    for (Throwable failure :
        List.of(new IllegalStateException("native call"), new LinkageError())) {
      kit.calendarFailure = Optional.of(failure);
      assertEquals(List.of(), calendar.calendars());
      assertEquals(1, calendar.events(DAY, DAY).size());
      assertEquals(State.ALLOWED, calendar.open(false));
    }
    // None because of a failure is not none.
    assertEquals(2, calendar.failedCalendarReadings());
    kit.calendarFailure = Optional.empty();
    assertEquals(List.of(), calendar.calendars());
    assertEquals(2, calendar.failedCalendarReadings());
    assertEquals(0, SystemCalendar.NONE.failedCalendarReadings());
  }

  @Test
  void whatWasNotAnsweredIsToldByItsNumber() {
    kit.unanswered.put(EventKitNames.EVENT_NOTES.number(), 3L);
    assertEquals(Map.of(206, 3L), calendar.unansweredNames());
    assertEquals(Map.of(), SystemCalendar.NONE.unansweredNames());
    assertEquals(OptionalInt.empty(), SystemCalendar.NONE.missingName());
  }

  // --- Times -----------------------------------------------------------------

  /** The clock goes from 2:00 to 3:00 on 31 March 2024, and from 3:00 to 2:00 on 27 October. */
  @ParameterizedTest
  @CsvSource({
    "2024-03-31T00:30:00Z, 2024-03-31T01:30:00Z, 2024-03-31T01:30, 2024-03-31T03:30",
    "2024-10-26T23:30:00Z, 2024-10-27T01:30:00Z, 2024-10-27T01:30, 2024-10-27T02:30",
    // It takes half an hour, and ends before it begins by the clock on the wall.
    "2024-10-27T00:45:00Z, 2024-10-27T01:15:00Z, 2024-10-27T02:45, 2024-10-27T02:45",
  })
  void timesAreThoseOfTheClockOnTheWall(
      String start, String end, LocalDateTime first, LocalDateTime last) {
    SystemEvent event = MacCalendar.event(timed("Walk", seconds(start), seconds(end)), PARIS);
    assertEquals(first, event.start());
    assertEquals(last, event.end());
    assertFalse(event.allDay());
  }

  @ParameterizedTest
  @CsvSource({
    // In the last second of its day, at the midnight after it, and without a length.
    "2024-03-31T00:00, 2024-03-31T23:59:59, 2024-03-31",
    "2024-10-27T00:00, 2024-10-28T00:00, 2024-10-27",
    "2024-10-27T00:00, 2024-10-29T23:59:59, 2024-10-29",
    "2024-10-27T00:00, 2024-10-27T00:00, 2024-10-27",
  })
  void wholeDaysStayWhole(LocalDateTime start, LocalDateTime end, LocalDate last) {
    SystemEvent event = MacCalendar.event(allDay(seconds(start), seconds(end)), PARIS);
    assertTrue(event.allDay());
    assertEquals(start.toLocalDate(), event.firstDay());
    assertEquals(last, event.lastDay());
  }

  @Test
  void theRestIsTakenAsItIs() {
    SystemEvent event =
        MacCalendar.event(
            new Found(
                "Walk",
                -0.4,
                -10,
                false,
                "Home",
                Optional.of(new Rgb(0.1058, 0.6784, 0.9725)),
                Optional.of("Park")),
            ZoneOffset.UTC);
    assertEquals(
        SystemEvent.timed(
            "Walk",
            LocalDateTime.of(1969, 12, 31, 23, 59),
            LocalDateTime.of(1969, 12, 31, 23, 59),
            "Home",
            Optional.of("#1badf8"),
            Optional.of("Park")),
        event);
  }

  @ParameterizedTest
  @CsvSource({"true", "false"})
  void theAccountTheNotesAndTheAddressGoWithAnEvent(boolean allDay) {
    SystemEvent event =
        MacCalendar.event(
            new Found(
                "Walk",
                0,
                60,
                allDay,
                "Home",
                Optional.empty(),
                Optional.empty(),
                Optional.of("Cloud"),
                Optional.of("Bring bread\nand water"),
                Optional.of("https://example.org/walk")),
            ZoneOffset.UTC);
    assertEquals(Optional.of("Cloud"), event.account());
    assertEquals(Optional.of("Bring bread\nand water"), event.notes());
    assertEquals(Optional.of("https://example.org/walk"), event.address());
    assertEquals(allDay, event.allDay());
  }

  @ParameterizedTest
  @CsvSource({
    "0, 0, 0, #000000",
    "1, 1, 1, #ffffff",
    "-0.01, 0.5, 1.02, #0080ff",
    "NaN, 0, 0, ",
    "0, Infinity, 0, ",
  })
  void aColourIsWrittenInHexadecimal(double red, double green, double blue, String text) {
    assertEquals(Optional.ofNullable(text), MacCalendar.color(new Rgb(red, green, blue)));
  }
}
