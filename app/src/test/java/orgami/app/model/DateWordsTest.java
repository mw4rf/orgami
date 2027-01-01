package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.SampleAgenda;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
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

  // --- As the preferences ask for --------------------------------------------

  private static DateWords asked(Language language, String dates) {
    Messages messages = Messages.load(language);
    messages.setDates(dates(dates));
    return new DateWords(messages, SampleAgenda.TODAY);
  }

  static DatePreferences dates(String keys) {
    PreferencesResult read =
        new PreferencesReader().read("[dates]\n" + keys.replace(", ", "\n") + "\n");
    assertEquals(List.of(), read.problems());
    return read.preferences().dates();
  }

  @Test
  void theNameOfTheNoteOfADayHasTheFormatToo() {
    LocalDate near = LocalDate.of(2026, 1, 12);
    LocalDate far = LocalDate.of(2025, 1, 12);
    DateWords iso = asked(Language.ENGLISH, "format = \"iso\"");
    assertEquals("Journal of 2026-01-12", iso.journal(near));
    DateWords numeric = asked(Language.FRENCH, "format = \"numeric\"");
    assertEquals("Journal du 12/01", numeric.journal(near));
    assertEquals("Journal du 12/01/2025", numeric.journal(far));
  }

  /** Each day loses the same at each step, and the days that have a name keep it. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "text | 2026-12-02 | Aujourd’hui, mercredi 2 décembre 2026; Aujourd’hui, mercredi 2 décembre;"
            + " Aujourd’hui, mer. 2 décembre; Aujourd’hui, mer. 2 déc.; Aujourd’hui, 2 déc.",
        "text | 2026-12-01 | Hier, mardi 1er décembre 2026; Hier, mardi 1er décembre;"
            + " Hier, mar. 1er décembre; Hier, mar. 1 déc.; Hier, 1 déc.",
        "text | 2026-11-30 | Lundi 30 novembre 2026; Lundi 30 novembre; Lun. 30 novembre; Lun. 30 nov.; 30 nov.",
        "text | 2025-11-30 | Dimanche 30 novembre 2025; Dim. 30 nov. 2025; 30 nov. 2025",
        "iso | 2026-12-02 | Aujourd’hui, mercredi 2026-12-02; Aujourd’hui, mer. 2026-12-02;"
            + " Aujourd’hui, 2026-12-02",
        "numeric | 2026-11-30 | Lundi 30/11/2026; Lundi 30/11; Lun. 30/11; 30/11",
      })
  void theHeadsOfDaysAreShortenedByOneRule(String format, LocalDate day, String forms) {
    DateWords words = asked(Language.FRENCH, "format = \"" + format + "\"");
    assertEquals(forms, String.join("; ", words.headings(day)));
    assertEquals(words.title(day), words.headings(day).getFirst());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "text | 9 déc. | 16 avr. 2027 | Aujourd’hui, mercredi 2 décembre 2026",
        "iso | 2026-12-09 | 2027-04-16 | Aujourd’hui, mercredi 2026-12-02",
        "numeric | 09/12 | 16/04/2027 | Aujourd’hui, mercredi 02/12/2026",
      })
  void theFormatIsThatOfEveryDate(String format, String near, String far, String title) {
    DateWords words = asked(Language.FRENCH, "format = \"" + format + "\"");
    assertEquals(near, words.relative(LocalDate.of(2026, 12, 9)));
    assertEquals(far, words.relative(LocalDate.of(2027, 4, 16)));
    assertEquals("Demain", words.relative(LocalDate.of(2026, 12, 3)));
    assertEquals(title, words.title(SampleAgenda.TODAY));
    assertEquals(far, words.shorterTitles(LocalDate.of(2027, 4, 16)).getLast());
    // A note keeps the title that it was given in another format.
    assertEquals(true, words.isOnlyDate("2 déc. 2026", SampleAgenda.TODAY));
    assertEquals(true, words.isOnlyDate("Mercredi 2 décembre 2026", SampleAgenda.TODAY));
    assertEquals(true, words.isOnlyDate(title.replaceFirst(".*, ", ""), SampleAgenda.TODAY));
  }

  @ParameterizedTest
  @CsvSource({
    "0, 0, 12:00 AM",
    "0, 5, 12:05 AM",
    "9, 30, 9:30 AM",
    "12, 0, 12:00 PM",
    "23, 59, 11:59 PM",
    "24, 0, 24:00",
    "25, 0, 25:00",
  })
  void theClockMayHaveTwoHalves(int hour, int minute, String expected) {
    DateWords words = asked(Language.ENGLISH, "clock = \"12h\"");
    assertEquals(expected, words.time(new ClockTime(hour, minute), Optional.empty()));
  }

  @Test
  void aTimeToTheSecondHasTheClockThatIsAskedFor() {
    LocalTime time = LocalTime.of(14, 5, 9);
    assertEquals("14:05:09", english.exact(time));
    assertEquals("2:05:09 PM", asked(Language.ENGLISH, "clock = \"12h\"").exact(time));
  }

  @Test
  void theDaysNearTodayMayBeDates() {
    DateWords words = asked(Language.ENGLISH, "relative = false");
    assertEquals("2 Dec", words.relative(SampleAgenda.TODAY));
    assertEquals("3 Dec", words.relative(LocalDate.of(2026, 12, 3)));
    assertEquals("30 Nov", words.relative(LocalDate.of(2026, 11, 30)));
    assertEquals("Wednesday 2 December 2026", words.title(SampleAgenda.TODAY));
  }

  @ParameterizedTest
  @CsvSource({
    "0, 2026-12-01, Yesterday",
    "0, 2026-11-30, 30 Nov",
    "2, 2026-11-30, 2 days ago",
    "2, 2026-11-29, 29 Nov",
    "365, 2025-12-02, 365 days ago",
    "365, 2025-12-01, 1 Dec 2025",
  })
  void thePastDaysAreCountedUpToTheNumberAskedFor(int most, LocalDate day, String expected) {
    assertEquals(expected, asked(Language.ENGLISH, "past_days_counted = " + most).relative(day));
  }

  /** The names that a template of a note writes: as within a sentence, in each language. */
  @Test
  void theNamesForTheTemplatesOfNotes() {
    assertEquals(DateNames.ENGLISH, DateWords.names(Messages.load(Language.ENGLISH)));
    DateNames names = DateWords.names(Messages.load(Language.FRENCH));
    assertEquals("mercredi", names.days().get(2));
    assertEquals("décembre", names.months().getLast());
  }
}
