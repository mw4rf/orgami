package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.engine.journal.JournalPeriod.IsoWeek;
import orgami.engine.preferences.NotePeriod;

class JournalPeriodTest {
  /** 2026 has 53 ISO weeks: it starts on a Thursday. The last one ends on 3 January 2027. */
  @ParameterizedTest
  @CsvSource({
    "2026-12-29, MONDAY, 2026-12-28, 2027-01-03, 2026, 53, true",
    "2027-01-03, MONDAY, 2026-12-28, 2027-01-03, 2026, 53, true",
    "2027-01-04, MONDAY, 2027-01-04, 2027-01-10, 2027, 1, true",
    "2026-12-29, SUNDAY, 2026-12-27, 2027-01-02, 2026, 53, false",
    "2027-01-03, SUNDAY, 2027-01-03, 2027-01-09, 2027, 1, false",
    "2026-12-29, SATURDAY, 2026-12-26, 2027-01-01, 2026, 53, false",
    "2027-01-04, TUESDAY, 2026-12-29, 2027-01-04, 2026, 53, false",
    "2027-01-01, FRIDAY, 2027-01-01, 2027-01-07, 2027, 1, false",
    "2027-01-01, THURSDAY, 2026-12-31, 2027-01-06, 2026, 53, false",
    "2024-12-31, MONDAY, 2024-12-30, 2025-01-05, 2025, 1, true",
    "2024-02-29, MONDAY, 2024-02-26, 2024-03-03, 2024, 9, true",
  })
  void aWeek(
      LocalDate day,
      DayOfWeek start,
      LocalDate first,
      LocalDate last,
      int year,
      int number,
      boolean iso) {
    JournalPeriod week = JournalPeriod.of(NotePeriod.WEEK, day, start);

    assertEquals(first, week.first());
    assertEquals(last, week.last());
    assertEquals(new IsoWeek(year, number), week.isoWeek());
    assertEquals(iso, week.isIsoWeek());
    assertEquals(first, week.firstShown());
    assertEquals(last, week.lastShown());
    assertEquals(List.of(), week.parts());
  }

  /** The week of the note has four of the days or more, wherever the weeks start. */
  @ParameterizedTest
  @EnumSource(DayOfWeek.class)
  void theNoteIsOfTheWeekThatHasMostOfTheDays(DayOfWeek start) {
    JournalPeriod week = JournalPeriod.of(NotePeriod.WEEK, LocalDate.of(2026, 1, 1), start);
    for (int i = 0; i < 110; i++) {
      LocalDate monday = NotePeriod.WEEK.start(week.dayOfNote());
      long shared =
          week.first()
              .datesUntil(week.last().plusDays(1))
              .filter(day -> NotePeriod.WEEK.start(day).equals(monday))
              .count();
      assertTrue(shared >= 4);
      assertEquals(week.isIsoWeek(), shared == 7);
      week = week.next();
    }
  }

  @ParameterizedTest
  @CsvSource({
    "2024-02-29, MONDAY, 2024-02-01, 2024-02-29, 2024-01-29, 2024-03-03, 5",
    "2024-02-01, SUNDAY, 2024-02-01, 2024-02-29, 2024-01-28, 2024-03-02, 5",
    "2027-02-10, MONDAY, 2027-02-01, 2027-02-28, 2027-02-01, 2027-02-28, 4",
    "2027-01-31, MONDAY, 2027-01-01, 2027-01-31, 2026-12-28, 2027-01-31, 5",
    "2026-08-15, MONDAY, 2026-08-01, 2026-08-31, 2026-07-27, 2026-09-06, 6",
  })
  void aMonthIsShownByWholeWeeks(
      LocalDate day,
      DayOfWeek start,
      LocalDate first,
      LocalDate last,
      LocalDate firstShown,
      LocalDate lastShown,
      int weeks) {
    JournalPeriod month = JournalPeriod.of(NotePeriod.MONTH, day, start);

    assertEquals(first, month.first());
    assertEquals(last, month.last());
    assertEquals(firstShown, month.firstShown());
    assertEquals(lastShown, month.lastShown());
    assertEquals(weeks, month.parts().size());
    assertEquals(firstShown, month.parts().getFirst().first());
    assertEquals(lastShown, month.parts().getLast().last());
  }

  @Test
  void aYearHasItsMonths() {
    JournalPeriod year =
        JournalPeriod.of(NotePeriod.YEAR, LocalDate.of(2024, 2, 29), DayOfWeek.SUNDAY);

    assertEquals(LocalDate.of(2024, 1, 1), year.first());
    assertEquals(LocalDate.of(2024, 12, 31), year.last());
    assertEquals(year.first(), year.firstShown());
    assertEquals(year.last(), year.lastShown());
    assertEquals(12, year.parts().size());
    assertEquals(LocalDate.of(2024, 2, 29), year.parts().get(1).last());
  }

  @ParameterizedTest
  @EnumSource(NotePeriod.class)
  void thePeriodsFollowEachOther(NotePeriod kind) {
    JournalPeriod period = JournalPeriod.of(kind, LocalDate.of(2023, 11, 8), DayOfWeek.SUNDAY);
    for (int i = 0; i < 60; i++) {
      JournalPeriod next = period.next();
      assertEquals(period.last().plusDays(1), next.first());
      assertEquals(period, next.previous());
      assertEquals(period, JournalPeriod.of(kind, period.last(), DayOfWeek.SUNDAY));
      assertTrue(period.contains(period.first()) && period.contains(period.last()));
      assertTrue(!period.contains(next.first()) && !next.contains(period.last()));
      period = next;
    }
  }

  @Test
  void aPeriodStartsOnItsFirstDay() {
    LocalDate tuesday = LocalDate.of(2027, 2, 2);
    for (NotePeriod kind : NotePeriod.values()) {
      assertThrows(
          IllegalArgumentException.class, () -> new JournalPeriod(kind, tuesday, DayOfWeek.MONDAY));
    }
  }
}
