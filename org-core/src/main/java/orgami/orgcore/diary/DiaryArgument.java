package orgami.orgcore.diary;

import java.util.List;

/** An argument of a {@link DiaryExpression}. */
public sealed interface DiaryArgument {
  /**
   * A whole number.
   *
   * @param value of 9 digits at most
   */
  record Whole(long value) implements DiaryArgument {}

  /**
   * A quoted list of numbers.
   *
   * @param values possibly none, which is {@code nil}
   */
  record OneOf(List<Long> values) implements DiaryArgument {
    public OneOf {
      values = List.copyOf(values);
    }
  }

  /** The other values, of which nothing more is known. */
  enum Constant implements DiaryArgument {
    /** {@code t}. */
    TRUE,
    /** {@code nil}. */
    NIL,
    /** A text in double quotes, which only marks a day in the calendar of Emacs. */
    TEXT
  }
}
