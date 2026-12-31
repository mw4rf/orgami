package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.links.DayCompletion.Candidate;
import orgami.engine.links.DayCompletion.Words;

/** The days that a typed text offers. */
class DayCompletionTest {
  /** A Wednesday. */
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 3);

  private static final Words FRENCH =
      new Words(
          "Aujourd’hui",
          "Demain",
          "Hier",
          List.of("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"));

  private final DayCompletion days =
      new DayCompletion(
          FRENCH,
          TODAY,
          text -> text.equals("4.2.") ? Optional.of(TODAY.plusDays(1)) : Optional.empty());

  @ParameterizedTest
  @CsvSource({
    "today, 2027-02-03 Today",
    "TOM, 2027-02-04 Tomorrow",
    "yest, 2027-02-02 Yesterday",
    "aujourd'h, 2027-02-03 Aujourd’hui",
    "dem, 2027-02-04 Demain",
    "hi, 2027-02-02 Hier",
    "fri, 2027-02-05 Friday",
    "vendredi, 2027-02-05 vendredi",
    "wed, 2027-02-10 Wednesday"
  })
  void aWordFindsItsDay(String typed, String expected) {
    assertEquals(List.of(expected), shown(typed));
  }

  @Test
  void theNearestComesFirst() {
    assertEquals(
        List.of("2027-02-08 Monday", "2027-02-09 mardi", "2027-02-10 mercredi"), shown("m"));
  }

  private List<String> shown(String typed) {
    return days.candidates(typed).stream().map(DayCompletionTest::shown).toList();
  }

  private static String shown(Candidate one) {
    return one.day() + one.word().map(word -> " " + word).orElse("");
  }

  @Test
  void withoutATextAllDaysAreThereOnce() {
    assertEquals(
        List.of(
            "2027-02-03 Aujourd’hui",
            "2027-02-04 Demain",
            "2027-02-02 Hier",
            "2027-02-05 vendredi",
            "2027-02-06 samedi",
            "2027-02-07 dimanche",
            "2027-02-08 lundi",
            "2027-02-09 mardi",
            "2027-02-10 mercredi"),
        shown(" "));
  }

  @Test
  void aDateInFiguresIsItsDay() {
    assertEquals(
        List.of(new Candidate(LocalDate.of(2028, 2, 29), Optional.empty())),
        days.candidates("2028-02-29"));
    assertEquals(
        List.of(new Candidate(TODAY.plusDays(1), Optional.empty())), days.candidates(" 4.2. "));
    assertEquals(List.of(), days.candidates("2027-02-30"));
    assertEquals(List.of(), days.candidates("2027-02"));
  }

  @Test
  void anotherTextFindsNothing() {
    assertEquals(List.of(), days.candidates("beds"));
    assertThrows(IllegalArgumentException.class, () -> new Words("a", "b", "c", List.of("d")));
  }
}
