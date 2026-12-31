package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DateInput.Problem;
import orgami.app.model.DateInput.Reading;
import orgami.app.model.DateInput.Rejected;
import orgami.app.model.DateInput.Typed;
import orgami.app.write.DateDraft.Times;
import orgami.orgcore.timestamp.ClockTime;

class DateInputTest {
  /** A Thursday. */
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);

  private static final LocalDate SHOWN = LocalDate.of(2024, 4, 20);

  private static Reading read(Language language, String text) {
    return new DateInput(Messages.load(language), TODAY, SHOWN).read(text);
  }

  private static String show(Reading reading) {
    return switch (reading) {
      case Rejected(Problem problem, _) -> problem.name();
      case Typed(var day, var times) ->
          (day.map(LocalDate::toString).orElse("")
                  + " "
                  + times.map(DateInputTest::show).orElse(""))
              .strip();
    };
  }

  private static String show(Times times) {
    return show(times.start()) + times.end().map(end -> "-" + show(end)).orElse("");
  }

  private static String show(ClockTime time) {
    return "%02d:%02d".formatted(time.hour(), time.minute());
  }

  /** The forms of plan/UI.md §6. */
  @ParameterizedTest
  @CsvSource({
    "'', ''",
    "2024-03-05, 2024-03-05",
    "., 2024-02-29",
    "today, 2024-02-29",
    "TOMORROW, 2024-03-01",
    "yesterday, 2024-02-28",
    "+0, 2024-02-29",
    "+3d, 2024-03-03",
    "+3, 2024-03-03",
    "-1w, 2024-02-22",
    "+1m, 2024-03-29",
    "+1y, 2025-02-28",
    "++2d, 2024-04-22",
    "++2, 2024-04-22",
    "--1w, 2024-04-13",
    "thu, 2024-02-29",
    "fri, 2024-03-01",
    "Wednesday, 2024-03-06",
    "29, 2024-02-29",
    "15, 2024-03-15",
    "15 mar, 2024-03-15",
    "mar 15, 2024-03-15",
    "15 jan, 2025-01-15",
    "15 jan. 2024, 2024-01-15",
    "03-15, 2024-03-15",
    "2-28, 2025-02-28",
    "15.3., 2024-03-15",
    "15.3.2025, 2025-03-15",
    "14:00, 14:00",
    "9:30, 09:30",
    "14:00-15:30, 14:00-15:30",
    "14:00–15:30, 14:00-15:30",
    "14:00+1:30, 14:00-15:30",
    "23:00+2, 23:00-25:00",
    "2pm, 14:00",
    "12am, 00:00",
    "2:30pm, 14:30",
    "14h, 14:00",
    "14h30-16h, 14:30-16:00",
    "fri 14:00, 2024-03-01 14:00",
    "14:00-15:30 +3d, 2024-03-03 14:00-15:30",
    "15 mar 2025 9h, 2025-03-15 09:00",
  })
  void understands(String text, String expected) {
    assertEquals(expected, show(read(Language.ENGLISH, text)));
  }

  @ParameterizedTest
  @CsvSource({
    "ven, 2024-03-01",
    "vendredi 14h, 2024-03-01 14:00",
    "fri, 2024-03-01",
    "demain, 2024-03-01",
    "aujourd’hui, 2024-02-29",
    "hier, 2024-02-28",
    "tomorrow, 2024-03-01",
    "mar, 2024-03-05",
    "15 fevrier, 2025-02-15",
    "15 février, 2025-02-15",
    "15 août, 2024-08-15",
    "15 aug, 2024-08-15",
  })
  void understandsFrenchAndEnglishNamesInFrench(String text, String expected) {
    assertEquals(expected, show(read(Language.FRENCH, text)));
  }

  @ParameterizedTest
  @CsvSource({
    "xyz, UNKNOWN",
    "fr, UNKNOWN",
    "3/5, UNKNOWN",
    "fri sat, UNKNOWN",
    "<2024-03-05 Tue>, UNKNOWN",
    "+3x, UNKNOWN",
    "2024-02-30, NO_SUCH_DAY",
    "30.2., NO_SUCH_DAY",
    "31 jun, NO_SUCH_DAY",
    "0, NO_SUCH_DAY",
    "13-01, NO_SUCH_DAY",
    "2024-03, SEVERAL_DAYS",
    "2024, SEVERAL_DAYS",
    "15:00-14:00, INVALID_TIME",
    "9:5, INVALID_TIME",
    "14:60, INVALID_TIME",
    "13pm, INVALID_TIME",
    "30:00, INVALID_TIME",
    "14:00 15:00, SEVERAL_TIMES",
  })
  void rejects(String text, Problem expected) {
    assertEquals(expected.name(), show(read(Language.ENGLISH, text)));
  }

  @Test
  void aNameOfSeveralIsNotGuessed() {
    assertEquals("AMBIGUOUS", show(read(Language.FRENCH, "15 jui")));
  }

  @ParameterizedTest
  @EnumSource
  void everyProblemIsExplainedInBothLanguages(Problem problem) {
    for (Language language : Language.values()) {
      Messages messages = Messages.load(language);
      assertTrue(messages.find(problem.key()).isPresent(), problem.name());
      assertFalse(messages.text(problem.key(), "word").isBlank());
    }
  }

  @Test
  void aTimeOfItsOwnField() {
    assertEquals(Optional.of(new ClockTime(9, 30)), DateInput.time(" 9:30 "));
    assertEquals(Optional.of(new ClockTime(25, 0)), DateInput.time("25:00"));
    assertEquals(Optional.empty(), DateInput.time("14"));
    assertEquals(Optional.empty(), DateInput.time(""));
  }

  /** Of several entries each has a date of its own, so that a date that is shown means each. */
  @ParameterizedTest
  @CsvSource({
    "++2d, 2 DAYS",
    "++2, 2 DAYS",
    "--1w, -1 WEEKS",
    "++3m, 3 MONTHS",
    "--1y, -1 YEARS",
    "+2d, ''",
    "2024-03-05, ''",
    "++1d ++1d, ''",
    "'', ''",
  })
  void aMoveIsRead(String text, String move) {
    assertEquals(
        move,
        DateInput.shift(text).map(shift -> shift.amount() + " " + shift.unit().name()).orElse(""));
  }

  /** Emacs does the same: oracle {@code schedule-typed-past-day} and {@code -future-day}. */
  @ParameterizedTest
  @CsvSource({
    "5, 2024-03-05, 2024-02-05",
    "29, 2024-02-29, 2024-02-29",
    "2-10, 2025-02-10, 2024-02-10",
    "feb 10, 2025-02-10, 2024-02-10",
    "3-10, 2024-03-10, 2024-03-10",
    "2023-02-10, 2023-02-10, 2023-02-10",
    "+3, 2024-03-03, 2024-03-03",
    "monday, 2024-03-04, 2024-03-04",
  })
  void aDayWithoutItsYearIsTheNextOneUnlessThePreferencesSayOtherwise(
      String text, String next, String present) {
    Messages messages = Messages.load(Language.ENGLISH);
    assertEquals(next, show(new DateInput(messages, TODAY, TODAY).read(text)));
    messages.setDates(DateWordsTest.dates("prefer_future = false"));
    assertEquals(present, show(new DateInput(messages, TODAY, TODAY).read(text)));
  }

  /** The fields of the popover show a time in this way, and read it again. */
  @Test
  void theTimesThatAreShownAreRead() {
    for (String clock : List.of("24h", "12h")) {
      for (Language language : Language.values()) {
        Messages messages = Messages.load(language);
        messages.setDates(DateWordsTest.dates("clock = \"" + clock + "\""));
        DateWords words = new DateWords(messages, TODAY);
        DateInput input = new DateInput(messages, TODAY, TODAY);
        for (int minute = 0; minute < 26 * 60; minute += 5) {
          ClockTime time = new ClockTime(minute / 60, minute % 60);
          String shown = words.time(time, Optional.empty());
          assertEquals(Optional.of(time), DateInput.time(shown), shown);
          // An hour after midnight is typed as the end of a range only.
          if (minute < 24 * 60) {
            assertEquals(show(time), show(input.read(shown)), shown);
          }
        }
      }
    }
  }
}
