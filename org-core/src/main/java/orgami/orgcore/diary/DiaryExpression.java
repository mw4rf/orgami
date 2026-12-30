package orgami.orgcore.diary;

import java.util.List;
import java.util.Optional;

/**
 * An expression such as {@code (diary-float t 4 2)}, as written. Which days it stands for depends
 * on the order of the dates: see {@link #rule}.
 *
 * @param arguments as many as the form takes
 */
public record DiaryExpression(DiaryForm form, List<DiaryArgument> arguments) {
  /**
   * @throws IllegalArgumentException if the form does not take that many arguments
   */
  public DiaryExpression {
    arguments = List.copyOf(arguments);
    if (!form.takes(arguments.size())) {
      throw new IllegalArgumentException("not a number of arguments of the form");
    }
  }

  /**
   * An expression found in a text.
   *
   * @param end offset after its closing parenthesis
   */
  public record Found(DiaryExpression expression, int end) {}

  /**
   * Returns the expression whose opening parenthesis is at an offset, and which ends, on the same
   * line, at {@code limit} or before; nothing if it is not one of the closed list. Never throws for
   * offsets inside the text.
   */
  public static Optional<Found> parseAt(String text, int offset, int limit) {
    return new DiaryReader(text, offset, limit).read();
  }

  /**
   * Returns the days for which Emacs shows an entry with this expression, and the text it shows.
   *
   * @param order of the dates in the {@code diary-} forms; the {@code org-} forms have their own
   * @param text what follows the expression on its line, without the blanks around it; empty for a
   *     timestamp
   * @return nothing if an argument is not of a kind that the form takes in this order, or if the
   *     text has a directive of {@code format} that is not read; no day has the entry then
   */
  public Optional<DiaryRule> rule(DateOrder order, String text) {
    return DiaryRules.of(this, order).flatMap(days -> DiaryRule.of(form, days, text));
  }

  /** Describes the form only. */
  @Override
  public String toString() {
    return "DiaryExpression[" + form.function() + "]";
  }
}
