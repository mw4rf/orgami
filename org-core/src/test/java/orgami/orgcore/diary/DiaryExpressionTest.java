package orgami.orgcore.diary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.diary.DiaryArgument.Constant;
import orgami.orgcore.diary.DiaryArgument.OneOf;
import orgami.orgcore.diary.DiaryArgument.Whole;
import orgami.orgcore.diary.DiaryExpression.Found;

/**
 * The reader. That the days are those of Emacs is shown by the dumps of {@code
 * oracle/cases/agenda/diary-*.org}, which the engine compares.
 */
class DiaryExpressionTest {
  @Test
  void theArgumentsAreData() {
    String text = "x( diary-date\t'(1 -2 ) +3. t nil)y";

    Found found = DiaryExpression.parseAt(text, 1, text.length()).orElseThrow();

    assertEquals(text.length() - 1, found.end());
    assertEquals(
        new DiaryExpression(
            DiaryForm.DIARY_DATE,
            List.of(new OneOf(List.of(1L, -2L)), new Whole(3), Constant.TRUE, Constant.NIL)),
        found.expression());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "(",
        "()",
        "diary-date 1 2 3)",
        "(diary-date 1 2 3",
        "(diary-date 1 2)",
        "(diary-date 1 2 3 t 5)",
        "(diary-date 1 2 x)",
        "(diary-date 1 2 'x)",
        "(diary-date 1 2 (+ 1 2))",
        "(diary-date 1 2 (1 2))",
        "(diary-date 1 2 '(1 t))",
        "(diary-date 1 2 '(1 2)",
        "(diary-date 1 2 '3)",
        "(diary-date 1 2 3.5)",
        "(diary-date 1 2 1234567890)",
        "(diary-date 1 2 -)",
        "(diary-date 1 2 .)",
        "(diary-date 1 2 3 \"m)",
        "(diary-date 1 2 3 \"m\\\")",
        "(diary-date 1\n2 3)",
        "(diary-date 1 2 3 ; 4)",
        "(diary-date 1 2 [3])",
        "(diary-date 1 2 \u0663)",
        "(DIARY-DATE 1 2 3)",
        "(diary-dates 1 2 3)",
        "(org-calendar-holiday)",
        "((diary-date 1 2 3))",
        "(progn (diary-date 1 2 3))",
      })
  void anythingElseIsNoExpression(String text) {
    assertEquals(Optional.empty(), DiaryExpression.parseAt(text, 0, text.length()));
  }

  @Test
  void theEndIsNotToBeLookedBeyond() {
    String text = "(diary-date 1 2 3)";

    assertEquals(Optional.empty(), DiaryExpression.parseAt(text, 0, text.length() - 1));
  }

  /** Numbers of a kind that Emacs refuses, or that only its own tables explain. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "(diary-date \"1\" 2 3)",
        "(diary-float t t 2)",
        "(diary-float t 1 nil)",
        "(diary-float t 1 1 t)",
        "(diary-block 1 1 0 1 1 2024)",
        "(diary-block 1 1 2024 1 t 2024)",
        "(diary-cyclic 0 1 1 2024)",
        "(diary-cyclic t 1 1 2024)",
        "(diary-anniversary 1 t)",
        "(org-anniversary t 1 1)",
        "(org-class 2024 1 1 2024 12 31 t)",
        "(org-class 2024 1 1 2024 12 31 1 \"Christmas\")",
      })
  void argumentsOfAnotherKindGiveNoDays(String text) {
    assertEquals(Optional.empty(), read(text).rule(DateOrder.MONTH_DAY_YEAR, ""));
  }

  @ParameterizedTest
  @CsvSource({
    "MONTH_DAY_YEAR, 2024-03-05",
    "DAY_MONTH_YEAR, 2024-05-03",
    "YEAR_MONTH_DAY, ''",
  })
  void theOrderOfTheDateIsThatOfTheStyle(DateOrder order, String expected) {
    DiaryRule rule = read("(diary-date 3 5 2024)").rule(order, "x").orElseThrow();

    assertEquals(
        expected.isEmpty() ? List.of() : List.of(LocalDate.parse(expected)),
        IntStream.range(0, 366)
            .mapToObj(LocalDate.of(2024, 1, 1)::plusDays)
            .filter(day -> !rule.on(day).isEmpty())
            .toList());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '"',
      value = {
        "2001 | %d%s | 1st",
        "2002 | %s%s | 2nd",
        "2003 | %d%s | 3rd",
        "2011 | %d%s | 11th",
        "2112 | %d%s | 112th",
        "2121 | %d%s | 121st",
        "2004 | 100%% %d | 100% 4",
        "2004 | none | none",
      })
  void theTextOfAnAnniversaryHasTheYears(int year, String text, String expected) {
    DiaryRule rule = read("(org-anniversary 2000 5 4)").rule(DateOrder.MONTH_DAY_YEAR, text).get();

    assertEquals(List.of(expected), rule.on(LocalDate.of(year, 5, 4)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"%", "100% x", "%d %d", "%s %s %s", "%5d", "%x", "%1$s"})
  void anotherPatternGivesNoDays(String text) {
    assertEquals(
        Optional.empty(), read("(org-anniversary 2000 5 4)").rule(DateOrder.MONTH_DAY_YEAR, text));
    assertTrue(read("(diary-float t 1 1)").rule(DateOrder.MONTH_DAY_YEAR, text).isPresent());
  }

  /** Looking for the next day finds what looking at each day does. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "(org-anniversary 1990 5 4)",
        "(org-anniversary 2027 2 29)",
        "(org-anniversary 2010 13 10)",
        "(org-anniversary nil 12 31)",
        "(diary-float t 4 2)",
        "(diary-float '(1 12) 6 5)",
        "(diary-float 2 6 -7)",
        "(diary-float '() 3 3)",
        "(diary-float 12 1 1 30)",
        "(diary-block 2 27 2024 3 2 2031)",
        "(diary-block 3 2 2024 2 27 2024)",
        "(diary-block 12 31 2025 1 1 2026)",
        "(diary-cyclic 1 12 31 2025)",
        "(diary-cyclic 50 3 1 2024)",
        "(diary-cyclic 2000 1 1 1990)",
        "(diary-cyclic 97 12 25 1)",
        "(diary-date 2 29 t)",
        "(diary-date 2 30 t)",
        "(diary-date 2 29 '(2023 2025 2036))",
        "(diary-date 12 t '(2020 2035))",
        "(diary-date t 1 nil)",
        "(org-class 2024 1 15 2025 6 15 3 8 9)",
        "(org-class 2024 1 15 2025 6 15 7)",
      })
  void theNextAndThePreviousDaysAreThoseOfTheExpression(String text) {
    DiaryRule rule = read(text).rule(DateOrder.MONTH_DAY_YEAR, "").orElseThrow();
    LocalDate first = LocalDate.of(2015, 1, 1);
    LocalDate last = LocalDate.of(2040, 12, 31);
    List<LocalDate> days =
        first.datesUntil(last.plusDays(1)).filter(day -> !rule.on(day).isEmpty()).toList();

    for (LocalDate from = first; from.getYear() < 2035; from = from.plusDays(17)) {
      LocalDate start = from;
      assertEquals(
          days.stream().filter(day -> !day.isBefore(start)).findFirst(),
          rule.next(from).filter(day -> !day.isAfter(last)),
          "from " + from);
      LocalDate end = from.plusYears(5);
      assertEquals(
          days.stream().filter(day -> !day.isAfter(end)).reduce((_, day) -> day),
          rule.previous(end).filter(day -> !day.isBefore(first)),
          "to " + end);
    }
  }

  @Test
  void aSearchHasNoLimitButTheYearsOfOrg() {
    DiaryRule once = read("(diary-date 3 5 2024)").rule(DateOrder.MONTH_DAY_YEAR, "").orElseThrow();
    DiaryRule always = read("(diary-date t t t)").rule(DateOrder.MONTH_DAY_YEAR, "").orElseThrow();

    assertEquals(Optional.of(LocalDate.of(2024, 3, 5)), once.next(LocalDate.MIN));
    assertEquals(Optional.of(LocalDate.of(2024, 3, 5)), once.previous(LocalDate.MAX));
    assertEquals(Optional.empty(), once.next(LocalDate.MAX));
    assertEquals(Optional.of(LocalDate.of(1, 1, 1)), always.next(LocalDate.MIN));
    assertEquals(Optional.of(LocalDate.of(9999, 12, 31)), always.previous(LocalDate.MAX));
    assertEquals(Optional.empty(), always.previous(LocalDate.MIN));
  }

  @ParameterizedTest
  @CsvSource({
    "(org-anniversary 2000 5 4), 100%% sure, 100% sure",
    "(org-anniversary 2000 5 4), %d years,",
    "(diary-cyclic 2 1 1 2024), No %s,",
    "(diary-float t 1 1), %d years, %d years",
  })
  void aTextIsTheSameEveryDayUnlessItCounts(String expression, String text, String expected) {
    assertEquals(
        Optional.ofNullable(expected).map(List::of),
        read(expression).rule(DateOrder.MONTH_DAY_YEAR, text).orElseThrow().texts());
  }

  @Test
  void noDescriptionHasContent() {
    DiaryExpression expression = read("(org-anniversary 1977 5 4)");

    assertEquals("DiaryExpression[org-anniversary]", expression.toString());
    assertFalse(
        expression
            .rule(DateOrder.MONTH_DAY_YEAR, "secret")
            .orElseThrow()
            .toString()
            .contains("secret"));
  }

  @Test
  void theNumberOfArgumentsIsChecked() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new DiaryExpression(DiaryForm.DIARY_DATE, List.of(new Whole(1))));
  }

  private static DiaryExpression read(String text) {
    return DiaryExpression.parseAt(text, 0, text.length()).orElseThrow().expression();
  }
}
