package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.SampleAgenda;
import orgami.orgcore.timestamp.ClockTime;

/** Today is Wednesday 2 December 2026. */
class DateWordsTest {
  private final DateWords english = words(Language.ENGLISH);
  private final DateWords french = words(Language.FRENCH);

  @ParameterizedTest
  @CsvSource({
    "2026-12-02, Today, Aujourd’hui",
    "2026-12-03, Tomorrow, Demain",
    "2026-12-01, Yesterday, Hier",
    "2026-12-04, Friday, Vendredi",
    "2026-12-08, Tuesday, Mardi",
    "2026-12-09, 9 Dec, 9 déc.",
    "2026-11-30, 2 days ago, il y a 2 jours",
    "2026-11-02, 30 days ago, il y a 30 jours",
    "2026-11-01, 1 Nov, 1 nov.",
    "2027-04-16, 16 Apr 2027, 16 avr. 2027",
  })
  void aDateIsRelativeToToday(LocalDate day, String inEnglish, String inFrench) {
    assertEquals(inEnglish, english.relative(day));
    assertEquals(inFrench, french.relative(day));
  }

  @ParameterizedTest
  @CsvSource({
    "2026-01-12, Journal of 12 January, Journal du 12 janvier",
    "2026-08-01, Journal of 1 August, Journal du 1er août",
    "2025-01-12, Journal of 12 January 2025, Journal du 12 janvier 2025",
    "2027-01-01, Journal of 1 January 2027, Journal du 1er janvier 2027",
  })
  void theNoteOfADayHasItsNameInWords(LocalDate day, String inEnglish, String inFrench) {
    assertEquals(inEnglish, english.journal(day));
    assertEquals(inFrench, french.journal(day));
  }

  @Test
  void theTitleOfADayHasItsDate() {
    assertEquals("Today, Wednesday 2 December 2026", english.title(SampleAgenda.TODAY));
    assertEquals("Tuesday 23 February 2027", english.title(LocalDate.of(2027, 2, 23)));
    assertEquals("Vendredi 1er janvier 2027", french.title(LocalDate.of(2027, 1, 1)));
    assertEquals("Août 2027", french.month(YearMonth.of(2027, 8)));
    assertEquals(List.of("Févr. 2027", "Févr."), french.shorterMonths(YearMonth.of(2027, 2)));
    assertEquals("Mercredi", french.dayName(LocalDate.of(2027, 2, 3)));
    assertEquals("Mer", french.shortDayName(LocalDate.of(2027, 2, 3)));
  }

  @ParameterizedTest
  @CsvSource({
    "2026-12-02, true",
    "20261202, true",
    "2026-12-02 Wednesday, true",
    "<2026-12-02 Wed>, true",
    "2026-12-02 mercredi, true",
    "Mercredi 2 décembre 2026, true",
    "2 déc. 2026, true",
    "2026-12-03, false",
    "2026-12-02 Thursday, false",
    "2026-12-02 Snow, false",
    "The first snow, false",
    "'', false",
  })
  void aTitleMayBeOnlyTheDateOfItsDay(String title, boolean only) {
    assertEquals(only, french.isOnlyDate(title, SampleAgenda.TODAY));
  }

  @Test
  void timesHaveTwentyFourHours() {
    assertEquals("9:05", english.time(new ClockTime(9, 5), Optional.empty()));
    assertEquals(
        "14:00–15:30", french.time(new ClockTime(14, 0), Optional.of(new ClockTime(15, 30))));
  }

  private static DateWords words(Language language) {
    return new DateWords(Messages.load(language), SampleAgenda.TODAY);
  }
}
