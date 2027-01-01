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
import java.time.LocalTime;
import java.time.ZoneId;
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
import orgami.app.platform.EventKit.Due;
import orgami.app.platform.EventKit.Found;
import orgami.app.platform.EventKit.FoundCalendar;
import orgami.app.platform.EventKit.FoundReminder;
import orgami.app.platform.EventKit.Rgb;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemReminder.Priority;

/** What the reminders of macOS decide, without the system: nothing native is called here. */
class MacRemindersTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);
  private static final long NONE = Due.UNDEFINED;

  /** EventKit for one permission, as a test wants it. It writes down what it is asked. */
  private static final class FakeKit implements EventKit {
    final Entity entity;
    final Map<String, String> info = new HashMap<>();
    final List<String> calls = new ArrayList<>();
    final List<FoundReminder> reminders = new ArrayList<>();
    final List<FoundCalendar> calendars = new ArrayList<>();
    final Map<Integer, Long> unanswered = new HashMap<>();
    long status = 3;
    long afterAsking = 3;
    Optional<RuntimeException> failure = Optional.empty();
    boolean calendarsFail;
    List<EventKitNames> missing = List.of();
    int questionsOfNames;
    Runnable changed = () -> {};

    FakeKit(Entity entity, String... keys) {
      this.entity = entity;
      for (String key : keys) {
        info.put(key, "why");
      }
    }

    @Override
    public Optional<String> info(String key) {
      return Optional.ofNullable(info.get(key));
    }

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
    public long status(Entity asked) {
      assertSame(entity, asked);
      calls.add("status");
      return status;
    }

    @Override
    public void watch(Runnable action) {
      calls.add("watch");
      changed = action;
    }

    @Override
    public void ask(Entity asked, Duration limit) {
      assertSame(entity, asked);
      calls.add("ask");
      status = afterAsking;
    }

    @Override
    public void renew() {
      calls.add("renew");
    }

    @Override
    public List<FoundCalendar> calendars(Entity asked) {
      assertSame(entity, asked);
      calls.add("calendars");
      if (calendarsFail) {
        throw new LinkageError();
      }
      return calendars;
    }

    @Override
    public void read(Instant start, Instant end, Consumer<Found> consumer) {
      assertSame(Entity.EVENTS, entity);
      calls.add("read");
    }

    /** It fails as the system does that gives nothing in time, or nil. */
    @Override
    public void readReminders(Duration limit, Consumer<FoundReminder> consumer) {
      assertSame(Entity.REMINDERS, entity);
      assertTrue(limit.isPositive() && limit.compareTo(Duration.ofMinutes(1)) <= 0);
      calls.add("readReminders");
      failure.ifPresent(e -> {
        throw e;
      });
      reminders.forEach(consumer);
    }

    @Override
    public void close() {
      calls.add("close");
    }
  }

  private final FakeKit kit =
      new FakeKit(EventKit.Entity.REMINDERS, MacReminders.FULL_ACCESS_USAGE, MacReminders.USAGE);
  private final MacReminders reminders = new MacReminders(kit, () -> PARIS);

  private static FoundReminder found(
      String title, Optional<Due> due, boolean done, Optional<Double> doneAt, long priority) {
    return new FoundReminder(
        title,
        due,
        done,
        doneAt,
        priority,
        "Errands",
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  private static FoundReminder open(String title, Due due) {
    return found(title, Optional.of(due), false, Optional.empty(), 0);
  }

  private static FoundReminder done(String title, String instant) {
    return found(
        title,
        Optional.empty(),
        true,
        Optional.ofNullable(instant).map(at -> (double) Instant.parse(at).getEpochSecond()),
        0);
  }

  private List<String> titles(LocalDate doneSince) throws IOException {
    return reminders.reminders(doneSince).stream().map(SystemReminder::title).toList();
  }

  // --- Before anything -------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"why, why, true", "why, , false", ", why, false", "' ', why, false"})
  void onlyAnApplicationThatSaysWhyAsksTheSystem(String fullAccess, String access, boolean may) {
    kit.info.put(MacReminders.FULL_ACCESS_USAGE, fullAccess);
    kit.info.put(MacReminders.USAGE, access);
    // Those of the calendars are for the calendars.
    kit.info.put(MacCalendar.FULL_ACCESS_USAGE, "why");
    kit.info.put(MacCalendar.USAGE, "why");
    assertEquals(may ? State.ALLOWED : State.NOT_AVAILABLE, reminders.open(true));
    assertEquals(may, !kit.calls.isEmpty());
    assertEquals(may ? 1 : 0, kit.questionsOfNames);
    reminders.close();
    assertEquals(may, kit.calls.contains("close"));
  }

  @Test
  void withANameMissingNothingMoreIsCalled() {
    kit.missing = List.of(EventKitNames.STORE_REMINDERS, EventKitNames.PARTS_DAY);
    assertEquals(OptionalInt.empty(), reminders.missingName());
    assertEquals(State.NOT_AVAILABLE, reminders.open(true));
    assertEquals(State.NOT_AVAILABLE, reminders.open(false));
    assertEquals(OptionalInt.of(109), reminders.missingName());
    assertEquals(List.of(), reminders.calendars());
    reminders.close();
    assertEquals(List.of(), kit.calls);
    assertEquals(1, kit.questionsOfNames);
  }

  // --- Access ----------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"0, NOT_ASKED", "1, REFUSED", "2, REFUSED", "3, ALLOWED", "4, REFUSED"})
  void eachStatusOfTheSystemIsAState(long status, State state) {
    kit.status = status;
    assertEquals(state, reminders.open(false));
    assertFalse(kit.calls.contains("ask"));
  }

  @Test
  void theUserIsAskedOnlyIfThatIsAllowed() {
    kit.status = 0;
    assertEquals(State.NOT_ASKED, reminders.open(false));
    assertEquals(List.of("status"), kit.calls);

    kit.calls.clear();
    assertEquals(State.ALLOWED, reminders.open(true));
    assertEquals(List.of("status", "watch", "ask", "status", "renew"), kit.calls);

    kit.calls.clear();
    assertEquals(State.ALLOWED, reminders.open(true));
    assertEquals(List.of("status"), kit.calls);
  }

  @Test
  void aRefusalIsHeardAndSoIsALaterPermission() {
    kit.status = 0;
    kit.afterAsking = 2;
    assertEquals(State.REFUSED, reminders.open(true));
    assertEquals(State.REFUSED, reminders.open(true));
    assertEquals(1, kit.calls.stream().filter("ask"::equals).count());
    kit.status = 3;
    assertEquals(State.ALLOWED, reminders.open(false));
    assertEquals("renew", kit.calls.getLast());
  }

  @Test
  void anAnswerAfterItsTimeComesAsAChange() {
    kit.status = 0;
    kit.afterAsking = 0;
    List<String> told = new ArrayList<>();
    reminders.setOnChange(() -> told.add("change"));
    assertEquals(State.NOT_ASKED, reminders.open(true));

    kit.status = 3;
    kit.changed.run();
    assertEquals(1, told.size());
    assertEquals(State.ALLOWED, reminders.open(false));
    assertEquals("renew", kit.calls.getLast());
  }

  @Test
  void nothingIsToldAfterTheEndAndItCanBeginAgain() {
    List<String> told = new ArrayList<>();
    reminders.setOnChange(() -> told.add("change"));
    reminders.close();
    assertEquals(List.of(), kit.calls);

    reminders.open(false);
    kit.changed.run();
    reminders.close();
    kit.changed.run();
    assertEquals(1, told.size());
    reminders.open(false);
    kit.changed.run();
    assertEquals(2, told.size());
    assertEquals(List.of("status", "watch", "close", "status", "watch"), kit.calls);
  }

  /** Each has its own permission, its own end and its own failure. */
  @Test
  void theEventsAndTheRemindersDoNotDependOnOneAnother() throws IOException {
    FakeKit events =
        new FakeKit(EventKit.Entity.EVENTS, MacCalendar.FULL_ACCESS_USAGE, MacCalendar.USAGE);
    MacCalendar calendar = new MacCalendar(events, () -> PARIS);
    kit.reminders.add(open("Milk", new Due(2024, 2, 29, NONE, NONE)));
    List<String> told = new ArrayList<>();
    calendar.setOnChange(() -> told.add("events"));
    reminders.setOnChange(() -> told.add("reminders"));

    events.status = 2;
    assertEquals(State.REFUSED, calendar.open(false));
    assertEquals(State.ALLOWED, reminders.open(false));
    events.status = 3;
    assertEquals(State.ALLOWED, calendar.open(false));

    calendar.close();
    assertFalse(kit.calls.contains("close"));
    assertEquals(List.of("Milk"), titles(DAY));
    kit.changed.run();
    assertEquals(List.of("reminders"), told);

    calendar.open(false);
    reminders.close();
    assertEquals(1, events.calls.stream().filter("close"::equals).count());
    assertEquals(List.of(), calendar.events(DAY, DAY));
    events.changed.run();
    assertEquals(List.of("reminders", "events"), told);
  }

  // --- Reading ---------------------------------------------------------------

  @Test
  void thoseNotDoneAreThereAndThoseDoneLately() throws IOException {
    kit.reminders.add(open("Milk", new Due(2020, 1, 1, NONE, NONE)));
    kit.reminders.add(found("Someday", Optional.empty(), false, Optional.empty(), 0));
    // It is the 29th in Paris, and still the 28th in Greenwich.
    kit.reminders.add(done("At midnight", "2024-02-28T23:00:00Z"));
    kit.reminders.add(done("Before it", "2024-02-28T22:59:59Z"));
    kit.reminders.add(done("No day", null));

    assertEquals(List.of("Milk", "Someday", "At midnight"), titles(DAY));
    assertEquals(List.of("Milk", "Someday", "At midnight", "Before it"), titles(DAY.minusDays(1)));
    SystemReminder last = reminders.reminders(DAY).getLast();
    assertTrue(last.done());
    assertEquals(Optional.of(DAY), last.doneOn());
  }

  /** The system gives them too late, or not at all: this is the failure that it ends in. */
  @Test
  void aFailureIsNoEmptyListAndSaysNothingOfTheReminders() throws IOException {
    kit.reminders.add(open("Zqx", new Due(2024, 2, 29, NONE, NONE)));
    kit.failure = Optional.of(new IllegalStateException("no reminders in time"));
    IOException failure = assertThrows(IOException.class, () -> reminders.reminders(DAY));
    assertSame(kit.failure.get(), failure.getCause());
    StringWriter trace = new StringWriter();
    failure.printStackTrace(new PrintWriter(trace, true));
    assertFalse((kit.reminders + trace.toString()).contains("Zqx"));

    kit.failure = Optional.empty();
    assertEquals(List.of("Zqx"), titles(DAY));
  }

  @Test
  void theListsAreThoseOfTheSystem() throws IOException {
    kit.calendars.add(
        new FoundCalendar("Errands", Optional.of(new Rgb(0, 0, 1)), Optional.of("Cloud")));
    assertEquals(List.of(), reminders.calendars());
    assertEquals(List.of(), kit.calls);

    reminders.open(false);
    assertEquals(
        List.of(
            new CalendarInfo(
                "Errands",
                Optional.of("Cloud"),
                Optional.of("#0000ff"),
                CalendarInfo.Kind.REMINDERS,
                CalendarInfo.Origin.SYSTEM)),
        reminders.calendars());

    assertEquals(0, reminders.failedCalendarReadings());
    kit.calendarsFail = true;
    kit.reminders.add(open("Milk", new Due(2024, 2, 29, NONE, NONE)));
    assertEquals(List.of(), reminders.calendars());
    assertEquals(1, reminders.failedCalendarReadings());
    assertEquals(0, SystemReminders.NONE.failedCalendarReadings());
    assertEquals(List.of("Milk"), titles(DAY));
  }

  @Test
  void whatWasNotAnsweredIsToldByItsNumber() {
    kit.unanswered.put(EventKitNames.REMINDER_NOTES.number(), 3L);
    assertEquals(Map.of(502, 3L), reminders.unansweredNames());
    assertEquals(Map.of(), SystemReminders.NONE.unansweredNames());
    assertEquals(OptionalInt.empty(), SystemReminders.NONE.missingName());
  }

  // --- One reminder ----------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "2024, 2, 29, 9, 30, 2024-02-29, 09:30",
    "2024, 2, 29, 0, 0, 2024-02-29, 00:00",
    "2024, 2, 29, , , 2024-02-29, ",
    "2024, 2, 29, 9, , 2024-02-29, ",
    "2024, 2, 29, , 30, 2024-02-29, ",
    "2024, 2, 29, 24, 0, 2024-02-29, ",
    // No day, hence no time.
    ", 2, 29, 9, 30, , ",
    "2024, , 29, 9, 30, , ",
    "2024, 2, , 9, 30, , ",
    "2023, 2, 29, 9, 30, , ",
    "4294969320, 2, 29, 9, 30, , ",
  })
  void theDateIsThatOfItsParts(
      Long year, Long month, Long day, Long hour, Long minute, LocalDate due, LocalTime time) {
    Due parts = new Due(part(year), part(month), part(day), part(hour), part(minute));
    SystemReminder reminder = MacReminders.reminder(open("Milk", parts), PARIS);
    assertEquals(Optional.ofNullable(due), reminder.due());
    assertEquals(Optional.ofNullable(time), reminder.time());
    assertFalse(reminder.done());
  }

  private static long part(Long value) {
    return value == null ? Due.UNDEFINED : value;
  }

  @Test
  void aReminderMayHaveNoDateAndBeDoneOnNoDay() {
    SystemReminder undated =
        MacReminders.reminder(found("Milk", Optional.empty(), false, Optional.empty(), 0), PARIS);
    assertEquals(SystemReminder.undated("Milk", "Errands"), undated);
    for (Optional<Double> at : List.of(Optional.<Double>empty(), Optional.of(Double.NaN))) {
      assertEquals(
          undated.withDone(Optional.empty()),
          MacReminders.reminder(found("Milk", Optional.empty(), true, at, 0), PARIS));
    }
  }

  @ParameterizedTest
  @CsvSource({
    "0, NONE",
    "1, HIGH",
    "4, HIGH",
    "5, MEDIUM",
    "6, LOW",
    "9, LOW",
    "10, NONE",
    "-1, NONE",
  })
  void aPriorityIsOneOfFour(long number, Priority priority) {
    assertEquals(
        priority,
        MacReminders.reminder(
                found("Milk", Optional.empty(), false, Optional.empty(), number), PARIS)
            .priority());
  }

  @Test
  void theListTheNotesAndTheAddressGoWithIt() {
    SystemReminder reminder =
        MacReminders.reminder(
            new FoundReminder(
                "Milk",
                Optional.empty(),
                false,
                Optional.empty(),
                0,
                "Errands",
                Optional.of(new Rgb(0.1058, 0.6784, 0.9725)),
                Optional.of("Cloud"),
                Optional.of("Two\nbottles"),
                Optional.of("https://example.org/milk")),
            PARIS);
    assertEquals(
        SystemReminder.undated("Milk", "Errands")
            .withColor(Optional.of("#1badf8"))
            .withAccount(Optional.of("Cloud"))
            .withNotes(Optional.of("Two\nbottles"))
            .withAddress(Optional.of("https://example.org/milk")),
        reminder);
  }
}
