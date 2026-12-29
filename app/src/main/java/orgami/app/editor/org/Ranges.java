package orgami.app.editor.org;

import java.util.ArrayList;
import java.util.List;
import orgami.app.editor.LineStyler.StyledRange;

/** Collects styled ranges from left to right. Offsets are those of whoever uses it. */
final class Ranges {
  private final List<StyledRange> found = new ArrayList<>();

  /** Adds a range, unless it is empty or plain; it goes with the one before if that is alike. */
  void add(int start, int end, List<String> classes) {
    if (start >= end || classes.isEmpty()) {
      return;
    }
    if (!found.isEmpty()
        && found.getLast().end() == start
        && found.getLast().classes().equals(classes)) {
      start = found.removeLast().start();
    }
    found.add(new StyledRange(start, end, classes));
  }

  List<StyledRange> list() {
    return found;
  }

  /** Adds the parts of other ranges between two offsets. */
  void addWithin(List<StyledRange> others, int start, int end) {
    for (int i = firstEndingAfter(others, start); i < others.size(); i++) {
      StyledRange range = others.get(i);
      if (range.start() >= end) {
        break;
      }
      add(Math.max(start, range.start()), Math.min(end, range.end()), range.classes());
    }
  }

  private static int firstEndingAfter(List<StyledRange> ranges, int offset) {
    int low = 0;
    int high = ranges.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (ranges.get(middle).end() <= offset) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low;
  }

  /** Returns ranges that have one more class between two offsets. */
  static List<StyledRange> withClass(
      List<StyledRange> ranges, int start, int end, String styleClass) {
    Ranges result = new Ranges();
    int at = start;
    for (StyledRange range : ranges) {
      int from = Math.clamp(range.start(), start, end);
      int to = Math.clamp(range.end(), start, end);
      if (range.start() >= end) {
        result.add(at, end, List.of(styleClass));
        at = end;
      }
      result.add(range.start(), Math.min(range.end(), start), range.classes());
      result.add(at, from, List.of(styleClass));
      result.add(from, to, with(range.classes(), styleClass));
      result.add(Math.max(range.start(), end), range.end(), range.classes());
      at = Math.max(at, to);
    }
    result.add(at, end, List.of(styleClass));
    return result.list();
  }

  static List<String> with(List<String> classes, String... more) {
    List<String> all = new ArrayList<>(classes);
    all.addAll(List.of(more));
    return List.copyOf(all);
  }
}
