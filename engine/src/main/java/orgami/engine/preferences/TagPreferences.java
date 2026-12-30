package orgami.engine.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Section {@code tags}.
 *
 * @param persistent tags always offered
 * @param inherit whether an entry has the tags of its ancestors
 * @param excludeFromInheritance tags that are never inherited
 * @param column where tags are aligned, as {@code org-tags-column}: negative for the last column, 0
 *     for one space after the title
 * @param groups sets of tags that belong together
 * @param groupSearch whether a tag that is the parent of a group stands for the tags of the group
 *     too, as {@code org-group-tags}
 * @param keys fast selection key of a tag, one character
 * @param colors the colour of a tag, not checked here
 */
public record TagPreferences(
    List<String> persistent,
    boolean inherit,
    List<String> excludeFromInheritance,
    int column,
    List<Group> groups,
    boolean groupSearch,
    Map<String, String> keys,
    Map<String, String> colors) {
  public static final TagPreferences DEFAULTS =
      new TagPreferences(List.of(), true, List.of(), -77, List.of(), true, Map.of(), Map.of());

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
   * @param exclusive whether an entry has at most one of them, the parent included
   * @param parent the tag that stands for the others
   * @param tags the others; one of them may be the parent of another group
   */
  public record Group(boolean exclusive, Optional<String> parent, List<String> tags) {
    public Group {
      tags = List.copyOf(tags);
    }

    /** Makes a group that no tag stands for. */
    public Group(boolean exclusive, List<String> tags) {
      this(exclusive, Optional.empty(), tags);
    }

    /** Returns the tags with their parent before them. */
    public List<String> all() {
      return Stream.concat(parent.stream(), tags.stream()).distinct().toList();
    }
  }
}
