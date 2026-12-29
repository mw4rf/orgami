package orgami.engine.index;

import java.util.Optional;

/**
 * The value of a property for an entry.
 *
 * @param text possibly empty
 * @param holder the entry that has the line {@code :KEY:}: this one, or the ancestor it is
 *     inherited from; nothing if the value comes from the file, or is made of {@code :KEY+:} lines
 *     only
 */
public record PropertyValue(String text, Optional<EntryInfo> holder) {
  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PropertyValue[length=" + text.length() + "]";
  }
}
