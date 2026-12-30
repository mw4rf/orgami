package orgami.engine.operations;

import java.util.SortedMap;
import orgami.engine.settings.OrgFile;

/**
 * Where a file writes a tag; what only inherits it is not counted.
 *
 * @param entries how many headlines have it
 * @param lines how many {@code #+FILETAGS:} and {@code #+TAGS:} lines name it
 */
public record TagUses(int entries, int lines) {
  /** Returns the tags that a file writes, sorted. */
  public static SortedMap<String, TagUses> of(OrgFile file) {
    return TagChange.uses(file);
  }

  public TagUses plus(TagUses other) {
    return new TagUses(entries + other.entries, lines + other.lines);
  }
}
