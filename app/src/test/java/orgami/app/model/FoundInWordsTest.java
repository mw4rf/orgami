package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;

/** What is said of the calendars of an event and of a reminder. */
class FoundInWordsTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);
  private static final List<FoundIn> ONE = List.of(in("Team"));
  private static final List<FoundIn> THREE = List.of(in("Team"), in("Choir"), in("Town"));

  private static final SystemEvent EVENT =
      SystemEvent.allDay("Fair", DAY, DAY, "Home", Optional.empty(), Optional.empty());
  private static final SystemReminder REMINDER = SystemReminder.undated("Bread", "Home");

  private static FoundIn in(String calendar) {
    return new FoundIn(calendar, Optional.of("Invented"), Optional.empty());
  }

  private static EventWords events(Language language) {
    return new EventWords(Messages.load(language), DAY);
  }

  private static ReminderWords reminders(Language language) {
    return new ReminderWords(Messages.load(language), DAY);
  }

  private static void assertOrigins(
      Language language, List<FoundIn> also, String event, String reminder) {
    EventWords events = events(language);
    ReminderWords reminders = reminders(language);
    SystemEvent found = EVENT.withAlso(also);

    assertEquals(event, events.origin(found));
    assertEquals("Fair, " + events.when(found) + ", " + event, events.description(found));
    assertEquals(reminder, reminders.origin(REMINDER.withAlso(also)));
    assertEquals("Bread, " + reminder, reminders.description(REMINDER.withAlso(also)));
  }

  @Test
  void aScreenReaderHearsThemAllInEnglish() {
    assertOrigins(
        Language.ENGLISH,
        List.of(),
        "event of the calendar “Home”, not in your files",
        "reminder of the system, list “Home”, not in your files");
    assertOrigins(
        Language.ENGLISH,
        ONE,
        "event of the calendars “Home” and “Team”, not in your files",
        "reminder of the system, lists “Home” and “Team”, not in your files");
    assertOrigins(
        Language.ENGLISH,
        THREE,
        "event of the calendars “Home”, “Team”, “Choir” and “Town”, not in your files",
        "reminder of the system, lists “Home”, “Team”, “Choir” and “Town”, not in your files");
  }

  @Test
  void aScreenReaderHearsThemAllInFrench() {
    assertOrigins(
        Language.FRENCH,
        List.of(),
        "événement du calendrier «\u00a0Home\u00a0», absent de vos fichiers",
        "rappel du système, liste «\u00a0Home\u00a0», absent de vos fichiers");
    assertOrigins(
        Language.FRENCH,
        ONE,
        "événement des calendriers «\u00a0Home\u00a0» et «\u00a0Team\u00a0», absent de vos"
            + " fichiers",
        "rappel du système, listes «\u00a0Home\u00a0» et «\u00a0Team\u00a0», absent de vos"
            + " fichiers");
    String four =
        "«\u00a0Home\u00a0», «\u00a0Team\u00a0», «\u00a0Choir\u00a0» et «\u00a0Town\u00a0»";
    assertOrigins(
        Language.FRENCH,
        THREE,
        "événement des calendriers " + four + ", absent de vos fichiers",
        "rappel du système, listes " + four + ", absent de vos fichiers");
  }

  @Test
  void aRowHasTheFirstAndHowManyOthers() {
    for (Language language : Language.values()) {
      EventWords events = events(language);
      ReminderWords reminders = reminders(language);

      assertEquals(new CalendarsShort("Home", ""), events.calendarsShort(EVENT));
      assertEquals(new CalendarsShort("Home", ""), reminders.calendarsShort(REMINDER));
      assertEquals(new CalendarsShort("Home", "+1"), events.calendarsShort(EVENT.withAlso(ONE)));
      assertEquals(
          new CalendarsShort("Home", "+1"), reminders.calendarsShort(REMINDER.withAlso(ONE)));
      assertEquals(new CalendarsShort("Home", "+3"), events.calendarsShort(EVENT.withAlso(THREE)));
      assertEquals(
          new CalendarsShort("Home", "+3"), reminders.calendarsShort(REMINDER.withAlso(THREE)));
    }
  }

  @Test
  void aTooltipHasThemAll() {
    for (Language language : Language.values()) {
      EventWords events = events(language);
      ReminderWords reminders = reminders(language);

      assertEquals("Home", events.calendars(EVENT));
      assertEquals("Home", reminders.calendars(REMINDER));
      assertEquals("Home, Team", events.calendars(EVENT.withAlso(ONE)));
      assertEquals("Home, Team", reminders.calendars(REMINDER.withAlso(ONE)));
      assertEquals("Home, Team, Choir, Town", events.calendars(EVENT.withAlso(THREE)));
      assertEquals("Home, Team, Choir, Town", reminders.calendars(REMINDER.withAlso(THREE)));
    }
  }

  @Test
  void theAccountTellsTwoOfOneNameApart() {
    SystemEvent event = EVENT.withAlso(List.of(in("Home"), in("Team")));
    EventWords words = events(Language.ENGLISH);

    assertEquals("Home, Home (Invented), Team", words.calendars(event));
    assertEquals(
        "event of the calendars “Home”, “Home (Invented)” and “Team”, not in your files",
        words.origin(event));
  }

  @Test
  void aHolidayOfThePreferencesIsInNoCalendarOfItsOwn() {
    SystemEvent holiday = SystemEvent.holiday("Fair", DAY, "Holiday").withAlso(ONE);

    assertEquals(
        "holiday of the preferences, also in “Team”, not in your files",
        events(Language.ENGLISH).origin(holiday));
    assertEquals(
        "jour férié des préférences, aussi dans «\u00a0Team\u00a0», absent de vos fichiers",
        events(Language.FRENCH).origin(holiday));
  }

  @Test
  void theNamesAreNotInADescriptionForALog() {
    assertEquals("CalendarsShort[]", new CalendarsShort("Zqx", "+1").toString());
  }
}
