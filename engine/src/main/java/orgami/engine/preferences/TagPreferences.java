package orgami.engine.preferences;

import java.util.List;
import java.util.Map;

/**
 * Section {@code tags}.
 *
 * @param persistent tags always offered
 * @param inherit whether an entry has the tags of its ancestors
 * @param excludeFromInheritance tags that are never inherited
 * @param column where tags are aligned, as {@code org-tags-column}: negative for the last column, 0
 *     for one space after the title
 * @param groups sets of tags that belong together
 * @param keys fast selection key of a tag, one character
 * @param colors colour name or {@code #rrggbb} of a tag
 */
public record TagPreferences(
    List<String> persistent,
    boolean inherit,
    List<String> excludeFromInheritance,
    int column,
    List<Group> groups,
    Map<String, String> keys,
    Map<String, String> colors) {
  public static final TagPreferences DEFAULTS =
      new TagPreferences(List.of(), true, List.of(), -77, List.of(), Map.of(), Map.of());

  public TagPreferences {
    persistent = List.copyOf(persistent);
    excludeFromInheritance = List.copyOf(excludeFromInheritance);
    groups = List.copyOf(groups);
    keys = Copies.ordered(keys);
    colors = Copies.ordered(colors);
  }

  /**
   * A set of tags.
   *
   * @param exclusive whether an entry has at most one of them
   */
  public record Group(boolean exclusive, List<String> tags) {
    public Group {
      tags = List.copyOf(tags);
    }
  }
}
