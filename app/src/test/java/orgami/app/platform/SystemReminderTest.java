package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemReminder.Priority;
import orgami.app.testing.FakeSystemReminders;

class SystemReminderTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  @Test
  void lateFromTheDayAfterUntilItIsDone() {
    SystemReminder day = SystemReminder.onDay("A", DAY, "B");
    SystemReminder morning = SystemReminder.at("A", DAY.atStartOfDay(), "B");

    for (SystemReminder one : List.of(day, morning)) {
      assertFalse(one.isLateOn(DAY.minusDays(1)));
      assertFalse(one.isLateOn(DAY));
      assertTrue(one.isLateOn(DAY.plusDays(1)));
      assertFalse(one.withDone(Optional.of(DAY.plusDays(3))).isLateOn(DAY.plusDays(1)));
    }
    assertFalse(SystemReminder.undated("A", "B").isLateOn(DAY));
  }

  @Test
  void theDaysThatItTouches() {
    SystemReminder day = SystemReminder.onDay("A", DAY, "B");

    assertFalse(day.isOn(DAY.minusDays(1)));
    assertTrue(day.isOn(DAY));
    assertFalse(day.isOn(DAY.plusDays(1)));
    assertTrue(SystemReminder.at("A", DAY.atTime(23, 59), "B").isOn(DAY));
    // On the day it was due, not on that it was done.
    SystemReminder done = day.withDone(Optional.of(DAY.plusDays(1)));
    assertTrue(done.isOn(DAY));
    assertFalse(done.isOn(DAY.plusDays(1)));
    assertFalse(SystemReminder.undated("A", "B").isOn(DAY));
  }

  @Test
  void doneLately() {
    SystemReminder open = SystemReminder.onDay("A", DAY, "B");
    SystemReminder done = open.withDone(Optional.of(DAY));

    assertTrue(done.isDoneSince(DAY.minusDays(1)));
    assertTrue(done.isDoneSince(DAY));
    assertFalse(done.isDoneSince(DAY.plusDays(1)));
    assertFalse(open.isDoneSince(DAY));
    assertFalse(open.withDone(Optional.empty()).isDoneSince(DAY));
  }

  @Test
  void whatTheSystemGivesIsMadeUsable() {
    SystemReminder reminder =
        new SystemReminder(
            " A \n",
            Optional.of(DAY),
            Optional.of(LocalTime.of(9, 5, 30)),
            false,
            Optional.of(DAY),
            Priority.HIGH,
            " B",
            Optional.of(" C "),
            Optional.of("#102030"),
            Optional.of("\n D\nE \n"),
            Optional.of(" "));

    assertEquals("A", reminder.title());
    assertEquals(Optional.of(LocalTime.of(9, 5)), reminder.time());
    assertEquals(Optional.empty(), reminder.doneOn());
    // The preferences name it to the character.
    assertEquals(" B", reminder.calendar());
    assertEquals(Optional.of("C"), reminder.account());
    assertEquals(Optional.of("D\nE"), reminder.notes());
    assertEquals(Optional.empty(), reminder.address());
  }

  @Test
  void aTimeOnlyWithADay() {
    SystemReminder reminder =
        new SystemReminder(
            "A",
            Optional.empty(),
            Optional.of(LocalTime.NOON),
            false,
            Optional.empty(),
            Priority.NONE,
            "B",
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());

    assertEquals(SystemReminder.undated("A", "B"), reminder);
    assertEquals(
        Optional.of(LocalTime.NOON), SystemReminder.at("A", DAY.atTime(12, 0), "B").time());
    assertEquals(Optional.empty(), SystemReminder.onDay("A", DAY, "B").time());
  }

  @Test
  void eachPartIsChangedAlone() {
    SystemReminder reminder =
        SystemReminder.at("A", DAY.atTime(9, 0), "B")
            .withDone(Optional.of(DAY))
            .withPriority(Priority.LOW)
            .withAccount(Optional.of("C"))
            .withColor(Optional.of("#102030"))
            .withNotes(Optional.of("D"))
            .withAddress(Optional.of("E"));

    assertEquals(
        new SystemReminder(
            "A",
            Optional.of(DAY),
            Optional.of(LocalTime.of(9, 0)),
            true,
            Optional.of(DAY),
            Priority.LOW,
            "B",
            Optional.of("C"),
            Optional.of("#102030"),
            Optional.of("D"),
            Optional.of("E")),
        reminder);
  }

  @Test
  void itsTextIsNotInItsDescription() {
    Optional<String> text = Optional.of("Zqx");
    SystemReminder reminder =
        SystemReminder.onDay("Zqx", DAY, "Zqx")
            .withAccount(text)
            .withColor(text)
            .withNotes(text)
            .withAddress(text);

    assertEquals("SystemReminder[]", reminder.toString());
  }

  @Test
  void theCalendarsThatHaveIt() {
    SystemReminder item = SystemReminder.onDay("Zqx", DAY, "Zqx");
    FoundIn other = new FoundIn("Zqx2", Optional.of(" Zqx3 "), Optional.of("#102030"));
    Optional<String> text = Optional.of("Zqx4");

    assertEquals(List.of(), item.also());
    assertEquals(Optional.of("Zqx3"), other.account());
    assertEquals(List.of(new FoundIn("Zqx", Optional.empty(), Optional.empty())), item.calendars());
    SystemReminder both = item.withAlso(List.of(other));
    assertEquals(List.of(other), both.also());
    assertEquals(List.of(item.calendars().getFirst(), other), both.calendars());
    assertNotEquals(item, both);
    assertEquals(item, both.withAlso(List.of()));
    // Each of the others carries it along.
    SystemReminder changed =
        both.withAccount(text)
            .withNotes(text)
            .withAddress(text)
            .withPriority(Priority.LOW)
            .withDone(Optional.of(DAY));
    assertEquals(List.of(other), changed.also());
    assertEquals(new FoundIn("Zqx", text, Optional.empty()), changed.calendars().getFirst());
    assertFalse(changed.toString().contains("Zqx"));
    assertEquals("FoundIn[]", other.toString());
  }

  @Test
  void aSourceGivesNoOtherList() {
    assertEquals(List.of(), SystemReminder.undated("A", "B").also());
    assertEquals(List.of(), SystemReminder.at("A", DAY.atTime(9, 0), "B").also());
    assertEquals(
        List.of(),
        new SystemReminder(
                "A",
                Optional.empty(),
                Optional.empty(),
                false,
                Optional.empty(),
                Priority.NONE,
                "B",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty())
            .also());
  }

  @Test
  void aSystemWithoutRemindersSaysSo() throws Exception {
    assertEquals(State.NOT_AVAILABLE, SystemReminders.NONE.open(true));
    assertEquals(List.of(), SystemReminders.NONE.reminders(DAY));
    assertEquals(List.of(), SystemReminders.NONE.calendars());
  }

  /** What the tests of the window rest on. */
  @Test
  void theFakeAsksOnceAndLeavesOutWhatWasDoneLongAgo() throws Exception {
    SystemReminder open = SystemReminder.undated("A", "B");
    SystemReminder lately = open.withDone(Optional.of(DAY));
    SystemReminder longAgo = open.withDone(Optional.of(DAY.minusDays(1)));
    FakeSystemReminders fake = new FakeSystemReminders().with(open, lately, longAgo);
    CountDownLatch told = new CountDownLatch(1);
    fake.setOnChange(told::countDown);
    fake.state = State.NOT_ASKED;

    assertEquals(State.NOT_ASKED, fake.open(false));
    assertEquals(State.ALLOWED, fake.open(true));
    assertEquals(State.ALLOWED, fake.open(true));
    assertEquals(List.of(open, lately), fake.reminders(DAY));
    fake.change();

    assertTrue(told.await(10, TimeUnit.SECONDS));
    assertEquals(3, fake.opened());
    assertEquals(1, fake.asked());
    assertEquals(1, fake.read());
  }
}
