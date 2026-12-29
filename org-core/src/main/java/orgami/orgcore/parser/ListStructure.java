package orgami.orgcore.parser;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/**
 * The items of a list, those of its nested lists included, found in one pass over its lines. As in
 * Org, indentation decides: an item ends before the next line that is not more indented than its
 * bullet, and two blank lines end every item.
 *
 * <p>Verify: read in the source of Org 9.8.7 and probed; an oracle case is to be added.
 */
final class ListStructure {
  private static final int NOT_AN_ITEM = 0;

  private final int firstLine;

  /** For each line from the first one, the line after the item that starts there, or 0. */
  private int[] ends = new int[16];

  private int[] indentations = new int[16];

  private ListStructure(int firstLine) {
    this.firstLine = firstLine;
  }

  private record OpenItem(int line, int indentation) {}

  /** Reads the list whose first item is on a line and which ends before {@code limit}. */
  static ListStructure read(
      Lines lines,
      ItemParser items,
      DrawerParser drawers,
      BlockParser blocks,
      ClosingLines closingLines,
      int firstLine,
      int limit) {
    ListStructure list = new ListStructure(firstLine);
    Deque<OpenItem> open = new ArrayDeque<>();
    int lastText = firstLine;
    int line = firstLine;
    while (line < limit) {
      if (lines.isBlank(line)) {
        if (line + 1 < limit && lines.isBlank(line + 1)) {
          break;
        }
        line++;
        continue;
      }
      int indentation = items.indentation(line);
      boolean item = items.isItem(line);
      list.close(open, indentation, item ? line : lastText + 1);
      if (item) {
        open.push(new OpenItem(line, indentation));
      } else if (open.isEmpty()) {
        return list;
      } else {
        // Nothing inside a block or a drawer ends an item.
        line = Math.max(line, enclosedEnd(line, limit, drawers, blocks, closingLines));
      }
      lastText = line;
      line++;
    }
    list.close(open, -1, lastText + 1);
    return list;
  }

  /** Returns the closing line of the block or the drawer that a line opens, or -1. */
  private static int enclosedEnd(
      int line, int limit, DrawerParser drawers, BlockParser blocks, ClosingLines closingLines) {
    if (drawers.isDrawerLine(line)) {
      return drawers.isEndLine(line) ? line : closingLines.drawerEnd(line, limit);
    }
    return blocks.beginName(line).map(name -> closingLines.blockEnd(name, line, limit)).orElse(-1);
  }

  /** Ends the open items that are not less indented than a line. */
  private void close(Deque<OpenItem> open, int indentation, int end) {
    while (!open.isEmpty() && open.peek().indentation() >= indentation) {
      OpenItem item = open.pop();
      int index = item.line() - firstLine;
      if (index >= ends.length) {
        int length = Math.max(index + 1, 2 * ends.length);
        ends = Arrays.copyOf(ends, length);
        indentations = Arrays.copyOf(indentations, length);
      }
      ends[index] = end;
      indentations[index] = item.indentation();
    }
  }

  boolean isItem(int line) {
    int index = line - firstLine;
    return index >= 0 && index < ends.length && ends[index] != NOT_AN_ITEM;
  }

  /** Returns the line after the last one of the item that starts on a line. */
  int itemEnd(int line) {
    return ends[line - firstLine];
  }

  /**
   * Returns the line after the last item of the list that starts on a line: items follow each other
   * with the same indentation. The end may be after {@code limit} only if it is there for the item.
   */
  int listEnd(int line, int limit) {
    int indentation = indentations[line - firstLine];
    int end = itemEnd(line);
    while (end < limit && isItem(end) && indentations[end - firstLine] == indentation) {
      end = itemEnd(end);
    }
    return Math.min(end, limit);
  }
}
