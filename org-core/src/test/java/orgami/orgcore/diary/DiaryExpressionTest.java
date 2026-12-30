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
