package orgami.engine.operations;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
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

  private static final Pattern ITEM =
      Pattern.compile("[ \\t]*(?:[-+]|[0-9]+[.)]|(?<=[ \\t])\\*)(?:[ \\t].*|)", Pattern.DOTALL);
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
      columns.add(DisplayWidth.column(text.substring(0, at)));
    }
  }

  /** The lines from {@code start} to before {@code end} in which a list is looked for. */
  private record Context(int start, int end, boolean literal) {}

  private boolean is(Pattern pattern, int line) {
    return pattern.matcher(lines.get(line)).matches();
  }

  private boolean isBlank(int line) {
    return lines.get(line).chars().allMatch(c -> OrgCharacters.isBlank((char) c));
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
        }
      }
    }
    return new Context(start, end, literal);
  }

  /** Returns whether a line has the shape of an item, in a place where Org looks for some. */
  boolean isItem(int line) {
    return is(ITEM, line - first) && !context(line - first).literal();
  }

  /** Returns the items of the list that has one on a line, those nested in others included. */
  List<Line> structure(int line) {
    int from = line - first;
    Context context = context(from);
    if (context.literal() || !is(ITEM, from)) {
      return List.of();
    }
    Deque<Integer> found = new ArrayDeque<>();
    int top = from;
    int least = Integer.MAX_VALUE;
    int at = from;
    while (true) {
      if (at <= context.start()) {
        if (is(ITEM, at)) {
          top = at;
          found.push(at);
        }
        break;
      }
      if (isTwoBlanks(at)) {
        break;
      }
      if (is(ITEM, at)) {
        found.push(at);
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
        at--;
      }
    }
    int highest = top;
    found.removeIf(item -> item < highest);
    List<Integer> items = new ArrayList<>(found);
    at = from + 1;
    while (at < context.end() && !isTwoBlanks(at)) {
      if (is(ITEM, at)) {
        items.add(at);
      } else if (!isBlank(at)) {
        if (columns.get(at) <= columns.get(top)) {
          break;
        }
        at = enclosedEnd(at, context.end());
      }
      at++;
    }
    return items.stream().map(item -> new Line(item + first, columns.get(item))).toList();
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
        if (levels.stream().anyMatch(level -> level.column() == column)) {
          while (levels.peek().column() != column) {
            levels.pop();
          }
        } else {
          while (!levels.isEmpty() && levels.peek().column() > column) {
            levels.pop();
          }
          if (levels.isEmpty()) {
            levels.push(new Level(column, -1));
          }
        }
      }
      parents.add(levels.peek().origin());
    }
    return parents;
  }
}
