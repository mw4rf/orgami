package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.session.WorkspaceContent.Places;
import orgami.app.testing.RecordingReminders;
import orgami.app.testing.SettableClock;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.ReminderPreferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.WorkspaceAgenda;
import orgami.orgcore.text.SourceText;

/** When a reminder comes and goes, on a clock and a timer that the test holds. */
class RemindersTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final String TIMED = "* TODO a\nSCHEDULED: <2026-12-02 Wed 12:00>\n";
  private static final String HOUR = rule("not done", "\"1h\"", "09:00");

  private final SettableClock clock = new SettableClock("2026-12-02T10:00", PARIS);
  private final RecordingReminders outside = new RecordingReminders();

  /** The one timer: what it runs, and when. */
  private Runnable task;

  private Instant at;
  private ReminderState state = ReminderState.NONE;
  private Reminders reminders = start();

  // --- Support ---------------------------------------------------------------

  private Reminders start() {
    state = ReminderState.NONE;
    return new Reminders(
        clock,
        (work, delay) -> {
          assertEquals(null, task, "a second timer");
          assertTrue(delay.compareTo(Duration.ofMinutes(1)) <= 0, "a timer that sleep would stop");
          task = work;
          at = clock.instant().plus(delay);
          return () -> {
            if (task == work) {
              task = null;
            }
          };
        },
        outside,
        next -> {
          state = next;
          outside.accept(next);
        });
  }

  private static String rule(String query, String before, String allDayAt) {
    return "[[reminder]]\nquery = \""
        + query
        + "\"\nbefore = ["
        + before
        + "]\nall_day_at = \""
        + allDayAt
        + "\"\n";
  }

  private void follow(String preferences, String text) {
    Preferences read = new PreferencesReader().read(preferences).preferences();
    FileOutline file =
        FileOutline.of(
            new SettingsReader(read)
                .read(Path.of("/files/a.org").toAbsolutePath(), SourceText.of(text)));
    reminders.follow(
        read,
        new WorkspaceContent(
            new Places(List.of(), List.of()),
            Collections.emptySortedMap(),
            List.of(),
            WorkspaceIndex.EMPTY,
            List.of(),
            WorkspaceIndex.EMPTY,
            List.of(file),
            WorkspaceAgenda.of(List.of(file), read.agenda()),
            Set.of()));
  }

  private static Instant instant(String local) {
    return LocalDateTime.parse(local).atZone(PARIS).toInstant();
  }

  /** Lets the time pass, with the timer running. */
  private void waitUntil(String local) {
    Instant end = instant(local);
    while (task != null && !at.isAfter(end)) {
      clock.set(at);
      Runnable work = task;
      task = null;
      work.run();
    }
    clock.set(end);
  }

  /** Lets the time pass while the machine sleeps: the timer goes on afterwards. */
  private void sleepUntil(String local) {
    Duration left = Duration.between(clock.instant(), at);
    clock.set(local);
    at = clock.instant().plus(left);
  }

  /** The titles and times of what is listed; what was missed has a mark. */
  private List<String> shown() {
    return state.due().stream()
        .map(due ->
            due.reminder().entry().title()
                + " "
                + due.reminder().due().toString().substring(5)
                + (due.missed() ? " missed" : ""))
        .toList();
  }

  private void dismissAll() {
    reminders.dismiss(state.due().stream().map(due -> due.reminder().id()).toList());
  }

  // --- When it comes -----------------------------------------------------------

  @Test
  void aReminderComesAtItsInstantAndOnce() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T10:59:59");
    assertEquals(List.of(), shown());

    waitUntil("2026-12-02T11:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
    waitUntil("2026-12-02T13:00");
    follow(HOUR, TIMED);

    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals(List.of("due a"), outside.calls());
  }

  /** Farther away than the schedule looks at once. */
  @Test
  void aReminderOfAnotherDayComesWithoutANewSnapshot() {
    follow(HOUR, "* TODO a\nSCHEDULED: <2026-12-06 Sun 12:00>\n");
    waitUntil("2026-12-06T10:59:59");
    assertEquals(List.of(), shown());
    waitUntil("2026-12-06T11:00");
    assertEquals(List.of("a 12-06T11:00"), shown());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "<2026-12-03 Thu 12:00> | 1d 2h      | 08:15 | a 12-03T10:00, a 12-02T12:00",
        "<2026-12-03 Thu 12:00> |            | 08:15 | a 12-03T12:00",
        "<2026-12-03 Thu>       | 2h         | 08:15 | a 12-03T08:15",
        "<2026-12-04 Fri>       | 1d         | 21:40 | a 12-04T21:40, a 12-03T21:40",
        "<2026-12-04 Fri 00:10> | 15min      | 09:00 | a 12-03T23:55",
      })
  void leadTimesAndTheTimeOfTheDayAreThoseOfThePreferences(
      String stamp, String before, String allDayAt, String expected) {
    String leads = before == null ? "" : "\"" + before.replace(" ", "\", \"") + "\"";
    follow(rule("not done", leads, allDayAt), "* TODO a\nDEADLINE: " + stamp + "\n");
    waitUntil("2026-12-06T00:00");
    assertEquals(expected, String.join(", ", shown()));
  }

  @Test
  void otherPreferencesApplyToWhatIsStillToCome() {
    follow(HOUR, TIMED);
    follow(rule("not done", "\"30min\"", "09:00"), TIMED);
    waitUntil("2026-12-02T11:29");
    assertEquals(List.of(), shown());
    waitUntil("2026-12-02T11:30");
    assertEquals(List.of("a 12-02T11:30"), shown());
  }

  // --- When the files change -----------------------------------------------------

  @Test
  void aRescheduledEntryMovesItsReminder() {
    follow(HOUR, TIMED);
    String later = TIMED.replace("12:00", "15:00");
    follow(HOUR, later);
    waitUntil("2026-12-02T13:59");
    assertEquals(List.of(), shown());
    waitUntil("2026-12-02T14:00");
    assertEquals(List.of("a 12-02T14:00"), shown());

    // One that is listed goes, and comes again at the new time.
    follow(HOUR, TIMED.replace("12:00", "18:00"));
    assertEquals(List.of(), shown());
    waitUntil("2026-12-02T17:00");
    assertEquals(List.of("a 12-02T17:00"), shown());
    assertEquals(List.of("due a", "gone", "due a"), outside.calls());
  }

  @Test
  void aDoneEntryLosesItsReminderAndGetsItBackWhenThatIsUndone() {
    String done = TIMED.replace("TODO", "DONE");
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    follow(HOUR, done);
    assertEquals(List.of(), shown());
    follow(HOUR, TIMED);
    assertEquals(List.of("a 12-02T11:00"), shown());

    follow(HOUR, TIMED.replace("12:00", "14:00"));
    follow(HOUR, done.replace("12:00", "14:00"));
    waitUntil("2026-12-02T16:00");
    assertEquals(List.of(), shown());
  }

  @Test
  void anEntryPlannedForATimeThatIsPastIsNotAnnounced() {
    follow(HOUR, "* TODO a\n");
    follow(HOUR, "* TODO a\nSCHEDULED: <2026-12-02 Wed 10:30>\n");
    waitUntil("2026-12-02T12:00");
    assertEquals(List.of(), shown());
  }

  /** The list leads to the entry in the files as they are. */
  @Test
  void theEntriesAreThoseOfTheLastSnapshot() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    follow(HOUR, "text before\n" + TIMED);
    assertEquals(12, state.due().getFirst().reminder().entry().entry().span().start());
  }

  /** Although the last look at the files was hours ago. */
  @Test
  void aLongQuietTimeDoesNotMakeAPastDateNews() {
    follow(HOUR, "* TODO a\n");
    waitUntil("2026-12-02T15:00");
    follow(HOUR, "* TODO a\nSCHEDULED: <2026-12-02 Wed 14:00>\n");
    assertEquals(List.of(), shown());
    // One of the last two minutes is news: the change may have been made before it was due.
    follow(HOUR, "* TODO b\nSCHEDULED: <2026-12-02 Wed 15:59>\n");
    assertEquals(List.of("b 12-02T14:59"), shown());
  }

  @Test
  void aQuietTimeIsOverWhenTheFilesAreReadAgain() {
    follow(HOUR, "* TODO a\n");
    clock.set("2026-12-02T15:00");
    reminders.pause();
    follow(HOUR, "* TODO a\nSCHEDULED: <2026-12-02 Wed 14:00>\n");
    assertEquals(List.of(), shown());
  }

  @ParameterizedTest
  @CsvSource({
    // Listed or dismissed, the new date is another reminder: past, it is no news.
    "false, 13:30, 13:00, ''",
    "true, 13:30, 13:00, ''",
    "false, 16:00, 13:00, ''",
    "false, 16:00, 15:00, a 12-02T15:00",
    "true, 16:00, 14:59, ''",
    "true, 16:00, 15:00, a 12-02T15:00",
  })
  void anotherDateIsAnotherReminder(boolean dismissed, String time, String until, String expected) {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T13:00");
    if (dismissed) {
      dismissAll();
    }
    follow(HOUR, TIMED.replace("12:00", time));
    waitUntil("2026-12-02T" + until);
    assertEquals(expected, String.join(", ", shown()));
  }

  /** The one way in which the same reminder gets another time. */
  @ParameterizedTest
  @CsvSource({
    "false, 09:30, a 12-02T09:30, a 12-02T09:30",
    "true, 09:30, '', ''",
    "false, 08:30, a 12-02T08:30, a 12-02T08:30",
    "false, 15:00, '', a 12-02T15:00",
    "true, 15:00, '', a 12-02T15:00",
  })
  void anotherTimeOfTheDayMovesTheSameReminder(
      boolean dismissed, String allDayAt, String atOnce, String later) {
    clock.set("2026-12-02T08:00");
    String text = "* TODO a\nDEADLINE: <2026-12-02 Wed>\n";
    follow(rule("not done", "", "09:00"), text);
    waitUntil("2026-12-02T10:00");
    assertEquals(List.of("a 12-02T09:00"), shown());
    if (dismissed) {
      dismissAll();
    }
    follow(rule("not done", "", allDayAt), text);
    assertEquals(atOnce, String.join(", ", shown()));
    waitUntil("2026-12-02T16:00");
    assertEquals(later, String.join(", ", shown()));
  }

  /** Even if the time moves into what nobody has looked at yet. */
  @Test
  void anotherTimeOfTheDayThatIsJustPastIsNotToldTwice() {
    clock.set("2026-12-02T08:00");
    String text = "* TODO a\nDEADLINE: <2026-12-02 Wed>\n";
    follow(rule("not done", "", "09:00"), text);
    waitUntil("2026-12-02T09:00");
    dismissAll();
    clock.set("2026-12-02T09:01");
    follow(rule("not done", "", "09:01"), text);
    assertEquals(List.of(), shown());
    assertEquals(List.of("due a", "gone"), outside.calls());
  }

  // --- Quiet hours ---------------------------------------------------------------

  private static String quiet(String hours) {
    return HOUR + "[notifications]\nquiet_hours = \"" + hours + "\"\n";
  }

  @ParameterizedTest
  @CsvSource({
    "10:30-11:30, 2026-12-02T10:29:59, false",
    "10:30-11:30, 2026-12-02T10:30, true",
    "10:30-11:30, 2026-12-02T11:29:59, true",
    "10:30-11:30, 2026-12-02T11:30, false",
    "22:00-07:00, 2026-12-02T21:59:59, false",
    "22:00-07:00, 2026-12-02T22:00, true",
    "22:00-07:00, 2026-12-03T06:59:59, true",
    "22:00-07:00, 2026-12-03T07:00, false",
  })
  void theStateSaysWhenNothingIsToBeAnnounced(String hours, String until, boolean expected) {
    follow(quiet(hours), TIMED);
    waitUntil(until);
    assertEquals(expected, state.quiet());
  }

  @Test
  void whatComesInTheQuietHoursIsListedAndKeptUntilTheirEnd() {
    follow(quiet("10:30-11:30"), TIMED);
    waitUntil("2026-12-02T11:10");
    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals(1, outside.waiting.size());

    // Nobody was told of it: the next start has it, although it is not after the instant kept.
    reminders.close();
    clock.set("2026-12-02T12:30");
    reminders = start();
    follow(quiet("10:30-11:30"), TIMED);
    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals(false, state.quiet());
    assertEquals(List.of(), outside.waiting);

    reminders.close();
    reminders = start();
    follow(quiet("10:30-11:30"), TIMED);
    assertEquals(List.of(), shown());
  }

  // --- Again ---------------------------------------------------------------------

  private void putOffAll(int amount, ReminderPreferences.Unit unit) {
    reminders.putOff(
        state.due().stream().map(due -> due.reminder().id()).toList(),
        new ReminderPreferences.LeadTime(amount, unit));
  }

  @Test
  void whatIsPutOffComesBackAsIfNew() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:05");
    putOffAll(10, ReminderPreferences.Unit.MINUTE);
    assertEquals(List.of(), shown());
    follow(HOUR, "text before\n" + TIMED);
    waitUntil("2026-12-02T11:14:59");
    assertEquals(List.of(), shown());
    waitUntil("2026-12-02T11:15");
    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals(LocalDateTime.parse("2026-12-02T11:15"), state.due().getFirst().came());
    assertEquals(List.of("due a", "gone", "due a"), outside.calls());

    // Again and again, until it is dismissed.
    putOffAll(1, ReminderPreferences.Unit.DAY);
    waitUntil("2026-12-03T11:15");
    assertEquals(List.of("a 12-02T11:00"), shown());
    dismissAll();
    waitUntil("2026-12-04T12:00");
    assertEquals(List.of(), shown());
    assertEquals(List.of(), outside.waiting);
  }

  @Test
  void whatIsPutOffForLongerThanAnythingIsRememberedComesBackAfterARestart() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    putOffAll(3, ReminderPreferences.Unit.WEEK);
    waitUntil("2026-12-14T11:00");
    assertEquals(1, outside.waiting.size());
    reminders.close();
    reminders = start();
    follow(HOUR, TIMED);
    assertEquals(List.of(), shown());
    waitUntil("2026-12-23T10:59:59");
    assertEquals(List.of(), shown());
    waitUntil("2026-12-23T11:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals(List.of(), outside.waiting);
  }

  @Test
  void whatWasToComeBackWhileOrgamiWasClosedIsMissed() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    putOffAll(30, ReminderPreferences.Unit.MINUTE);
    reminders.close();
    clock.set("2026-12-02T15:00");
    reminders = start();
    follow(HOUR, TIMED);
    assertEquals(List.of("a 12-02T11:00 missed"), shown());
  }

  @Test
  void anotherDateOrTheEndOfTheEntryEndsTheWait() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    putOffAll(1, ReminderPreferences.Unit.HOUR);
    follow(HOUR, TIMED.replace("12:00", "18:00"));
    waitUntil("2026-12-02T13:00");
    assertEquals(List.of(), shown());
    waitUntil("2026-12-02T17:00");
    putOffAll(1, ReminderPreferences.Unit.HOUR);
    follow(HOUR, TIMED.replace("12:00", "18:00").replace("TODO", "DONE"));
    waitUntil("2026-12-02T20:00");
    assertEquals(List.of(), shown());
  }

  @Test
  void whatComesBackInTheQuietHoursIsKeptToo() {
    follow(quiet("11:30-13:00"), TIMED);
    waitUntil("2026-12-02T11:00");
    putOffAll(1, ReminderPreferences.Unit.HOUR);
    waitUntil("2026-12-02T12:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals(true, state.quiet());
    assertEquals(1, outside.waiting.size());
    waitUntil("2026-12-02T13:00");
    assertEquals(false, state.quiet());
    assertEquals(List.of(), outside.waiting);
  }

  // --- Dismissal -----------------------------------------------------------------

  @Test
  void whatIsDismissedStaysAway() {
    String two = TIMED + "* TODO b\nSCHEDULED: <2026-12-02 Wed 12:00>\n";
    follow(HOUR, two);
    waitUntil("2026-12-02T11:00");
    assertEquals(List.of("a 12-02T11:00", "b 12-02T11:00"), shown());

    reminders.dismiss(List.of(state.due().getFirst().reminder().id()));
    assertEquals(List.of("b 12-02T11:00"), shown());
    follow(HOUR, two);
    waitUntil("2026-12-02T13:00");
    assertEquals(List.of("b 12-02T11:00"), shown());
    dismissAll();
    dismissAll();
    follow(HOUR, two);
    assertEquals(List.of(), shown());
    assertEquals(0, outside.open());

    // Another date of the same entry is another reminder.
    follow(HOUR, two.replace("12:00", "16:00"));
    waitUntil("2026-12-02T15:00");
    assertEquals(2, shown().size());
  }

  // --- Between two runs ------------------------------------------------------------

  @Test
  void whatFellDueWhileItWasClosedIsListedOnce() {
    outside.seen = Optional.of(instant("2026-12-01T20:00"));
    String text =
        """
        * TODO a
        SCHEDULED: <2026-12-02 Wed 08:00>
        * TODO b
        SCHEDULED: <2026-12-02 Wed 10:00>
        * TODO before
        SCHEDULED: <2026-12-01 Tue 21:00>
        * TODO later
        SCHEDULED: <2026-12-02 Wed 12:00>
        """;
    follow(HOUR, text);
    // The one of 20:00 was shown at that time, and closing the application ended it.
    assertEquals(List.of("b 12-02T09:00 missed", "a 12-02T07:00 missed"), shown());
    assertEquals(List.of("missed a", "missed b"), outside.calls());
    waitUntil("2026-12-02T10:30");
    reminders.close();
    assertEquals(0, outside.open());
    assertEquals(null, task);

    reminders = start();
    follow(HOUR, text);
    assertEquals(List.of(), shown());
  }

  @Test
  void theFirstStartEverHasMissedNothingAndOneAfterALongTimeSevenDays() {
    String daily = "* TODO a\nSCHEDULED: <2026-11-01 Sun 08:00 +1d>\n";
    follow(HOUR, daily);
    assertEquals(List.of(), shown());

    outside.seen = Optional.of(instant("2026-11-03T20:00"));
    task = null;
    reminders = start();
    follow(HOUR, daily);
    assertEquals(7, shown().size());
    assertEquals("a 12-02T07:00 missed", shown().getFirst());
    assertEquals("a 11-26T07:00 missed", shown().getLast());
  }

  /** The clock was ahead when the application was closed: nothing must stay silent until then. */
  @Test
  void anInstantInTheFutureDoesNotSilenceWhatComes() {
    outside.seen = Optional.of(instant("2027-06-01T10:00"));
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals(Optional.of(instant("2026-12-02T11:00")), outside.seen);
  }

  /** What a crash leaves is older than the last look, by five minutes at most. */
  @Test
  void theInstantIsKeptWhenSomethingFallsDueAndElseNotOften() {
    follow(HOUR, TIMED);
    assertEquals(1, outside.saves);
    waitUntil("2026-12-02T10:04:59");
    follow(HOUR, TIMED);
    assertEquals(Optional.of(instant("2026-12-02T10:00")), outside.seen);
    waitUntil("2026-12-02T10:30");
    assertEquals(1, outside.saves);
    follow(HOUR, TIMED);
    assertEquals(Optional.of(instant("2026-12-02T10:30")), outside.seen);
    assertEquals(2, outside.saves);

    waitUntil("2026-12-02T11:00");
    assertEquals(Optional.of(instant("2026-12-02T11:00")), outside.seen);
    waitUntil("2026-12-02T14:00");
    assertEquals(3, outside.saves);

    // A crash: nobody closes it, and what was shown is not listed again.
    task = null;
    reminders = start();
    follow(HOUR, TIMED);
    assertEquals(List.of(), shown());
  }

  /** Two changes within five minutes, then a crash: listed as missed rather than lost. */
  @Test
  void afterACrashWhatCameSinceTheKeptInstantIsMissed() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T10:04");
    String past = "* TODO b\nSCHEDULED: <2026-12-02 Wed 11:01>\n";
    follow(HOUR, past);
    assertEquals(List.of(), shown());
    task = null;
    reminders = start();
    follow(HOUR, past);
    assertEquals(List.of("b 12-02T10:01 missed"), shown());
  }

  /** However soon after the one before. */
  @Test
  void afterACrashNothingThatWasShownIsListedAgain() {
    String two = TIMED + "* TODO b\nSCHEDULED: <2026-12-02 Wed 12:03>\n";
    follow(HOUR, two);
    waitUntil("2026-12-02T11:03");
    assertEquals(2, shown().size());
    task = null;
    reminders = start();
    follow(HOUR, two);
    assertEquals(List.of(), shown());
  }

  @Test
  void closingKeepsTheInstantOfTheEnd() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T10:03");
    reminders.close();
    assertEquals(Optional.of(instant("2026-12-02T10:03")), outside.seen);

    // What fell due in a sleep that nobody ended has not been shown.
    reminders = start();
    follow(HOUR, TIMED);
    clock.set("2026-12-02T12:00");
    reminders.close();
    reminders = start();
    follow(HOUR, TIMED);
    assertEquals(List.of("a 12-02T11:00 missed"), shown());
  }

  @Test
  void closingAfterASleepListsAgainOnlyWhatWasNotShown() {
    String two = TIMED + "* TODO b\nSCHEDULED: <2026-12-02 Wed 12:01>\n";
    follow(HOUR, two);
    waitUntil("2026-12-02T11:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
    clock.set("2026-12-02T12:00");
    reminders.close();
    reminders = start();
    follow(HOUR, two);
    assertEquals(List.of("b 12-02T11:01 missed"), shown());
  }

  /** Those of another folder come afterwards; what was told is not remembered for them. */
  @Test
  void whatIsForgottenIsNotToldAgain() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    reminders.forget();
    assertEquals(List.of(), shown());
    follow(HOUR, TIMED);
    assertEquals(List.of(), shown());
  }

  @ParameterizedTest
  @CsvSource({"11:00:00, ''", "11:01:00, ''", "11:02:00, ''", "11:02:01, ' missed'"})
  void whatIsToldWithinTwoMinutesIsNotMissed(String time, String mark) {
    follow(HOUR, TIMED);
    clock.set("2026-12-02T" + time);
    reminders.wake();
    assertEquals(List.of("a 12-02T11:00" + mark), shown());
    assertEquals(List.of((mark.isEmpty() ? "due" : "missed") + " a"), outside.calls());
  }

  // --- A clock that jumps ------------------------------------------------------------

  @Test
  void whatFellDueDuringTheSleepComesWithinAMinuteOfTheWaking() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T10:30:20");
    sleepUntil("2026-12-02T17:42:20");
    assertEquals(List.of(), shown());
    waitUntil("2026-12-02T17:43:20");
    assertEquals(List.of("a 12-02T11:00 missed"), shown());
  }

  @Test
  void theFocusOfTheWindowIsEnoughAfterTheSleep() {
    follow(HOUR, TIMED);
    sleepUntil("2026-12-04T08:00");
    reminders.wake();
    assertEquals(List.of("a 12-02T11:00 missed"), shown());
  }

  @Test
  void aClockThatWasFarAheadIsForgotten() {
    follow(HOUR, TIMED);
    clock.set("2026-12-05T08:00");
    reminders.wake();
    assertEquals(1, shown().size());
    dismissAll();

    clock.set("2026-12-02T10:05");
    reminders.wake();
    assertEquals(List.of(), shown());
    waitUntil("2026-12-02T11:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
  }

  @Test
  void aClockThatIsCorrectedByASecondRepeatsNothing() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    dismissAll();
    clock.set("2026-12-02T10:59:58");
    reminders.wake();
    waitUntil("2026-12-02T11:05");
    assertEquals(List.of(), shown());
    assertEquals(List.of("due a", "gone"), outside.calls());
  }

  /**
   * In the night of 25 October the hour from 2 to 3 comes twice: a reminder comes the first time.
   */
  @Test
  void theHourThatComesTwiceRemindsOnce() {
    clock.set("2026-10-25T00:00");
    follow(rule("not done", "", "09:00"), "* TODO a\nSCHEDULED: <2026-10-25 Sun 02:30>\n");
    waitUntil("2026-10-25T02:30");
    assertEquals(List.of("a 10-25T02:30"), shown());
    dismissAll();
    waitUntil("2026-10-25T04:00");
    assertEquals(List.of("due a", "gone"), outside.calls());
  }

  /** In the night of 29 March there is no hour from 2 to 3: a reminder comes after it. */
  @Test
  void theHourThatDoesNotExistRemindsAfterIt() {
    clock.set("2026-03-29T00:00");
    follow(rule("not done", "", "09:00"), "* TODO a\nSCHEDULED: <2026-03-29 Sun 02:30>\n");
    waitUntil("2026-03-29T03:29");
    assertEquals(List.of(), shown());
    waitUntil("2026-03-29T03:30");
    assertEquals(List.of("a 03-29T02:30"), shown());
  }

  // --- Without reminders ---------------------------------------------------------------

  @Test
  void withoutARuleNothingExists() {
    follow("", TIMED);
    reminders.wake();
    assertEquals(null, task);
    assertEquals(ReminderState.NONE, state);
    assertEquals(Optional.empty(), outside.seen);
  }

  @Test
  void turningThemOffStopsTheTimerAndForgetsWhatWasSeen() {
    follow(HOUR, TIMED + "* TODO b\nSCHEDULED: <2026-12-02 Wed 14:00>\n");
    waitUntil("2026-12-02T11:00");
    assertEquals(1, shown().size());
    assertTrue(outside.seen.isPresent());

    follow("", TIMED);
    assertEquals(ReminderState.NONE, state);
    assertEquals(null, task);
    assertEquals(0, outside.open());
    assertEquals(Optional.empty(), outside.seen);

    // Nobody has missed what fell due in between.
    waitUntil("2026-12-02T13:30");
    follow(HOUR, TIMED + "* TODO b\nSCHEDULED: <2026-12-02 Wed 14:00>\n");
    assertEquals(List.of(), shown());
  }

  @Test
  void aRuleThatIsNotValidIsReportedAndTheOthersApply() {
    follow(rule("(", "", "09:00") + HOUR, TIMED);
    assertEquals(0, state.problems().getFirst().rule());
    waitUntil("2026-12-02T11:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
    assertEquals("not done", state.due().getFirst().rule().query());
  }

  @Test
  void whileTheFilesAreReadAgainNothingRunsAndTheListStays() {
    follow(HOUR, TIMED);
    waitUntil("2026-12-02T11:00");
    reminders.pause();
    reminders.wake();
    assertEquals(null, task);
    assertEquals(1, shown().size());
    follow(HOUR, TIMED);
    assertEquals(List.of("due a"), outside.calls());
  }

  @Test
  void nothingThatCouldReachALogHasTheTitle() {
    follow(HOUR, TIMED.replace("TODO a", "TODO zqxsecret"));
    waitUntil("2026-12-02T11:00");
    assertFalse((state + " " + state.due()).contains("zqxsecret"));
  }

  // --- How far back ------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "0, ''",
    "1, d1 12-02T09:00 missed",
    "3, d1 12-02T09:00 missed; d3 11-30T09:00 missed",
    "30, d1 12-02T09:00 missed; d3 11-30T09:00 missed; d20 11-13T09:00 missed",
  })
  void theDaysThatAreLookedAtAreThoseOfThePreferences(int days, String expected) {
    outside.seen = Optional.of(instant("2026-01-01T09:00"));
    follow(
        rule("not done", "", "09:00") + "[notifications]\nmissed_days = " + days + "\n",
        """
        * TODO d1
        SCHEDULED: <2026-12-02 Wed 09:00>
        * TODO d3
        SCHEDULED: <2026-11-30 Mon 09:00>
        * TODO d20
        SCHEDULED: <2026-11-13 Fri 09:00>
        """);

    assertEquals(expected, String.join("; ", shown()));
  }

  /** What falls due while the application runs has nothing to do with what was missed. */
  @Test
  void withoutMissedOnesWhatFallsDueComesAndStays() {
    String none = HOUR + "[notifications]\nmissed_days = 0\n";
    follow(none, TIMED);
    waitUntil("2026-12-02T11:00");
    assertEquals(List.of("a 12-02T11:00"), shown());
    waitUntil("2026-12-02T13:00");
    follow(none, TIMED);
    assertEquals(List.of("a 12-02T11:00"), shown());
  }
}
