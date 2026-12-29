package orgami.orgcore.parser;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/**
 * The closing lines of a section, found in one pass, so that a section full of openings without an
 * end is still read in linear time.
 */
final class ClosingLines {
  private static final TreeSet<Integer> NONE = new TreeSet<>();

  private final TreeSet<Integer> drawerEnds = new TreeSet<>();
  private final Map<String, TreeSet<Integer>> blockEnds = new HashMap<>();

  ClosingLines(DrawerParser drawers, BlockParser blocks, int firstLine, int endLine) {
    for (int line = firstLine; line < endLine; line++) {
      if (drawers.isEndLine(line)) {
        drawerEnds.add(line);
      } else {
        int at = line;
        blocks
            .endName(line)
            .ifPresent(name -> blockEnds.computeIfAbsent(name, _ -> new TreeSet<>()).add(at));
      }
    }
  }

  /** Returns the first {@code :END:} after a line and before {@code limit}, or -1. */
  int drawerEnd(int line, int limit) {
    return before(limit, drawerEnds.higher(line));
  }

  /** Returns the first closing line of a block after a line and before {@code limit}, or -1. */
  int blockEnd(String name, int line, int limit) {
    return before(limit, blockEnds.getOrDefault(name, NONE).higher(line));
  }

  private static int before(int limit, Integer line) {
    return line != null && line < limit ? line : -1;
  }
}
