package orgami.engine.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.preferences.TagPreferences;
import orgami.engine.preferences.TagPreferences.Group;
import orgami.engine.settings.TagSettings.Offered;

/** Collects the tags offered in a file: those of the preferences and of {@code #+TAGS:} lines. */
final class TagLines {
  /** A tag, with its key in parentheses; Org leaves out a word of another form. */
  private static final Pattern TAG =
      Pattern.compile("([\\p{L}\\p{M}\\p{Nl}\\p{Nd}_@#%]+)(?:\\((.)\\))?");

  private final Map<String, Optional<String>> offered = new LinkedHashMap<>();
  private final List<Group> groups = new ArrayList<>();

  void add(TagPreferences preferences) {
    preferences.persistent().forEach(tag -> offer(tag, preferences));
    for (Group group : preferences.groups()) {
      group.tags().forEach(tag -> offer(tag, preferences));
      groups.add(group);
    }
  }

  private void offer(String tag, TagPreferences preferences) {
    offered.putIfAbsent(tag, Optional.ofNullable(preferences.keys().get(tag)));
  }

  /**
   * Adds the tags of a line. {@code { a b }} is a group of which an entry has one at most; {@code [
   * g : a b ]} and {@code { g : a b }} are groups that have a tag of their own.
   */
  void add(String line) {
    Set<String> group = null;
    boolean exclusive = false;
    for (String word : Words.of(line)) {
      switch (word) {
        case "{", "[" -> {
          group = new LinkedHashSet<>();
          exclusive = word.equals("{");
        }
        case "}", "]" -> {
          if (group != null && !group.isEmpty()) {
            groups.add(new Group(exclusive, List.copyOf(group)));
          }
          group = null;
        }
        default -> {
          Matcher tag = TAG.matcher(word);
          if (tag.matches()) {
            offered.putIfAbsent(tag.group(1), Optional.ofNullable(tag.group(2)));
            if (group != null) {
              group.add(tag.group(1));
            }
          }
        }
      }
    }
  }

  List<Offered> offered() {
    return offered.entrySet().stream()
        .map(tag -> new Offered(tag.getKey(), tag.getValue()))
        .toList();
  }

  List<Group> groups() {
    return groups;
  }
}
