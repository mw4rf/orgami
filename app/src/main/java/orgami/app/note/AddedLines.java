package orgami.app.note;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The lines that a save has added to a text, such as those of new identifiers. The user may have
 * typed on meanwhile: the lines go into the later text too, or the next save would remove them.
 */
public final class AddedLines {
  private final List<String> before;

  /** By the place of the line of the first text that they are above; empty if there is none. */
  private final Optional<Map<Integer, List<String>>> added;

  private AddedLines(List<String> before, Optional<Map<Integer, List<String>>> added) {
    this.before = before;
    this.added = added;
  }

  /** Compares a text with the same one as it was written. */
  public static AddedLines between(String text, String written) {
    List<String> before = lines(text);
    Map<Integer, List<String>> added = new TreeMap<>();
    int at = 0;
    for (String line : lines(written)) {
      if (at < before.size() && line.equals(before.get(at))) {
        at++;
      } else {
        added.computeIfAbsent(at, _ -> new ArrayList<>()).add(line);
      }
    }
    // Something else than whole lines was added.
    boolean whole = at == before.size() && !added.isEmpty();
    return new AddedLines(before, whole ? Optional.of(added) : Optional.empty());
  }

  /**
   * Returns a later text with the lines, except where something else is now. Nothing if no line can
   * be added.
   */
  public Optional<String> into(String later) {
    if (added.isEmpty()) {
      return Optional.empty();
    }
    List<String> now = lines(later);
    int limit = Math.min(before.size(), now.size());
    int head = 0;
    while (head < limit && before.get(head).equals(now.get(head))) {
      head++;
    }
    int tail = 0;
    while (tail < limit - head
        && before.get(before.size() - 1 - tail).equals(now.get(now.size() - 1 - tail))) {
      tail++;
    }
    List<String> all = new ArrayList<>(now);
    boolean any = false;
    // From the end, so that the places above stay what they are.
    List<Integer> places = new ArrayList<>(added.get().keySet());
    Collections.reverse(places);
    for (int place : places) {
      if (place <= head) {
        all.addAll(place, added.get().get(place));
      } else if (place > before.size() - tail) {
        all.addAll(place + now.size() - before.size(), added.get().get(place));
      } else {
        continue;
      }
      any = true;
    }
    return any ? Optional.of(String.join("\n", all)) : Optional.empty();
  }

  private static List<String> lines(String text) {
    return List.of(text.split("\n", -1));
  }

  /** Describes nothing of the content (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "AddedLines[" + before.size() + "]";
  }
}
