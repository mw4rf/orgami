package orgami.orgcore.parser;

import java.util.TreeSet;

/**
 * The closing lines of a section, found in one pass, so that a section full of openings without an
 * end is still read in linear time.
 */
final class ClosingLines {
  private final TreeSet<Integer> drawerEnds = new TreeSet<>();

  ClosingLines(DrawerParser drawers, int firstLine, int endLine) {
    for (int line = firstLine; line < endLine; line++) {
      if (drawers.isEndLine(line)) {
        drawerEnds.add(line);
      }
    }
  }

  /** Returns the first {@code :END:} after a line and before {@code limit}, or -1. */
  int drawerEnd(int line, int limit) {
    return before(limit, drawerEnds.higher(line));
  }

  private static int before(int limit, Integer line) {
    return line != null && line < limit ? line : -1;
  }
}
