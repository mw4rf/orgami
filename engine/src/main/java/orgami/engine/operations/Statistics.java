package orgami.engine.operations;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.inline.StatisticsCookie;

/**
 * The counts of finished tasks for the statistics cookies of headlines (plan/FIDELITY.md, F17).
 *
 * <p>Only the entry directly above a task is updated, and it counts the tasks of the level of that
 * task; with the word {@code recursive} in {@code COOKIE_DATA}, every entry up to the one that says
 * so is, and it counts the tasks of every level (oracle {@code cookie-level-*}, {@code
 * cookie-recursive-*}).
 */
final class Statistics {
  static final String COOKIE_DATA = "COOKIE_DATA";
  private static final Pattern RECURSIVE = Pattern.compile("\\brecursive\\b");

  /** Where checkboxes are counted, Org does not mind the letter case. */
  private static final Pattern RECURSIVE_FOR_BOXES =
      Pattern.compile(RECURSIVE.pattern(), Pattern.CASE_INSENSITIVE);

  private static final Pattern CHECKBOX =
      Pattern.compile("\\bcheckbox\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern TODO = Pattern.compile("\\btodo\\b", Pattern.CASE_INSENSITIVE);

  /** A number of things and how many of them are done. */
  record Count(int done, int all) {
    /** Returns what Org writes for a cookie of either form. */
    String fill(StatisticsCookie cookie) {
      return cookie.percentage()
          ? "[" + 100L * done / Math.max(1, all) + "%]"
          : "[" + done + "/" + all + "]";
    }
  }

  private final List<EntryInfo> entries;
  private final TodoKeywords keywords;
  private final int[] parents;
  private final List<Optional<String>> states = new ArrayList<>();

  Statistics(FileOutline outline) {
    this.entries = outline.entries();
    this.keywords = outline.file().settings().keywords();
    this.parents = new int[entries.size()];
    for (int i = 0; i < parents.length; i++) {
      int above = i - 1;
      while (above >= 0 && level(above) >= level(i)) {
        above = parents[above];
      }
      parents[i] = above;
      states.add(entries.get(i).keyword());
    }
  }

  /** Counts with another state for an entry than the one in the file. */
  void setState(int entry, Optional<String> state) {
    states.set(entry, state);
  }

  /** Returns what a change of an entry does to those above it, the nearest first. */
  Map<Integer, Count> above(int entry) {
    Map<Integer, Count> counts = new LinkedHashMap<>();
    int parent = parents[entry];
    if (parent < 0) {
      return counts;
    }
    Optional<PropertyValue> data = entries.get(parent).inheritedProperty(COOKIE_DATA);
    boolean recursive = data.filter(value -> RECURSIVE.matcher(value.text()).find()).isPresent();
    Optional<EntryInfo> holder = data.flatMap(PropertyValue::holder);
    for (int at = parent; at >= 0; at = parents[at]) {
      EntryInfo info = entries.get(at);
      if (says(info, CHECKBOX)) {
        break;
      }
      counts.put(at, count(at, recursive ? 0 : level(entry)));
      if (!recursive || holder.filter(one -> one == info).isPresent()) {
        break;
      }
    }
    return counts;
  }

  /** Returns whether an entry reserves its cookies for its tasks. */
  boolean countsTasksOnly(int entry) {
    return says(entries.get(entry), TODO);
  }

  /**
   * Returns whether {@code COOKIE_DATA} reserves the cookies for the tasks: none of them, in the
   * text neither, counts checkboxes (oracle {@code checkbox-cookie-todo-items}).
   */
  static boolean countsTasksOnly(Optional<String> cookieData) {
    return cookieData.filter(text -> TODO.matcher(text).find()).isPresent();
  }

  /**
   * Returns whether {@code COOKIE_DATA} or the preferences ask for the checkboxes of every level
   * (oracle {@code checkbox-cookie-recursive-items}, {@code *-not-hierarchical*}).
   */
  static boolean countsEveryBox(Optional<String> cookieData, Preferences preferences) {
    return !preferences.checkboxes().hierarchical()
        || cookieData.filter(text -> RECURSIVE_FOR_BOXES.matcher(text).find()).isPresent();
  }

  /** Returns what an entry says of its cookies. */
  Optional<String> cookieData(int entry) {
    return entries.get(entry).ownProperty(COOKIE_DATA).map(PropertyValue::text);
  }

  private static boolean says(EntryInfo entry, Pattern word) {
    return entry
        .ownProperty(COOKIE_DATA)
        .filter(value -> word.matcher(value.text()).find())
        .isPresent();
  }

  /**
   * @param onlyLevel the level of the tasks that count, or 0 for all of them
   */
  private Count count(int entry, int onlyLevel) {
    int all = 0;
    int done = 0;
    for (int i = entry + 1; i < entries.size() && level(i) > level(entry); i++) {
      if (states.get(i).isPresent() && (onlyLevel == 0 || level(i) == onlyLevel)) {
        all++;
        done += keywords.isDone(states.get(i).get()) ? 1 : 0;
      }
    }
    return new Count(done, all);
  }

  private int level(int entry) {
    return entries.get(entry).entry().level();
  }
}
