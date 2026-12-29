package orgami.engine.operations;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.OptionalInt;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/**
 * What an {@link Operation} works on.
 *
 * @param file the file as it is on disk, parsed with its own settings
 * @param entry the entry that the user acts on, already located: its place in {@code
 *     Document.allEntries}; empty for the file itself
 * @param preferences the ones that the settings of the file come from; they say how to write
 * @param now the time that is recorded, in the time zone of the user
 */
public record Situation(
    OrgFile file, OptionalInt entry, Preferences preferences, LocalDateTime now) {
  /**
   * @throws IllegalArgumentException if the document has no such entry
   */
  public Situation {
    Objects.requireNonNull(preferences);
    Objects.requireNonNull(now);
    int count = file.document().allEntries().size();
    if (entry.isPresent() && (entry.getAsInt() < 0 || entry.getAsInt() >= count)) {
      throw new IllegalArgumentException("no entry " + entry.getAsInt() + " of " + count);
    }
  }

  /** Returns the entry for an operation that needs one. */
  int target() {
    return entry.orElseThrow(() -> new IllegalArgumentException("the operation needs an entry"));
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Situation[entry=" + entry + "]";
  }
}
