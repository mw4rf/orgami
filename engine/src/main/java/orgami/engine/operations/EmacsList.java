package orgami.engine.operations;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import orgami.orgcore.text.OrgCharacters;

/**
 * Reads a list as the commands of Org do, line by line and without a tree ({@code
 * org-list-context}, {@code org-list-struct}, {@code org-list-parents-alist}). In some texts, such
 * as a list after a drawer that is not closed, they see other items than the parser of Org does. An
 * operation compares the two readings, and refuses if they differ: what Emacs then writes is no
 * example.
 */
final class EmacsList {
  /** An item: its line in the file, and the column of its bullet. */
  record Line(int line, int column) {}

  /**
   * A place where the items above it that are not to the left of a column end.
   *
   * @param inside whether the last line before it is the last one of a block or a drawer, whose
   *     newline Org leaves out
   */
  record Ending(int column, int line, boolean inside) {}

  /** A list, those nested in its items included, with every place where an item may end. */
  record Reading(List<Line> items, List<Ending> endings) {}

  /** The start of the line of an item; whatever follows the blank is its text. */
  private static final Pattern ITEM =
      Pattern.compile("[ \\t]*(?:[-+]|[0-9]+[.)]|(?<=[ \\t])\\*)(?:[ \\t]|\\z)");

  private static final Pattern DRAWER_END =
      Pattern.compile("[ \\t]*:END:.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern BLOCK_BEGIN =
      Pattern.compile("[ \\t]*#\\+begin_.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern NAMED_BLOCK_BEGIN =
      Pattern.compile("[ \\t]*#\\+begin_\\S.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern FORBIDDEN_BLOCK =
      Pattern.compile(
          "[ \\t]*#\\+begin_(?:example|verse|src|export)(?:\\s.*|)",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern BLOCK_END =
      Pattern.compile("[ \\t]*#\\+end_.*", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  private final int first;
  private final List<String> lines = new ArrayList<>();

  /** The place in each line of the first character that is no blank, or its length. */
  private final List<Integer> starts = new ArrayList<>();

  private final List<Integer> columns = new ArrayList<>();

  EmacsList(Part part) {
    this.first = part.firstLine();
    for (int line = first; line < part.endLine(); line++) {
      String text = part.line(line);
      lines.add(text);
      int at = 0;
      while (at < text.length() && OrgCharacters.isBlank(text.charAt(at))) {
        at++;
      }
      starts.add(at);
      columns.add(column(text, at));
    }
  }

  /** Returns the column of a place in a line that has only blanks before it. */
  static int column(String line, int start) {
    return line.lastIndexOf('\t', start - 1) < 0
        ? start
        : DisplayWidth.column(line.substring(0, start));
  }

  /** The lines from {@code start} to before {@code end} in which a list is looked for. */
  private record Context(int start, int end, boolean literal, boolean enclosed) {}

  /** Returns whether a line is one of a block or a drawer, which start with a certain sign. */
  private boolean is(Pattern pattern, int line) {
    String text = lines.get(line);
    int start = starts.get(line);
    return start < text.length()
        && (text.charAt(start) == '#' || text.charAt(start) == ':')
        && pattern.matcher(text).matches();
  }

  private boolean startsItem(int line) {
    return ITEM.matcher(lines.get(line)).lookingAt();
  }

  private boolean isBlank(int line) {
    return starts.get(line) == lines.get(line).length();
  }

  private boolean isTwoBlanks(int line) {
    return line + 1 < lines.size() && isBlank(line) && isBlank(line + 1);
  }

  private boolean isDrawerLine(int line) {
    String text = lines.get(line);
    int start = 0;
    int last = text.length() - 1;
    while (start < last && OrgCharacters.isBlank(text.charAt(start))) {
      start++;
    }
    while (last > start && OrgCharacters.isBlank(text.charAt(last))) {
      last--;
    }
    return last > start + 1
        && text.charAt(start) == ':'
        && text.charAt(last) == ':'
        && OrgCharacters.nameEnd(text, start + 1, last) == last;
  }

  private boolean isBlockLine(int line) {
    return is(BLOCK_BEGIN, line) || is(BLOCK_END, line);
  }

  private Context context(int at) {
    int start = 0;
    int end = lines.size();
    boolean literal = false;
    boolean enclosed = false;
    if (!isDrawerLine(at) && !is(DRAWER_END, at)) {
      int opening = at - 1;
      while (opening >= start && !isDrawerLine(opening)) {
        opening--;
      }
      if (opening >= start) {
        int closing = opening;
        while (closing < end && !is(DRAWER_END, closing)) {
          closing++;
        }
        if (closing > at) {
          enclosed = closing < end;
          start = opening + 1;
          end = closing;
        }
      }
    }
    if (!isBlockLine(at)) {
      int opening = at - 1;
      while (opening >= start && !isBlockLine(opening)) {
        opening--;
      }
      if (opening >= start && is(NAMED_BLOCK_BEGIN, opening)) {
        int closing = opening + 1;
        while (closing < end && !isBlockLine(closing)) {
          closing++;
        }
        if (closing < end && closing > at && is(BLOCK_END, closing)) {
          start = opening + 1;
          end = closing;
          literal = is(FORBIDDEN_BLOCK, opening);
          enclosed = true;
        }
      }
    }
    return new Context(start, end, literal, enclosed);
  }

  /** Returns whether a line has the shape of an item, in a place where Org looks for some. */
  boolean isItem(int line) {
    return startsItem(line - first) && !context(line - first).literal();
  }

  /** Returns the items of the list that has one on a line, those nested in others included. */
  List<Line> structure(int line) {
    return read(line).items();
  }

  /** Returns the same with the places where the items end. */
  Reading read(int line) {
    int from = line - first;
    Context context = context(from);
    if (context.literal() || !startsItem(from)) {
      return new Reading(List.of(), List.of());
    }
    Deque<Ending> endings = new ArrayDeque<>();
    Deque<Integer> found = new ArrayDeque<>();
    int top = from;
    int least = Integer.MAX_VALUE;
    int at = from;
    while (true) {
      if (at <= context.start()) {
        if (startsItem(at)) {
          top = at;
          found.push(at);
        }
        break;
      }
      if (isTwoBlanks(at)) {
        break;
      }
      if (startsItem(at)) {
        found.push(at);
        endings.push(new Ending(columns.get(at), at + first, false));
        if (columns.get(at) < least) {
          top = at;
        }
        at--;
      } else if (is(BLOCK_END, at) && above(at, context.start(), BLOCK_BEGIN) >= 0) {
        at = above(at, context.start(), BLOCK_BEGIN);
      } else if (is(DRAWER_END, at) && drawerAbove(at, context.start()) >= 0) {
        at = drawerAbove(at, context.start());
      } else if (isBlank(at)) {
        at--;
      } else if (columns.get(at) == 0) {
        break;
      } else {
        least = Math.min(least, columns.get(at));
        endings.push(new Ending(columns.get(at), at + first, false));
        at--;
      }
    }
    int highest = top;
    found.removeIf(item -> item < highest);
    List<Integer> items = new ArrayList<>(found);
    List<Ending> places = new ArrayList<>(endings);
    at = from + 1;
    while (at < context.end() && !isTwoBlanks(at)) {
      if (startsItem(at)) {
        items.add(at);
        places.add(new Ending(columns.get(at), at + first, false));
      } else if (!isBlank(at)) {
        if (columns.get(at) <= columns.get(top)) {
          break;
        }
        if (columns.get(at) <= columns.get(items.getLast())) {
          places.add(new Ending(columns.get(at), at + first, false));
        }
        at = enclosedEnd(at, context.end());
      }
      at++;
    }
    // The list ends after its last line that is not blank.
    int last = Math.min(at, context.end()) - 1;
    while (isBlank(last)) {
      last--;
    }
    places.add(new Ending(0, last + 1 + first, context.enclosed() && last + 1 == context.end()));
    return new Reading(
        items.stream().map(item -> new Line(item + first, columns.get(item))).toList(), places);
  }

  /**
   * Returns the line of the item that a line belongs to, as {@code org-in-item-p}: also the blank
   * line after a list belongs to its last item, but not the second one.
   *
   * @param line may be the empty line after the last newline of the text
   * @param ended whether the last line ends with a newline
   */
  OptionalInt itemAround(int line, boolean ended) {
    int from = line - first;
    if (lines.isEmpty()) {
      return OptionalInt.empty();
    }
    boolean after = from == lines.size();
    Context context = context(after ? from - 1 : from);
    if (context.literal() || after && isDrawerLine(from - 1) && !is(DRAWER_END, from - 1)) {
      return OptionalInt.empty();
    }
    int at = from;
    int least = Integer.MAX_VALUE;
    if (!after) {
      if (startsItem(at)) {
        return OptionalInt.of(line);
      }
      if (!isBlank(at)) {
        least = columns.get(at);
      } else if (isTwoEnded(at, ended) || at > 0 && isTwoEnded(at - 1, ended)) {
        // The first pair of blank lines from two lines above decides which one holds the caret.
        int blank = at;
        while (blank > Math.max(0, from - 2) && isTwoEnded(blank - 1, ended)) {
          blank--;
        }
        if (from - blank >= 2) {
          return OptionalInt.empty();
        }
        at = blank - 1;
        if (at < 0) {
          return OptionalInt.empty();
        }
      }
    }
    while (true) {
      boolean blank = at == lines.size() || isBlank(at);
      if (!blank && startsItem(at) && columns.get(at) < least) {
        return OptionalInt.of(at + first);
      }
      if (at <= context.start() || blank && isTwoEnded(at, ended)) {
        return OptionalInt.empty();
      }
      if (blank) {
        at--;
      } else if (is(BLOCK_END, at) && above(at, context.start(), BLOCK_BEGIN) >= 0) {
        at = above(at, context.start(), BLOCK_BEGIN);
      } else if (is(DRAWER_END, at) && drawerAbove(at, context.start()) >= 0) {
        at = drawerAbove(at, context.start());
      } else if (columns.get(at) == 0) {
        return OptionalInt.empty();
      } else {
        least = Math.min(least, columns.get(at));
        at--;
      }
    }
  }

  private boolean isTwoEnded(int line, boolean ended) {
    return line + 1 < lines.size() && isTwoBlanks(line) && (ended || line + 2 < lines.size());
  }

  private int above(int line, int start, Pattern pattern) {
    int at = line - 1;
    while (at >= start && !is(pattern, at)) {
      at--;
    }
    return at < start ? -1 : at;
  }

  private int drawerAbove(int line, int start) {
    int at = line - 1;
    while (at >= start && !isDrawerLine(at)) {
      at--;
    }
    return at < start ? -1 : at;
  }

  private int enclosedEnd(int line, int end) {
    Pattern closing = is(BLOCK_BEGIN, line) ? BLOCK_END : isDrawerLine(line) ? DRAWER_END : null;
    for (int at = line; closing != null && at < end; at++) {
      if (is(closing, at)) {
        return at;
      }
    }
    return line;
  }

  /**
   * Returns the line of the parent of each item, or -1. An item that is to the left of those before
   * it, at a column where there was none, has no parent.
   */
  static List<Integer> parents(List<Line> items) {
    record Level(int column, int origin) {}

    List<Integer> parents = new ArrayList<>();
    Deque<Level> levels = new ArrayDeque<>();
    for (int i = 0; i < items.size(); i++) {
      int column = items.get(i).column();
      if (i == 0) {
        levels.push(new Level(column, -1));
      } else if (column > levels.peek().column()) {
        levels.push(new Level(column, items.get(i - 1).line()));
      } else if (column < levels.peek().column()) {
        // Each level is to the right of those under it in the stack.
        while (!levels.isEmpty() && levels.peek().column() > column) {
          levels.pop();
        }
        if (levels.isEmpty()) {
          levels.push(new Level(column, -1));
        }
      }
      parents.add(levels.peek().origin());
    }
    return parents;
  }
}
