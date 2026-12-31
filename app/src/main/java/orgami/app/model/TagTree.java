package orgami.app.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import orgami.app.i18n.Messages;
import orgami.app.session.SessionState;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.Facet;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.SidebarPreferences;
import orgami.engine.preferences.TagFamilies;
import orgami.engine.query.TagGroups;

/**
 * The tags of the sidebar: a group has its tags under it, and one that belongs to two groups is
 * under both. A group is there if one of its tags is, and the count of each line is that of the
 * entries that a search for its tag finds.
 */
final class TagTree {
  /** Groups that hold one another may have more lines than any list could show. */
  private static final int MOST = 5_000;

  private static final int DEEPEST = 50;

  private final Messages messages;
  private final SidebarPreferences preferences;
  private final WorkspaceIndex listed;
  private final TagGroups groups;
  private final Set<String> used;
  private final Map<String, Integer> counts = new HashMap<>();

  private int lines;

  TagTree(SessionState state, Messages messages) {
    this.messages = messages;
    this.preferences = state.preferences().ui().sidebar();
    this.listed = state.content().listed();
    this.groups = TagGroups.of(state.content().listedFiles(), state.preferences());
    this.used = listed.counts(Facet.TAG).keySet();
  }

  List<SidebarItem> items() {
    Set<String> under = new HashSet<>();
    groups.members().values().forEach(under::addAll);
    Set<String> tops = new TreeSet<>(used);
    tops.addAll(groups.members().keySet());
    tops.removeAll(under);
    return items(tops, List.of());
  }

  private List<SidebarItem> items(Set<String> tags, List<String> parents) {
    List<SidebarItem> items = new ArrayList<>();
    for (String tag :
        tags.stream().sorted(SidebarModel.order(preferences, this::counted)).toList()) {
      if (isShown(tag)) {
        lines++;
        items.add(
            new SidebarItem(
                new SidebarItem.Tag(tag, parents),
                tag,
                preferences.showCounts() ? messages.whole(counted(tag)) : "",
                false,
                lines > MOST || parents.size() > DEEPEST
                    ? List.of()
                    : items(groups.members().getOrDefault(tag, Set.of()), and(parents, tag))));
      }
    }
    return items;
  }

  private static List<String> and(List<String> parents, String tag) {
    List<String> all = new ArrayList<>(parents);
    all.add(tag);
    return all;
  }

  private boolean isShown(String tag) {
    return used.contains(tag)
        || TagFamilies.below(tag, groups.members()).stream().anyMatch(used::contains);
  }

  private int counted(String tag) {
    return counts.computeIfAbsent(tag, this::count);
  }

  /** An entry counts once, whichever tags of a group it has. */
  private int count(String tag) {
    Predicate<String> finds = groups.finds(tag);
    Set<EntryInfo> entries = Collections.newSetFromMap(new IdentityHashMap<>());
    used.stream().filter(finds).forEach(name -> entries.addAll(listed.entries(Facet.TAG, name)));
    return entries.size();
  }
}
