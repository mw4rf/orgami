package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class PlaceholdersTest {
  private static final LocalDate DAY = LocalDate.of(987, 6, 5);

  private static String fill(String text) {
    return Placeholders.fill(
        text, word -> word.equals("title") ? "a {dd} }} $1 \\" : Placeholders.ofDay(word, DAY));
  }

  @Test
  void whatIsFilled() {
    assertEquals("0987-06-05", fill("{yyyy}-{MM}-{dd}"));
    assertEquals("<a {dd} }} $1 \\>", fill("<{title}>"), "what is put in is not read again");
    assertEquals("{dd} {05} {{ } { {} {3} {a b}", fill("{{dd}} {{{dd}}} {{{{ } { {} {3} {a b}"));
    assertEquals("\\usepackage{geometry}", fill("\\usepackage{{geometry}}"));
  }

  @Test
  void theWordsInBraces() {
    assertEquals(
        List.of("a", "title"), Placeholders.in("{a} {{b}} {c d} {{{title}}} {3} {").toList());
  }

  @Test
  void othersAreADefectHere() {
    assertThrows(IllegalArgumentException.class, () -> fill("{x}"));
    assertThrows(IllegalArgumentException.class, () -> Placeholders.ofDay("HH", DAY));
  }

  /** The year of a week is that of its Thursday (ISO 8601), whatever the date says. */
  @Test
  void weeksAtTheTurnOfTheYear() {
    Map<String, String> weeks =
        Map.of(
            "2026-12-27", "2026-W52",
            "2026-12-28", "2026-W53",
            "2027-01-01", "2026-W53",
            "2027-01-03", "2026-W53",
            "2027-01-04", "2027-W01",
            "2024-12-29", "2024-W52",
            "2024-12-30", "2025-W01",
            "2023-01-01", "2022-W52");
    weeks.forEach((day, week) ->
        assertEquals(
            week,
            Placeholders.fill(
                "{xxxx}-W{ww}", word -> Placeholders.ofDay(word, LocalDate.parse(day))),
            day));
  }

  @Test
  void theTimeHasTwoDigits() {
    LocalDateTime now = LocalDateTime.of(2024, 2, 9, 6, 5, 4);
    assertEquals(
        "2024 060504",
        Placeholders.fill(
            "{yyyy} {HH}{mm}{ss}", word -> Placeholders.ofTime(word, now.toLocalDate(), now)));
  }

  @Test
  void aPatternKnowsTheNames() {
    Pattern names = Placeholders.pattern("dd/a.b {{x}} {xxxx}-W{ww}.org");
    assertTrue(names.matcher("dd/a.b {x} 2026-W53.org").matches());
    for (String other :
        List.of("11/a.b {x} 2026-W53.org", "dd/a-b {x} 2026-W53.org", "dd/a.b {x} 2026-W5.org")) {
      assertFalse(names.matcher(other).matches(), other);
    }
  }

  /** The names are given: those of French are here as the interface would give them. */
  @Test
  void theNamesOfDaysAndMonthsAreInTheLanguageThatIsGiven() {
    DateNames french =
        new DateNames(
            List.of("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"),
            List.of(
                "janvier",
                "f\u00E9vrier",
                "mars",
                "avril",
                "mai",
                "juin",
                "juillet",
                "ao\u00FBt",
                "septembre",
                "octobre",
                "novembre",
                "d\u00E9cembre"));
    LocalDateTime now = LocalDateTime.of(2024, 2, 9, 6, 5, 4);
    assertEquals("Thursday 1 August 2024 06:05, W31", inWords(now, DateNames.ENGLISH));
    assertEquals("jeudi 1 ao\u00FBt 2024 06:05, W31", inWords(now, french));
    assertThrows(IllegalArgumentException.class, () -> new DateNames(List.of(), List.of()));
  }

  private static String inWords(LocalDateTime now, DateNames names) {
    return Placeholders.fill(
        "{EEEE} {d} {MMMM} {yyyy} {HH}:{mm}, W{ww}",
        word -> Placeholders.inWords(word, LocalDate.of(2024, 8, 1), now, names));
  }
}
