package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.model.DayReminders.Rule;
import orgami.app.platform.SystemReminder;
import orgami.app.testing.FakeEventSource;

class DayRemindersTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 3, 1);
  private static final LocalDate YESTERDAY = TODAY.minusDays(1);

  private static final SystemReminder AT_NINE =
      SystemReminder.at("nine", TODAY.atTime(9, 0), "list");
  private static final SystemReminder AT_EIGHT =
      SystemReminder.at("eight", TODAY.atTime(8, 0), "list");
  private static final SystemReminder NO_TIME = SystemReminder.onDay("some time", TODAY, "list");
  private static final SystemReminder DONE =
      SystemReminder.onDay("done", TODAY, "list").withDone(Optional.of(TODAY));
  private static final SystemReminder LATE = SystemReminder.onDay("late", YESTERDAY, "list");
  private static final SystemReminder LATER =
      SystemReminder.at("later", TODAY.minusDays(30).atTime(7, 0), "list");
  private static final SystemReminder TOO_LATE =
      SystemReminder.onDay("too late", TODAY.minusDays(31), "list");
  private static final SystemReminder DONE_BEFORE =
      SystemReminder.onDay("done before", YESTERDAY, "list").withDone(Optional.empty());
  private static final SystemReminder NO_DAY = SystemReminder.undated("no day", "list");

  private final FakeEventSource source =
      new FakeEventSource()
          .with(NO_TIME, AT_NINE, DONE, LATER, AT_EIGHT, TOO_LATE, LATE, DONE_BEFORE, NO_DAY);

  @Test
  void thoseWithATimeComeFirstThenTheLateOnesOfToday() {
    assertEquals(
        List.of(AT_EIGHT, AT_NINE, NO_TIME, LATE, LATER),
        DayReminders.of(source, TODAY, TODAY, Rule.DEFAULT));
  }

  @Test
  void aDayThatIsNotTodayHasNoLateOnes() {
    assertEquals(List.of(LATE), DayReminders.of(source, YESTERDAY, TODAY, Rule.DEFAULT));
    assertEquals(
        List.of(AT_EIGHT, AT_NINE, NO_TIME),
        DayReminders.of(source, TODAY, TODAY.plusDays(1), Rule.DEFAULT));
  }

  @Test
  void thoseThatAreDoneAreShownOnlyIfTheRuleSaysSo() {
    assertEquals(
        List.of(AT_EIGHT, AT_NINE, NO_TIME, DONE),
        DayReminders.due(source, TODAY, new Rule(true, 30)));
    assertEquals(
        List.of(LATE, DONE_BEFORE), DayReminders.due(source, YESTERDAY, new Rule(true, 30)));
    // One that is done is never late.
    assertEquals(List.of(LATE, LATER), DayReminders.late(source, TODAY, TODAY, new Rule(true, 30)));
  }

  @Test
  void theRuleSaysHowLongOneStaysLate() {
    assertEquals(List.of(), DayReminders.late(source, TODAY, TODAY, new Rule(false, 0)));
    assertEquals(List.of(LATE), DayReminders.late(source, TODAY, TODAY, new Rule(false, 1)));
    assertEquals(
        List.of(LATE, LATER, TOO_LATE),
        DayReminders.late(source, TODAY, TODAY, new Rule(false, 31)));
    assertThrows(IllegalArgumentException.class, () -> new Rule(false, -1));
  }
}
