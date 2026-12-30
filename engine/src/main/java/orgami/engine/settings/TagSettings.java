package orgami.engine.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.preferences.TagPreferences.Group;

/**
 * What one file says of tags.
 *
 * @param fileTags the tags of {@code #+FILETAGS:}, in order, duplicates kept, before any exclusion
 *     from inheritance
 * @param inherit whether an entry has the tags of its ancestors and of the file
 * @param excludedFromInheritance tags that are never inherited
 * @param offered the tags to choose from: those of the preferences, then those of the {@code
 *     #+TAGS:} lines of the file, each once; a key of the file replaces that of the preferences
 * @param groups the tags that belong together, those of the preferences first
 */
public record TagSettings(
    List<String> fileTags,
    boolean inherit,
    Set<String> excludedFromInheritance,
    List<Offered> offered,
    List<Group> groups) {
  public TagSettings {
    fileTags = List.copyOf(fileTags);
    excludedFromInheritance = Set.copyOf(excludedFromInheritance);
    offered = List.copyOf(offered);
    groups = List.copyOf(groups);
  }

  /**
   * Returns the tags of an entry after others are added to them: the ones it has keep their order,
   * and the new ones come last. A new tag of an exclusive group takes the others of the group off,
   * as the fast selection of Org does (oracle {@code tags-fast-*}); a tag that the entry has
   * already changes nothing.
   *
   * @param own the tags of the entry itself
   */
  public List<String> added(List<String> own, List<String> names) {
    List<String> tags = new ArrayList<>(own);
    for (String name : names) {
      if (!tags.contains(name)) {
        groups.stream()
            .filter(group -> group.exclusive() && group.tags().contains(name))
            .forEach(group -> tags.removeAll(group.tags()));
        tags.add(name);
      }
    }
    return List.copyOf(tags);
  }

  /**
   * A tag to choose.
   *
   * @param key fast selection key, one character
   */
  public record Offered(String tag, Optional<String> key) {
    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Offered[length=" + tag.length() + "]";
    }
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "TagSettings[fileTags=" + fileTags.size() + ", offered=" + offered.size() + "]";
  }
}
