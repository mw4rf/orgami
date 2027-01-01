package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;

class CalendarNamesTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  private static final CalendarInfo NORTH_TEAM = calendar("North", "Team");
  private static final CalendarInfo SOUTH_TEAM = calendar("South", "Team");
  private static final CalendarInfo NORTH_TRIPS = calendar("North", "Trips");
  private static final CalendarInfo FILE_TEAM = file("Team");
  private static final List<CalendarInfo> ALL =
      List.of(NORTH_TEAM, SOUTH_TEAM, NORTH_TRIPS, FILE_TEAM);

  private static CalendarInfo calendar(String account, String name) {
    return new CalendarInfo(
        name, Optional.of(account), Optional.empty(), Kind.EVENTS, Origin.SYSTEM);
  }

  private static CalendarInfo file(String name) {
    return new CalendarInfo(name, Optional.empty(), Optional.empty(), Kind.EVENTS, Origin.FILE);
  }

  private static List<CalendarInfo> shown(List<String> only, List<String> hidden) {
    CalendarNames names = new CalendarNames(only, hidden);
    return ALL.stream().filter(names::shows).toList();
  }

  @Test
  void withoutAnItemAllAreShown() {
    assertEquals(ALL, shown(List.of(), List.of()));
    assertEquals(ALL, ALL.stream().filter(CalendarNames.ALL::shows).toList());
  }

  @Test
  void aNameStandsForEveryCalendarThatHasIt() {
    assertEquals(List.of(NORTH_TEAM, SOUTH_TEAM, FILE_TEAM), shown(List.of("Team"), List.of()));
    assertEquals(List.of(NORTH_TRIPS), shown(List.of(), List.of("Team")));
  }

  @Test
  void aNameWithItsAccountStandsForThatOne() {
    assertEquals(List.of(SOUTH_TEAM), shown(List.of("South/Team"), List.of()));
    assertEquals(
        List.of(NORTH_TEAM, NORTH_TRIPS, FILE_TEAM), shown(List.of(), List.of("South/Team")));
    assertEquals(List.of(), shown(List.of("West/Team"), List.of()));
  }

  @Test
  void hiddenWins() {
    assertEquals(List.of(), shown(List.of("Team"), List.of("Team")));
    assertEquals(List.of(SOUTH_TEAM, FILE_TEAM), shown(List.of("Team"), List.of("North/Team")));
    assertEquals(List.of(), shown(List.of("North/Team"), List.of("Team")));
  }

  @Test
  void namesAreComparedToTheCharacter() {
    for (String item :
        List.of(
            "team",
            "Team ",
            " Team",
            "north/Team",
            "North/team",
            "North /Team",
            "North/ Team",
            "/Team",
            "North/")) {
      assertEquals(ALL, shown(List.of(), List.of(item)), item);
    }
  }

  @Test
  void aNameMayHaveTheSeparator() {
    CalendarInfo file = file("North/Team");
    CalendarInfo deep = calendar("North", "Team/Away");

    assertFalse(new CalendarNames(List.of(), List.of("North/Team")).shows(file));
    assertFalse(new CalendarNames(List.of(), List.of("North/Team/Away")).shows(deep));
    assertFalse(new CalendarNames(List.of(), List.of("Team/Away")).shows(deep));
    assertTrue(new CalendarNames(List.of(), List.of("North/Team")).shows(deep));
  }

  @Test
  void eventsAndRemindersAlike() {
    CalendarNames names = new CalendarNames(List.of(), List.of("North/Team"));
    SystemEvent event =
        SystemEvent.allDay("A", DAY, DAY, "Team", Optional.empty(), Optional.empty());
    SystemReminder reminder = SystemReminder.undated("A", "Team");

    assertTrue(names.shows(event));
    assertTrue(names.shows(reminder));
    assertFalse(names.shows(event.withAccount(Optional.of("North"))));
    assertFalse(names.shows(reminder.withAccount(Optional.of("North"))));
    assertTrue(names.shows(event.withAccount(Optional.of("South"))));
    assertTrue(names.shows(reminder.withAccount(Optional.of("South"))));
  }

  @Test
  void aHolidayIsInNoCalendar() {
    SystemEvent holiday = SystemEvent.holiday("A", DAY, "Team");

    assertTrue(new CalendarNames(List.of("Trips"), List.of("Team")).shows(holiday));
  }

  @Test
  void theItemToWrite() {
    assertEquals(Optional.of("Trips"), CalendarNames.itemFor(NORTH_TRIPS, ALL));
    assertEquals(Optional.of("North/Team"), CalendarNames.itemFor(NORTH_TEAM, ALL));
    assertEquals(Optional.of("South/Team"), CalendarNames.itemFor(SOUTH_TEAM, ALL));
    assertEquals(Optional.of("Team"), CalendarNames.itemFor(NORTH_TEAM, List.of()));
    // It has no account to tell it by.
    assertEquals(Optional.of("Team"), CalendarNames.itemFor(FILE_TEAM, ALL));
  }

  /** The name alone would hide the calendar of an account too. */
  @Test
  void theItemOfANameThatReadsAsAnother() {
    CalendarInfo odd = calendar("West", "North/Team");

    assertEquals(
        Optional.of("West/North/Team"), CalendarNames.itemFor(odd, List.of(odd, NORTH_TEAM)));
    assertEquals(Optional.of("North/Team"), CalendarNames.itemFor(odd, List.of(odd, SOUTH_TEAM)));
  }

  @Test
  void theItemStandsForItsCalendar() {
    CalendarInfo nameless = calendar("North", "");
    // What is before its first separator is not its account.
    CalendarInfo divided = calendar("North/East", "Team");

    assertEquals(Optional.of("North/"), CalendarNames.itemFor(nameless, ALL));
    assertEquals(Optional.of("Team"), CalendarNames.itemFor(divided, ALL));
    assertEquals(Optional.empty(), CalendarNames.itemFor(file(" "), ALL));
    for (CalendarInfo one : List.of(nameless, divided, NORTH_TEAM, FILE_TEAM)) {
      String item = CalendarNames.itemFor(one, ALL).orElseThrow();
      assertFalse(new CalendarNames(List.of(), List.of(item)).shows(one));
    }
  }

  @Test
  void aCalendarAndAListOfOneAccountHaveOneItem() {
    CalendarInfo list =
        new CalendarInfo(
            "Trips", Optional.of("North"), Optional.of("#102030"), Kind.REMINDERS, Origin.SYSTEM);

    assertEquals(Optional.of("Trips"), CalendarNames.itemFor(list, List.of(list, NORTH_TRIPS)));
    assertFalse(new CalendarNames(List.of(), List.of("Trips")).shows(list));
  }

  @Test
  void noNameIsInItsDescription() {
    assertEquals(
        "CalendarNames[only=1, hidden=2]",
        new CalendarNames(List.of("Zqx"), List.of("Zqx", "Zqx/Zqx")).toString());
  }
}
