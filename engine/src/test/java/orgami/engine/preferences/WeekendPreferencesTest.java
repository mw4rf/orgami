package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The days of the weekend, and which views are without them. */
class WeekendPreferencesTest {
  private static final Set<DayOfWeek> WEEKEND = Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

  private static CalendarPreferences read(String text) {
    return new PreferencesReader().read(text).preferences().calendar();
  }

  @Test
  void aWeekendIsShownAndHasNoShadeAtFirst() {
    CalendarPreferences calendar = read("");
    assertEquals(WEEKEND, Set.copyOf(calendar.weekendDays()));
    assertEquals(Set.of(), calendar.shadedDays());
    assertEquals(Set.of(), calendar.hiddenInWeek());
    assertEquals(Set.of(), calendar.hiddenInMonth());
  }

  @Test
  void eachKeyIsForItsView() {
    assertEquals(WEEKEND, read("calendar.shade_weekends = true").shadedDays());
    CalendarPreferences week = read("calendar.week.show_weekends = false");
    assertEquals(WEEKEND, week.hiddenInWeek());
    assertEquals(Set.of(), week.hiddenInMonth());
    CalendarPreferences month = read("calendar.month.show_weekends = false");
    assertEquals(Set.of(), month.hiddenInWeek());
    assertEquals(WEEKEND, month.hiddenInMonth());
  }

  @Test
  void aWeekendMayBeOnOtherDaysOrOnNone() {
    String all =
        "calendar.shade_weekends = true\ncalendar.week.show_weekends = false\n"
            + "calendar.weekend_days = ";
    assertEquals(Set.of(DayOfWeek.FRIDAY), read(all + "[\"friday\"]").hiddenInWeek());
    assertEquals(Set.of(DayOfWeek.FRIDAY), read(all + "[\"friday\"]").shadedDays());
    assertEquals(List.of(), read(all + "[]").weekendDays());
    assertEquals(Set.of(), read(all + "[]").hiddenInWeek());
    assertEquals(Set.of(), read(all + "[]").shadedDays());
  }

  /** A week without a day would show nothing. */
  @Test
  void aWeekendOfSevenDaysHidesNone() {
    CalendarPreferences calendar =
        read(
            "calendar.week.show_weekends = false\ncalendar.month.show_weekends = false\n"
                + "calendar.weekend_days = [\"monday\", \"tuesday\", \"wednesday\", \"thursday\","
                + " \"friday\", \"saturday\", \"sunday\"]");
    assertEquals(7, calendar.weekendDays().size());
    assertEquals(Set.of(), calendar.hiddenInWeek());
    assertEquals(Set.of(), calendar.hiddenInMonth());
  }
}
