package orgami.engine.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import orgami.engine.preferences.TodoPreferences.SequenceType;

/**
 * One list of task keywords as it was declared.
 *
 * <p>Whether a keyword counts as done is told by {@link TodoKeywords#isDone}: that also depends on
 * the other lists of the file.
 *
 * @param active the keywords before the bar; without a bar, all but the last
 * @param done the keywords after the bar, possibly none; without a bar, the last one
 */
public record KeywordSequence(SequenceType type, List<String> active, List<String> done) {
  public KeywordSequence {
    active = List.copyOf(active);
    done = List.copyOf(done);
  }

  /** Returns all the keywords in order. */
  public List<String> words() {
    List<String> words = new ArrayList<>(active);
    words.addAll(done);
    return Collections.unmodifiableList(words);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "KeywordSequence[active=" + active.size() + ", done=" + done.size() + "]";
  }
}
