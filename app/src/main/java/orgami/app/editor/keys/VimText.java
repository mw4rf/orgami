package orgami.app.editor.keys;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import orgami.app.editor.keys.VimMotion.Reach;
import orgami.app.editor.keys.VimMotion.Target;
import orgami.app.editor.keys.VimMotion.Use;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;

/**
 * The motions and the text objects of the Vim profile. They read the visible lines only, and never
 * change anything. The empty line that the control shows after a last line break is not a line for
 * them, unless the cursor was put there.
 */
final class VimText {
  private final TextDocument document;
  private final IntUnaryOperator lines;

  /**
   * @param lines the line that has a number, from 1
   */
  VimText(TextDocument document, IntUnaryOperator lines) {
    this.document = document;
    this.lines = lines;
  }

  // Characters

  /** What a character is for the motions by word. */
  private enum Kind {
    /** Also the end of a line. */
    BLANK,
    WORD,
    SIGN
  }

  private Kind kind(TextPoint at) {
    String line = document.line(at.line());
    if (at.column() >= line.length()) {
      return Kind.BLANK;
    }
    int character = line.codePointAt(at.column());
    if (Character.isWhitespace(character)) {
      return Kind.BLANK;
    }
    return Character.isLetterOrDigit(character)
            || character == '_'
            || Character.getType(character) == Character.NON_SPACING_MARK
        ? Kind.WORD
        : Kind.SIGN;
  }

  private boolean isAtEnd(TextPoint at) {
    return at.column() >= document.line(at.line()).length();
  }

  private boolean isEmptyLine(TextPoint at) {
    return document.line(at.line()).isEmpty();
  }

  /** The place after the character at a place, on the same line. */
  TextPoint after(TextPoint at) {
    return isAtEnd(at)
        ? at
        : new TextPoint(at.line(), Boundaries.nextCluster(document.line(at.line()), at.column()));
  }

  /** The character before a place, on the same line. */
  TextPoint before(TextPoint at) {
    return new TextPoint(
        at.line(), Boundaries.previousCluster(document.line(at.line()), at.column()));
  }

  /** The place itself, or the last character of the line for the end of one that has any. */
  TextPoint onCharacter(TextPoint at) {
    TextPoint inside = document.clamp(at);
    return isAtEnd(inside) ? before(inside) : inside;
  }

  /** The place after as many characters as there are, on the same line. */
  TextPoint after(TextPoint at, int count) {
    TextPoint to = at;
    for (int i = 0; i < count && !isAtEnd(to); i++) {
      to = after(to);
    }
    return to;
  }

  /** The number of characters between two places of a line. */
  int countBetween(TextPoint start, TextPoint end) {
    int count = 0;
    for (TextPoint at = start; at.column() < end.column(); at = after(at)) {
      count++;
    }
    return count;
  }

  TextPoint firstText(int line) {
    return onCharacter(new TextPoint(line, Lines.indentation(document.line(line))));
  }

  /** The next place, that after a line being the start of the next one; null at the end. */
  private TextPoint next(TextPoint at) {
    if (!isAtEnd(at)) {
      return after(at);
    }
    int line = Lines.after(document, at.line());
    return line < 0 || line > Lines.last(document) ? null : new TextPoint(line, 0);
  }

  /** The character before, the last one of the line before at the start of a line; or null. */
  private TextPoint previous(TextPoint at) {
    if (at.column() > 0) {
      return before(at);
    }
    int line = Lines.before(document, at.line());
    return line < 0 ? null : onCharacter(document.endOf(line));
  }

  // Motions

  /** The motion of a key, or null if it has none. */
  VimMotion motion(String key, int wantedColumn) {
    return switch (key) {
      case "h" -> this::left;
      case "l" -> this::right;
      case "j" -> (at, count, use) -> vertically(at, times(count), wantedColumn);
      case "k" -> (at, count, use) -> vertically(at, -times(count), wantedColumn);
      case "w" -> this::word;
      case "b" -> this::wordBack;
      case "e" -> (at, count, use) -> Target.inclusive(wordEnd(at, times(count), false));
      case "0" -> (at, count, use) -> Target.exclusive(new TextPoint(at.line(), 0));
      case "^" -> (at, count, use) -> Target.exclusive(firstText(at.line()));
      case "$" -> this::lineEnd;
      case "G" ->
          (at, count, use) -> line(count == 0 ? Lines.last(document) : lines.applyAsInt(count));
      case "gg" -> (at, count, use) -> line(count == 0 ? 0 : lines.applyAsInt(count));
      case "{" -> (at, count, use) -> paragraph(at, times(count), false);
      case "}" -> (at, count, use) -> paragraph(at, times(count), true);
      default -> null;
    };
  }

  static int times(int count) {
    return Math.max(1, count);
  }

  private Target left(TextPoint at, int count, Use use) {
    TextPoint to = at;
    for (int i = 0; i < times(count) && to.column() > 0; i++) {
      to = before(to);
    }
    return to.equals(at) ? null : Target.exclusive(to);
  }

  private Target right(TextPoint at, int count, Use use) {
    TextPoint to = after(at, times(count));
    TextPoint reached = use == Use.MOVE ? onCharacter(to) : to;
    return reached.equals(at) ? null : Target.exclusive(reached);
  }

  private Target vertically(TextPoint at, int rows, int wanted) {
    int line = Lines.beside(document, at.line(), rows);
    if (line == Lines.header(document, at.line())) {
      return null;
    }
    String text = document.line(line);
    int column = Boundaries.snap(text, Math.min(wanted, text.length()));
    return new Target(onCharacter(new TextPoint(line, column)), Reach.LINES, wanted);
  }

  private Target line(int number) {
    int line = Math.clamp(number, 0, Lines.last(document));
    return new Target(firstText(line), Reach.LINES, -1);
  }

  private Target lineEnd(TextPoint at, int count, Use use) {
    int line = Lines.beside(document, at.line(), times(count) - 1);
    TextPoint end = onCharacter(document.endOf(line));
    return new Target(end, Reach.INCLUSIVE, Integer.MAX_VALUE);
  }

  private Target paragraph(TextPoint at, int count, boolean forward) {
    TextPoint to = at;
    int last = Math.max(at.line(), Lines.last(document));
    for (int i = 0; i < count; i++) {
      to = Lines.paragraph(document, to, forward, last, false);
    }
    return to.equals(at) ? null : Target.exclusive(to);
  }

  private Target word(TextPoint at, int count, Use use) {
    if (use == Use.CHANGE && kind(at) != Kind.BLANK) {
      return Target.inclusive(wordEnd(at, times(count), true));
    }
    TextPoint to = at;
    for (int left = times(count); left > 0; left--) {
      TextPoint next = wordAfter(to, use != Use.MOVE && left == 1);
      if (next.equals(to)) {
        break;
      }
      to = next;
    }
    TextPoint reached = use == Use.MOVE ? onCharacter(to) : to;
    return reached.equals(at) ? null : Target.exclusive(reached);
  }

  /** The start of the next word or the next empty line, or the end of the line or of the text. */
  private TextPoint wordAfter(TextPoint from, boolean onThisLine) {
    TextPoint to = from;
    Kind kind = kind(from);
    while (kind != Kind.BLANK && kind(to) == kind) {
      to = after(to);
    }
    while (kind(to) == Kind.BLANK) {
      boolean emptyLine = isEmptyLine(to) && to.line() != from.line();
      TextPoint next = emptyLine || (onThisLine && isAtEnd(to)) ? null : next(to);
      if (next == null) {
        return to;
      }
      to = next;
    }
    return to;
  }

  /**
   * The last character of a word after the place.
   *
   * @param stay whether the first word may be the one that ends at the place, as {@code cw} wants
   */
  private TextPoint wordEnd(TextPoint from, int count, boolean stay) {
    TextPoint at = from;
    for (int i = 0; i < count; i++) {
      Kind kind = kind(at);
      boolean inside = kind != Kind.BLANK && kind(after(at)) == kind;
      if (!inside) {
        if (stay && i == 0) {
          continue;
        }
        TextPoint to = at;
        do {
          to = next(to);
          if (to == null) {
            return onCharacter(document.endOf(lastLineFrom(at)));
          }
        } while (kind(to) == Kind.BLANK);
        at = to;
        kind = kind(at);
      }
      while (kind(after(at)) == kind) {
        at = after(at);
      }
    }
    return at;
  }

  private int lastLineFrom(TextPoint at) {
    return Math.max(at.line(), Lines.header(document, Lines.last(document)));
  }

  private Target wordBack(TextPoint from, int count, Use use) {
    TextPoint at = from;
    for (int i = 0; i < times(count); i++) {
      at = wordBefore(at);
    }
    return at.equals(from) ? null : Target.exclusive(at);
  }

  private TextPoint wordBefore(TextPoint from) {
    TextPoint at = from;
    do {
      TextPoint previous = previous(at);
      if (previous == null) {
        return at;
      }
      at = previous;
    } while (kind(at) == Kind.BLANK && !isEmptyLine(at));
    return isEmptyLine(at) ? at : startOfRun(at);
  }

  /** The start of the characters of one kind that end at a character. */
  private TextPoint startOfRun(TextPoint at) {
    Kind kind = kind(at);
    TextPoint start = at;
    while (start.column() > 0 && kind(before(start)) == kind) {
      start = before(start);
    }
    return start;
  }

  /** After the characters of one kind that begin at a character. */
  private TextPoint endOfRun(TextPoint at) {
    Kind kind = kind(at);
    TextPoint end = at;
    while (!isAtEnd(end) && kind(end) == kind) {
      end = after(end);
    }
    return end;
  }

  /** The motions {@code f} and {@code t}: to a character of the line, or to the one before it. */
  VimMotion find(String character, boolean before) {
    return (at, count, use) -> {
      TextPoint to = at;
      for (int i = 0; i < times(count); i++) {
        do {
          to = after(to);
          if (isAtEnd(to)) {
            return null;
          }
        } while (!character(to).equals(character));
      }
      return Target.inclusive(before ? before(to) : to);
    };
  }

  private String character(TextPoint at) {
    return document.line(at.line()).substring(at.column(), after(at).column());
  }

  // Ranges

  /** What an operator takes for a motion, or null if the motion fails. */
  VimRange range(VimMotion motion, TextPoint from, int count, Use use) {
    Target target = motion.from(from, count, use);
    if (target == null) {
      return null;
    }
    boolean back = target.to().compareTo(from) < 0;
    TextPoint start = back ? target.to() : from;
    TextPoint end = back ? from : target.to();
    return switch (target.reach()) {
      case LINES -> VimRange.lines(start.line(), end.line());
      case INCLUSIVE -> VimRange.characters(start, after(end));
      case EXCLUSIVE -> exclusive(start, end);
    };
  }

  /**
   * An exclusive motion that ends at the start of a line stops at the end of the line before; it
   * takes whole lines if it also began at the start of the text of a line.
   */
  private VimRange exclusive(TextPoint start, TextPoint end) {
    if (end.line() == start.line() || end.column() > 0) {
      return VimRange.characters(start, end);
    }
    int last = Lines.before(document, end.line());
    return start.column() <= Lines.indentation(document.line(start.line()))
        ? VimRange.lines(start.line(), last)
        : VimRange.characters(start, document.endOf(last));
  }

  /** The text object of a key after {@code i} or {@code a}, or null if there is none here. */
  VimRange object(String key, boolean around, TextPoint at, int count) {
    return switch (key) {
      case "w" -> wordObject(at, times(count), around);
      case "p" -> paragraphObject(at.line(), times(count), around);
      case "\"" -> quotes(at, around);
      default -> null;
    };
  }

  private VimRange wordObject(TextPoint at, int count, boolean around) {
    TextPoint start = startOfRun(at);
    TextPoint end = start;
    if (!around) {
      for (int i = 0; i < count; i++) {
        end = endOfRun(end);
      }
      return VimRange.characters(start, end);
    }
    boolean blanksFirst = kind(at) == Kind.BLANK;
    for (int i = 0; i < count; i++) {
      if (blanksFirst || i > 0) {
        end = skipBlanks(end);
      }
      end = endOfRun(end);
    }
    if (!blanksFirst) {
      TextPoint after = skipBlanks(end);
      if (after.equals(end) && start.column() > 0 && kind(before(start)) == Kind.BLANK) {
        start = startOfRun(before(start));
      }
      end = after;
    }
    return VimRange.characters(start, end);
  }

  private TextPoint skipBlanks(TextPoint at) {
    return kind(at) == Kind.BLANK ? endOfRun(at) : at;
  }

  private VimRange paragraphObject(int line, int count, boolean around) {
    boolean blank = Lines.isBlank(document, line);
    int first = endOfBlock(line, false);
    int last = endOfBlock(line, true);
    // Around a paragraph, a block of text and one of blank lines count for one.
    int blocks = around ? 2 * count : count;
    for (int i = 1; i < blocks; i++) {
      int next = Lines.after(document, last);
      if (next < 0 || next > Lines.last(document)) {
        boolean blankMissing = around && !blank && i == blocks - 1;
        int before = Lines.before(document, first);
        if (blankMissing && before >= 0) {
          first = endOfBlock(before, false);
        }
        break;
      }
      last = endOfBlock(next, true);
    }
    return VimRange.lines(first, last);
  }

  /** The first or the last of the lines around a line that are all blank, or all not. */
  private int endOfBlock(int line, boolean forward) {
    boolean blank = Lines.isBlank(document, line);
    int end = line;
    while (true) {
      int next = forward ? Lines.after(document, end) : Lines.before(document, end);
      if (next < 0
          || Lines.isBlank(document, next) != blank
          || (forward && next > Lines.last(document))) {
        return end;
      }
      end = next;
    }
  }

  /** The first quoted text of the line that ends at the cursor or after it. */
  private VimRange quotes(TextPoint at, boolean around) {
    String line = document.line(at.line());
    List<Integer> marks = new ArrayList<>();
    for (int column = 0; column < line.length(); column++) {
      if (line.charAt(column) == '\\') {
        column++;
      } else if (line.charAt(column) == '"') {
        marks.add(column);
      }
    }
    for (int i = 0; i + 1 < marks.size(); i += 2) {
      if (marks.get(i + 1) >= at.column()) {
        TextPoint start = new TextPoint(at.line(), marks.get(i));
        TextPoint end = new TextPoint(at.line(), marks.get(i + 1) + 1);
        if (!around) {
          return VimRange.characters(after(start), before(end));
        }
        TextPoint after = skipBlanks(end);
        if (after.equals(end) && start.column() > 0 && kind(before(start)) == Kind.BLANK) {
          start = startOfRun(before(start));
        }
        return VimRange.characters(start, after);
      }
    }
    return null;
  }
}
