package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminder.Priority;

/**
 * The items that are one in several calendars. That an event is never one with a reminder needs no
 * test: they are merged by two methods, neither of which can be given both.
 */
class SameItemsTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  /** From nine to ten. */
  private static SystemEvent event(String title, String calendar) {
    return SystemEvent.timed(
        title, DAY.atTime(9, 0), DAY.atTime(10, 0), calendar, Optional.empty(), Optional.empty());
  }

  private static SystemEvent whole(String title, String calendar) {
    return SystemEvent.allDay(title, DAY, DAY, calendar, Optional.empty(), Optional.empty());
  }

  private static FoundIn in(String calendar) {
    return new FoundIn(calendar, Optional.empty(), Optional.empty());
  }

  private static void assertOne(SystemEvent first, SystemEvent second) {
    assertEquals(
        List.of(first.withAlso(second.calendars())),
        SameItems.events(List.of(List.of(first), List.of(second))));
  }

  private static void assertTwo(SystemEvent first, SystemEvent second) {
    assertEquals(
        List.of(first, second), SameItems.events(List.of(List.of(first), List.of(second))));
  }

  private static void assertOne(SystemReminder first, SystemReminder second) {
    assertEquals(
        List.of(first.withAlso(second.calendars())),
        SameItems.reminders(List.of(List.of(first), List.of(second))));
  }

  private static void assertTwo(SystemReminder first, SystemReminder second) {
    assertEquals(
        List.of(first, second), SameItems.reminders(List.of(List.of(first), List.of(second))));
  }

  // --- What the same item is --------------------------------------------------

  @Test
  void theSameTitleAtTheSameTime() {
    assertOne(event("Choir", "A"), event("Choir", "B"));
    assertTwo(event("Choir", "A"), event("Chorus", "B"));
  }

  @Test
  void theBlanksOfATitleDoNotCount() {
    assertOne(event("Choir  at\tthe\n hall", "A"), event(" Choir at the hall ", "B"));
    assertOne(event("Choir\u00a0: hall\u00a0", "A"), event("Choir : hall", "B"));
    assertTwo(event("Choir hall", "A"), event("Choirhall", "B"));
  }

  @Test
  void theCaseOfATitleDoesNotCount() {
    assertOne(event("CHOIR of the \u00c9cole", "A"), event("Choir of the \u00e9cole", "B"));
  }

  @Test
  void theFormOfAnAccentDoesNotCount() {
    assertOne(event("Caf\u00e9", "A"), event("Cafe\u0301", "B"));
    assertOne(event("Cafe\u0301", "A"), event("CAF\u00c9", "B"));
    assertTwo(event("Caf\u00e9", "A"), event("Cafe", "B"));
  }

  @Test
  void anotherStartOrAnotherEndIsAnotherItem() {
    SystemEvent event = event("Choir", "A");

    assertTwo(
        event,
        SystemEvent.timed(
            "Choir", DAY.atTime(9, 0), DAY.atTime(10, 1), "B", Optional.empty(), Optional.empty()));
    assertTwo(
        event,
        SystemEvent.timed(
            "Choir",
            DAY.atTime(8, 59),
            DAY.atTime(10, 0),
            "B",
            Optional.empty(),
            Optional.empty()));
  }

  @Test
  void wholeDaysAreNotTheSameAsTheirTimes() {
    SystemEvent timed =
        SystemEvent.timed(
            "Fair",
            DAY.atStartOfDay(),
            DAY.plusDays(1).atStartOfDay(),
            "B",
            Optional.empty(),
            Optional.empty());

    assertOne(whole("Fair", "A"), whole("Fair", "B"));
    assertTwo(whole("Fair", "A"), timed);
  }

  @Test
  void remindersOfOneDayAndOneTime() {
    SystemReminder nine = SystemReminder.at("Bread", DAY.atTime(9, 0), "A");

    assertOne(nine, SystemReminder.at(" BREAD", DAY.atTime(9, 0), "B"));
    assertTwo(nine, SystemReminder.at("Bread", DAY.atTime(9, 1), "B"));
    assertTwo(nine, SystemReminder.at("Bread", DAY.plusDays(1).atTime(9, 0), "B"));
  }

  @Test
  void aReminderWithATimeAndOneWithout() {
    assertTwo(
        SystemReminder.at("Bread", DAY.atStartOfDay(), "A"),
        SystemReminder.onDay("Bread", DAY, "B"));
    assertTwo(SystemReminder.onDay("Bread", DAY, "A"), SystemReminder.undated("Bread", "B"));
  }

  @Test
  void undatedRemindersOfTwoListsAreOne() {
    assertOne(SystemReminder.undated("Bread", "A"), SystemReminder.undated("Bread", "B"));
  }

  @Test
  void aReminderDoneAndOneNot() {
    SystemReminder open = SystemReminder.onDay("Bread", DAY, "A");
    SystemReminder other = SystemReminder.onDay("Bread", DAY, "B");

    assertTwo(open, other.withDone(Optional.of(DAY)));
    // The day it was done does not count.
    assertOne(open.withDone(Optional.of(DAY)), other.withDone(Optional.empty()));
  }

  // --- Across calendars only --------------------------------------------------

  @Test
  void twoAlikeInOneCalendarAreTwo() {
    SystemEvent event = event("Hearing", "A");

    assertEquals(List.of(event, event), SameItems.events(List.of(List.of(event, event))));
  }

  @Test
  void theFirstOfEachCalendarAreOneAndTheSecondAnother() {
    SystemEvent a = event("Hearing", "A");
    SystemEvent b = event("Hearing", "B");

    assertEquals(
        List.of(a.withAlso(List.of(in("B"))), a),
        SameItems.events(List.of(List.of(a, a), List.of(b))));
    assertEquals(
        List.of(a.withAlso(List.of(in("B"))), b),
        SameItems.events(List.of(List.of(a), List.of(b, b))));
    assertEquals(
        List.of(a.withAlso(List.of(in("B"))), a.withAlso(List.of(in("B")))),
        SameItems.events(List.of(List.of(a, b, a, b))));
  }

  @Test
  void oneNameInTwoSourcesIsTwoCalendars() {
    assertOne(event("Choir", "A"), event("Choir", "A"));
    Optional<String> account = Optional.of("Invented");
    assertOne(event("Choir", "A").withAccount(account), event("Choir", "A").withAccount(account));
  }

  @Test
  void oneNameAndOneAccountInOneSourceIsOneCalendar() {
    SystemEvent event = event("Choir", "A").withAccount(Optional.of("Invented"));
    SystemEvent other = event("Choir", "A").withAccount(Optional.of("Other"));

    assertEquals(List.of(event, event), SameItems.events(List.of(List.of(event, event))));
    assertEquals(
        List.of(event.withAlso(other.calendars())),
        SameItems.events(List.of(List.of(event, other))));
  }

  @Test
  void threeCalendars() {
    SystemReminder a = SystemReminder.undated("Bread", "A");
    SystemReminder b = SystemReminder.undated("Bread", "B");
    SystemReminder c = SystemReminder.undated("Bread", "C");

    assertEquals(
        List.of(a.withAlso(List.of(in("C"), in("B")))),
        SameItems.reminders(List.of(List.of(a), List.of(c), List.of(b))));
  }

  // --- What is shown ----------------------------------------------------------

  @Test
  void whatTheFirstLacksIsThatOfTheFirstThatHasIt() {
    SystemEvent first =
        new SystemEvent(
            "choir",
            DAY.atTime(9, 0),
            DAY.atTime(10, 0),
            false,
            "A",
            Optional.of("#102030"),
            Optional.empty(),
            false);
    SystemEvent second =
        SystemEvent.timed(
                "Choir",
                DAY.atTime(9, 0),
                DAY.atTime(10, 0),
                "B",
                Optional.of("#405060"),
                Optional.of("Hall"))
            .withAccount(Optional.of("Invented"));
    SystemEvent third =
        SystemEvent.timed(
                "CHOIR",
                DAY.atTime(9, 0),
                DAY.atTime(10, 0),
                "C",
                Optional.empty(),
                Optional.of("Room"))
            .withNotes(Optional.of("Scores"))
            .withAddress(Optional.of("https://example.org/"));

    SystemEvent one =
        SameItems.events(List.of(List.of(first), List.of(second), List.of(third))).getFirst();

    assertEquals(
        new SystemEvent(
            "choir",
            DAY.atTime(9, 0),
            DAY.atTime(10, 0),
            false,
            "A",
            Optional.of("#102030"),
            Optional.of("Hall"),
            false,
            Optional.empty(),
            Optional.of("Scores"),
            Optional.of("https://example.org/"),
            List.of(new FoundIn("B", Optional.of("Invented"), Optional.of("#405060")), in("C"))),
        one);
  }

  @Test
  void whatTheFirstHasIsKept() {
    SystemReminder first =
        SystemReminder.undated("Bread", "A")
            .withNotes(Optional.of("Brown"))
            .withPriority(Priority.LOW);
    SystemReminder second =
        SystemReminder.undated("Bread", "B")
            .withNotes(Optional.of("White"))
            .withAddress(Optional.of("https://example.org/"))
            .withPriority(Priority.HIGH);

    assertEquals(
        List.of(first.withAddress(Optional.of("https://example.org/")).withAlso(List.of(in("B")))),
        SameItems.reminders(List.of(List.of(first), List.of(second))));
  }

  @Test
  void theOrderIsThatOfTheFirstOfEach() {
    SystemEvent late = event("Z", "A");
    SystemEvent early = event("M", "A");
    SystemEvent other = event("B", "B");

    assertEquals(
        List.of(late, early.withAlso(List.of(in("B"))), other),
        SameItems.events(List.of(List.of(late, early), List.of(other, event("M", "B")))));
  }

  @Test
  void whatIsAloneIsTheSameObject() {
    SystemEvent event = event("Choir", "A");

    assertSame(event, SameItems.events(List.of(List.of(), List.of(event))).getFirst());
    assertEquals(List.of(), SameItems.events(List.of()));
  }

  @Test
  void anItemThatAlreadyHasOthersKeepsThem() {
    SystemEvent ab = event("Choir", "A").withAlso(List.of(in("B")));
    SystemEvent cd = event("Choir", "C").withAlso(List.of(in("D")));

    assertEquals(
        List.of(event("Choir", "A").withAlso(List.of(in("B"), in("C"), in("D")))),
        SameItems.events(List.of(List.of(ab), List.of(cd))));
  }

  /** What it was found in counts as its own: that calendar would else be named twice. */
  @Test
  void anItemIsNotOneWithAnotherOfACalendarItAlreadyHas() {
    SystemEvent ab = event("Choir", "A").withAlso(List.of(in("B")));
    SystemEvent b = event("Choir", "B");
    SystemEvent cb = event("Choir", "C").withAlso(List.of(in("B")));

    assertEquals(List.of(ab, b), SameItems.events(List.of(List.of(ab, b))));
    assertEquals(List.of(ab, cb), SameItems.events(List.of(List.of(ab, cb))));
  }

  // --- Whatever is given ------------------------------------------------------

  private static final List<String> TITLES =
      List.of("a", "A ", "a  b", "A\tB", "\u00e9", "e\u0301", "");

  private static <T> T any(List<T> all, Random random) {
    return all.get(random.nextInt(all.size()));
  }

  /** Returns a colour that tells the source: two of them may have a calendar of one name. */
  private static Optional<String> color(int source) {
    return Optional.of("#00000" + source);
  }

  private static Optional<String> maybe(String text, Random random) {
    return random.nextBoolean() ? Optional.of(text) : Optional.empty();
  }

  private static SystemEvent anyEvent(int source, Random random) {
    boolean whole = random.nextInt(3) == 0;
    return new SystemEvent(
        any(TITLES, random),
        DAY.atStartOfDay(),
        DAY.plusDays(1 + random.nextInt(2)).atStartOfDay(),
        whole,
        any(List.of("A", "B"), random),
        color(source),
        maybe("place " + random.nextInt(9), random),
        false,
        maybe("account", random),
        maybe("notes " + random.nextInt(9), random),
        maybe("address " + random.nextInt(9), random));
  }

  private static SystemReminder anyReminder(int source, Random random) {
    return new SystemReminder(
        any(TITLES, random),
        random.nextBoolean() ? Optional.of(DAY) : Optional.empty(),
        random.nextBoolean() ? Optional.of(LocalTime.NOON) : Optional.empty(),
        random.nextBoolean(),
        Optional.empty(),
        any(List.of(Priority.values()), random),
        any(List.of("A", "B"), random),
        maybe("account", random),
        color(source),
        maybe("notes " + random.nextInt(9), random),
        maybe("address " + random.nextInt(9), random));
  }

  /** Every calendar of every item, those of one item one after the other. */
  private static void assertSound(int given, List<List<FoundIn>> found, String seed) {
    assertEquals(given, found.stream().mapToInt(List::size).sum(), seed);
    for (List<FoundIn> calendars : found) {
      assertEquals(calendars.size(), new HashSet<>(calendars).size(), seed);
    }
  }

  @Test
  void nothingIsLostAndNothingIsNamedTwice() {
    int merged = 0;
    for (int i = 0; i < 5000; i++) {
      String seed = "seed " + i;
      Random random = new Random(i);
      List<List<SystemEvent>> events = new ArrayList<>();
      List<List<SystemReminder>> reminders = new ArrayList<>();
      int sources = random.nextInt(5);
      for (int s = 0; s < sources; s++) {
        int source = s;
        events.add(
            IntStream.range(0, random.nextInt(12))
                .mapToObj(_ -> anyEvent(source, random))
                .toList());
        reminders.add(
            IntStream.range(0, random.nextInt(12))
                .mapToObj(_ -> anyReminder(source, random))
                .toList());
      }
      List<SystemEvent> oneEvents = SameItems.events(events);
      List<SystemReminder> oneReminders = SameItems.reminders(reminders);

      int given = events.stream().mapToInt(List::size).sum();
      assertSound(given, oneEvents.stream().map(SystemEvent::calendars).toList(), seed);
      assertSound(
          reminders.stream().mapToInt(List::size).sum(),
          oneReminders.stream().map(SystemReminder::calendars).toList(),
          seed);
      assertEquals(oneEvents, SameItems.events(List.of(oneEvents)), seed);
      assertEquals(oneReminders, SameItems.reminders(List.of(oneReminders)), seed);
      merged += given - oneEvents.size();
    }
    assertFalse(merged < 5000, "the generator makes too few that are alike");
  }

  /** One calendar, as a source with a single one has: two calendars of one source do merge. */
  @Test
  void aSingleCalendarComesBackAsItWas() {
    for (int i = 0; i < 3000; i++) {
      Random random = new Random(i);
      List<SystemEvent> events =
          IntStream.range(0, random.nextInt(20))
              .mapToObj(_ -> anyEvent(0, random))
              .filter(event -> event.calendar().equals("A") && event.account().isEmpty())
              .toList();
      List<SystemReminder> reminders =
          IntStream.range(0, random.nextInt(20))
              .mapToObj(_ -> anyReminder(0, random))
              .filter(item -> item.calendar().equals("A") && item.account().isEmpty())
              .toList();

      assertEquals(events, SameItems.events(List.of(events)), "seed " + i);
      assertEquals(reminders, SameItems.reminders(List.of(reminders)), "seed " + i);
    }
  }

  /** All different, and all alike: the second would take long if each were held to each. */
  @ParameterizedTest
  @CsvSource({"20000", "1"})
  void manyItemsAreQuick(int titles) {
    List<List<SystemEvent>> sources =
        List.of("A", "B").stream()
            .map(calendar ->
                IntStream.range(0, 20_000)
                    .mapToObj(i -> event("Title " + i % titles, calendar))
                    .toList())
            .toList();

    List<SystemEvent> found =
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> SameItems.events(sources));

    assertEquals(20_000, found.size());
    assertEquals(List.of(in("A"), in("B")), found.getLast().calendars());
  }
}
