package orgami.engine.preferences;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Walks the tags that stand for others, given with the tags that each is directly above. */
public final class TagFamilies {
  private TagFamilies() {}

  /** Returns every tag below a parent, at any depth; the parent only if it contains itself. */
  public static Set<String> below(String parent, Map<String, Set<String>> families) {
    Set<String> found = new LinkedHashSet<>();
    Deque<String> left = new ArrayDeque<>(families.getOrDefault(parent, Set.of()));
    while (!left.isEmpty()) {
      String tag = left.removeFirst();
      if (found.add(tag)) {
        left.addAll(families.getOrDefault(tag, Set.of()));
      }
    }
    return found;
  }

  /** Returns the parents that contain themselves, directly or through others. */
  public static Set<String> endless(Map<String, Set<String>> families) {
    return families.keySet().stream()
        .filter(parent -> below(parent, families).contains(parent))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
