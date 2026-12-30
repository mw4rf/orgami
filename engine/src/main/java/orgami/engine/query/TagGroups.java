package orgami.engine.query;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TagFamilies;
import orgami.engine.settings.TagSettings.Family;

/**
 * The tags that stand for others in a set of files, and what a search for a tag finds (oracle
 * {@code cases/groups}). Immutable.
 *
 * <p>As in the agenda of Org, what one file or the preferences say holds for all the files, and the
 * tags given to the same parent in several places add up. A parent that would contain itself,
 * directly or through others, stands for itself alone here; Org would have each of them find them
 * all.
 */
public final class TagGroups {
  /** No tag stands for another. */
  public static final TagGroups NONE = new TagGroups(Map.of(), true);

  /** The letters of a word for Org, which looks for whole words in a tag: {@code #} is none. */
  private static final String WORD = "[\\p{L}\\p{M}\\p{N}_@%]";

  private static final Pattern WHOLE = Pattern.compile(WORD + "(?:.*" + WORD + ")?");

  private final Map<String, Set<String>> members;
  private final Set<String> endless;
  private final boolean searched;

  private TagGroups(Map<String, Set<String>> families, boolean searched) {
    this.searched = searched;
    this.endless = Set.copyOf(TagFamilies.endless(families));
    Map<String, Set<String>> kept = new LinkedHashMap<>();
    families.forEach((parent, tags) -> {
      if (!endless.contains(parent)) {
        kept.put(parent, Collections.unmodifiableSet(tags));
      }
    });
    this.members = Collections.unmodifiableMap(kept);
  }

  /**
   * Returns the groups of some files. The settings of a file have those of the preferences, unless
   * the file wants none of their tags.
   */
  public static TagGroups of(Collection<FileOutline> files, Preferences preferences) {
    Map<String, Set<String>> families = new LinkedHashMap<>();
    // Most files say nothing, and have the same families.
    Set<List<Family>> seen = new HashSet<>();
    for (FileOutline file : files) {
      List<Family> some = file.file().settings().tags().families();
      if (!some.isEmpty() && seen.add(some)) {
        some.forEach(family ->
            families
                .computeIfAbsent(family.parent(), _ -> new LinkedHashSet<>())
                .addAll(family.tags()));
      }
    }
    boolean searched = preferences.tags().groupSearch();
    return families.isEmpty() && searched ? NONE : new TagGroups(families, searched);
  }

  /** Returns the parents with the tags that they are directly above, in the order of the files. */
  public Map<String, Set<String>> members() {
    return members;
  }

  /** Returns the parents that would contain themselves, whose tags belong to nothing. */
  public Set<String> endless() {
    return endless;
  }

  /**
   * Returns whether an entry has a tag, its own or inherited, that a search for a name finds.
   *
   * <p>A name is compared as written, letter case included. The name of a parent also finds the
   * tags below it, whatever the letter case, and as whole words: {@code lab} is found in {@code
   * lab#1}, and {@code #lab} never is.
   */
  public Predicate<EntryInfo> has(String name) {
    Predicate<String> tag = finds(name);
    return entry ->
        entry.ownTags().stream().anyMatch(tag) || entry.inheritedTags().stream().anyMatch(tag);
  }

  /** Returns whether a search for a name finds a tag; see {@link #has}. */
  public Predicate<String> finds(String name) {
    if (!searched
        || !WHOLE.matcher(name).matches()
        || members.keySet().stream().noneMatch(name::equalsIgnoreCase)) {
      return name::equals;
    }
    Set<String> all = new LinkedHashSet<>(Set.of(name));
    all.addAll(TagFamilies.below(name, members));
    String words = all.stream().map(Pattern::quote).collect(Collectors.joining("|"));
    return Pattern.compile(
            "(?<!" + WORD + ")(?=" + WORD + ")(?:" + words + ")(?<=" + WORD + ")(?!" + WORD + ")",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
        .asPredicate();
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof TagGroups groups
        && members.equals(groups.members)
        && endless.equals(groups.endless)
        && searched == groups.searched;
  }

  @Override
  public int hashCode() {
    return Objects.hash(members, endless, searched);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "TagGroups[" + members.size() + "]";
  }
}
