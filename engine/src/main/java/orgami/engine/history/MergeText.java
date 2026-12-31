package orgami.engine.history;

import java.util.function.BiPredicate;
import orgami.orgcore.text.Span;

/**
 * The text of an entry in one of the texts of a merge, without its stars and without the entries in
 * it.
 *
 * @param body up to the last line that is not blank, its end included
 * @param blanks the blank lines after it
 */
record MergeText(String body, String blanks) {
  private static final String BYTE_ORDER_MARK = "\uFEFF";

  /** From where something that both sides have is taken. */
  enum Taken {
    /** Neither side changed it. */
    SAME,
    MINE,
    THEIRS,
    /** Both changed it in the same way. */
    ALIKE,
    CONFLICT
  }

  static MergeText of(Side side, int entry) {
    Span own = side.own(entry);
    String text = side.source().text(new Span(own.start() + side.level(entry), own.end()));
    // A heading is no blank line, also when it is only stars.
    int first = 0;
    if (entry != EntryPairs.TOP) {
      int line = text.indexOf('\n');
      first = line < 0 ? text.length() : line + 1;
    }
    int end = text.length();
    int at = end;
    while (at > first) {
      char c = text.charAt(at - 1);
      if (c == '\n') {
        end = at;
      } else if (c != ' ' && c != '\t' && c != '\r') {
        break;
      }
      at--;
    }
    if (at == first) {
      end = first;
    }
    return new MergeText(text.substring(0, end), text.substring(end));
  }

  /** Returns the body without the end of its last line, which the last line of a file may lack. */
  String bodyWithoutEnd() {
    if (!body.endsWith("\n")) {
      return body;
    }
    return body.substring(0, body.length() - (body.endsWith("\r\n") ? 2 : 1));
  }

  /** Whether another line may follow. */
  static boolean isComplete(CharSequence text) {
    int length = text.length();
    return length == 0
        || text.charAt(length - 1) == '\n'
        || length == 1 && BYTE_ORDER_MARK.contentEquals(text);
  }

  /** Whether two bodies are the same, but that one may lack the end of its last line. */
  static boolean alike(String one, String other) {
    return one.equals(other) || isEnded(one, other) || isEnded(other, one);
  }

  private static boolean isEnded(String open, String ended) {
    return !isComplete(open)
        && ended.startsWith(open)
        && (ended.length() == open.length() + 1 && ended.endsWith("\n")
            || ended.length() == open.length() + 2 && ended.endsWith("\r\n"));
  }

  static Taken body(String ancestor, String mine, String theirs) {
    Taken exact = taken(ancestor, mine, theirs, String::equals);
    return exact == Taken.CONFLICT ? taken(ancestor, mine, theirs, MergeText::alike) : exact;
  }

  static <T> Taken taken(T ancestor, T mine, T theirs, BiPredicate<T, T> same) {
    if (same.test(mine, ancestor)) {
      return same.test(theirs, ancestor) ? Taken.SAME : Taken.THEIRS;
    }
    if (same.test(theirs, ancestor)) {
      return Taken.MINE;
    }
    return same.test(mine, theirs) ? Taken.ALIKE : Taken.CONFLICT;
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "MergeText[body=" + body.length() + ", blanks=" + blanks.length() + "]";
  }
}
