package orgami.app.links;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.stream.Collectors;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;

/** The days that a typed text offers, in the languages of the interface. */
class DayChoicesTest {
  /** A Wednesday. */
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 3);

  @ParameterizedTest
  @CsvSource({
    "ENGLISH, tomorrow, 2027-02-04",
    "ENGLISH, demain, ''",
    "FRENCH, demain, 2027-02-04",
    "FRENCH, tomorrow, 2027-02-04",
    "FRENCH, aujourd'hui, 2027-02-03",
    "FRENCH, friday, 2027-02-05",
    "FRENCH, vendredi, 2027-02-05",
    "ENGLISH, 2027-03-01, 2027-03-01",
    "FRENCH, 1.3.2027, 2027-03-01",
    "ENGLISH, 03-01, 2027-03-01",
    "ENGLISH, 2027-02-30, ''",
    "ENGLISH, 3, ''",
    "ENGLISH, 3 ponds, ''",
    "ENGLISH, 2027-03-01 10:00, ''",
    "ENGLISH, pond, ''"
  })
  void aTextFindsItsDay(Language language, String typed, String expected) {
    assertEquals(
        expected,
        DayChoices.of(Messages.load(language), TODAY).candidates(typed).stream()
            .map(one -> one.day().toString())
            .collect(Collectors.joining(" ")));
  }
}
