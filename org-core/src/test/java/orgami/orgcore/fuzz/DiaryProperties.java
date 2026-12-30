package orgami.orgcore.fuzz;

import static orgami.orgcore.fuzz.PropertyViolation.require;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;
import orgami.orgcore.diary.DateOrder;
import orgami.orgcore.diary.DiaryExpression;
import orgami.orgcore.diary.DiaryExpression.Found;
import orgami.orgcore.diary.DiaryForm;
import orgami.orgcore.diary.DiaryRule;

/** What must hold for the expressions of the diary found at any offset of any text. */
final class DiaryProperties {
  private static final List<String> ARGUMENTS =
      List.of(
          "t",
          "nil",
          "0",
          "-1",
          "+1",
          "2.",
          "2.5",
          "7",
          "13",
          "29",
          "2024",
          "1948",
          "999999999",
          "1000000000",
          "-999999999",
          "x",
          "'x",
          "\"a\"",
          "\"a\\\"b\"",
          "\"",
          "'(1 2 3)",
          "'()",
          "'(t)",
          "'(",
          "(1 2)",
          "(+ 1 2)",
          ")",
          "\n",
          "[1]",
          "?a",
          "#1",
          ";");
  private static final List<String> TEXTS =
      List.of(
          "", " a", " %d%s", " %s %s", " %d %d", " %", " 100%%", " %5d", " a; b", "; ", " 9:00");

  private DiaryProperties() {}

  /** Returns an expression, often a wrong one, with the text after it. */
  static String expression(RandomGenerator random) {
    StringBuilder text = new StringBuilder(random.nextInt(4) == 0 ? "<%%(" : "%%(");
    DiaryForm[] forms = DiaryForm.values();
    text.append(random.nextInt(20) == 0 ? "sexp" : forms[random.nextInt(forms.length)].function());
    for (int i = random.nextInt(2, 10); i > 0; i--) {
      text.append(random.nextInt(20) == 0 ? "\t" : " ");
      text.append(
          random.nextInt(4) == 0
              ? ARGUMENTS.get(random.nextInt(ARGUMENTS.size()))
              : random.nextInt(3) == 0
                  ? Integer.toString(random.nextInt(1900, 2100))
                  : Integer.toString(random.nextInt(-5, 32)));
    }
    return text.append(")").append(TEXTS.get(random.nextInt(TEXTS.size()))).toString();
  }

  static void check(String text) {
    TimeBudget.DEFAULT.run(
        "diary",
        text.length(),
        () -> {
          for (int at = text.indexOf('('); at >= 0; at = text.indexOf('(', at + 1)) {
            DiaryExpression.parseAt(text, at, text.length());
          }
          return true;
        });
    int length = text.length();
    for (int limit : new int[] {length, length - length / 3, length / 2}) {
      for (int offset = 0; offset <= Math.min(limit, 200); offset++) {
        Optional<Found> found = DiaryExpression.parseAt(text, offset, limit);
        if (found.isEmpty()) {
          continue;
        }
        int end = found.get().end();
        require(end > offset && end <= limit, "diary inside limit", offset);
        String written = text.substring(offset, end);
        require(written.startsWith("(") && written.endsWith(")"), "diary parentheses", offset);
        require(written.indexOf('\n') < 0, "diary on one line", offset);
        require(
            DiaryExpression.parseAt(written, 0, written.length())
                .map(Found::expression)
                .equals(Optional.of(found.get().expression())),
            "diary read alone",
            offset);
        checkDays(
            found.get().expression(), text.substring(end, Math.min(length, end + 80)), offset);
      }
    }
  }

  /** The days are those of any order of the dates, and the texts are there when the day is. */
  private static void checkDays(DiaryExpression expression, String rest, int offset) {
    for (DateOrder order : DateOrder.values()) {
      Optional<DiaryRule> rule = expression.rule(order, rest);
      if (rule.isEmpty()) {
        continue;
      }
      LocalDate day = LocalDate.of(2023, 12, 1);
      for (int i = 0; i < 100; i++) {
        List<String> texts = rule.get().on(day.plusDays(i));
        require(texts.equals(rule.get().on(day.plusDays(i))), "diary determinism", offset);
        require(
            texts.size() <= 1 || expression.form() == DiaryForm.ORG_CLASS, "diary texts", offset);
      }
      Optional<LocalDate> next = rule.get().next(day);
      Optional<LocalDate> previous = rule.get().previous(day);
      require(
          next.stream().noneMatch(found -> found.isBefore(day) || rule.get().on(found).isEmpty()),
          "diary next day",
          offset);
      require(
          previous.stream()
              .noneMatch(found -> found.isAfter(day) || rule.get().on(found).isEmpty()),
          "diary previous day",
          offset);
      for (LocalDate far :
          List.of(LocalDate.MIN, LocalDate.of(0, 1, 1), LocalDate.of(1, 1, 1), LocalDate.MAX)) {
        rule.get().on(far);
      }
    }
  }
}
