package orgami.app.model;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;

/**
 * Makes one item of those that are the same in several calendars (DEC-053). Items of one calendar
 * are never made one, however alike: of those that are alike, the first of each calendar are one
 * item, the second of each are another, and so on. A calendar is told by its source, its account
 * and its name.
 *
 * <p>An item that already has others in {@code also} counts as one of each of its calendars, all of
 * them of the source that gives it.
 */
public final class SameItems {
  /** With the spaces that do not break, which a calendar may have before a punctuation mark. */
  private static final Pattern BLANKS = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

  private SameItems() {}

  /**
   * Returns the events in the order of the first of each. The others are in its {@code also}; what
   * it has no place, notes or address for, it takes from the first of them that has.
   *
   * @param sources what each source gives, the preferred one first
   */
  public static List<SystemEvent> events(List<List<SystemEvent>> sources) {
    return merge(
        sources,
        event -> new Key(plain(event.title()), List.of(event.start(), event.end(), event.allDay())),
        SystemEvent::calendars,
        SameItems::oneEvent);
  }

  /**
   * Returns the reminders in the order of the first of each, as {@link #events} does.
   *
   * @param sources what each source gives, the preferred one first
   */
  public static List<SystemReminder> reminders(List<List<SystemReminder>> sources) {
    return merge(
        sources,
        reminder ->
            new Key(
                plain(reminder.title()), List.of(reminder.due(), reminder.time(), reminder.done())),
        SystemReminder::calendars,
        SameItems::oneReminder);
  }

  private static SystemEvent oneEvent(List<SystemEvent> same) {
    SystemEvent first = same.getFirst();
    return new SystemEvent(
        first.title(),
        first.start(),
        first.end(),
        first.allDay(),
        first.calendar(),
        first.color(),
        firstOf(same, SystemEvent::place),
        first.holiday(),
        first.account(),
        firstOf(same, SystemEvent::notes),
        firstOf(same, SystemEvent::address),
        others(same, SystemEvent::calendars));
  }

  private static SystemReminder oneReminder(List<SystemReminder> same) {
    return same.getFirst()
        .withNotes(firstOf(same, SystemReminder::notes))
        .withAddress(firstOf(same, SystemReminder::address))
        .withAlso(others(same, SystemReminder::calendars));
  }

  private static <T> Optional<String> firstOf(List<T> same, Function<T, Optional<String>> part) {
    return same.stream().map(part).flatMap(Optional::stream).findFirst();
  }

  private static <T> List<FoundIn> others(List<T> same, Function<T, List<FoundIn>> calendars) {
    return same.stream().map(calendars).flatMap(List::stream).skip(1).toList();
  }

  /** Returns a title as it is compared; it is never shown so. */
  private static String plain(String title) {
    String composed = Normalizer.normalize(title, Normalizer.Form.NFC);
    return BLANKS.matcher(composed).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
  }

  private static <T> List<T> merge(
      List<List<T>> sources,
      Function<T, Key> key,
      Function<T, List<FoundIn>> calendars,
      Function<List<T>, T> one) {
    List<Group<T>> groups = new ArrayList<>();
    Map<Key, Alike<T>> alike = new HashMap<>();
    for (int i = 0; i < sources.size(); i++) {
      int source = i;
      for (T item : sources.get(i)) {
        Set<Calendar> holders =
            calendars.apply(item).stream()
                .map(found -> new Calendar(source, found.account(), found.calendar()))
                .collect(Collectors.toSet());
        alike
            .computeIfAbsent(key.apply(item), _ -> new Alike<>())
            .add(item, holders)
            .ifPresent(groups::add);
      }
    }
    return groups.stream()
        .map(group -> group.items.size() == 1 ? group.items.getFirst() : one.apply(group.items))
        .toList();
  }

  /** What tells an item from another: its title as it is compared, and its times. */
  private record Key(String title, List<Object> times) {
    /** Says nothing of its content. */
    @Override
    public String toString() {
      return "Key[]";
    }
  }

  private record Calendar(int source, Optional<String> account, String name) {
    /** Says nothing of its content. */
    @Override
    public String toString() {
      return "Calendar[]";
    }
  }

  /** Items that are one: no two are of one calendar. */
  private static final class Group<T> {
    private final List<T> items = new ArrayList<>();
    private final Set<Calendar> calendars = new HashSet<>();
  }

  /** The groups of one key. */
  private static final class Alike<T> {
    private final List<Group<T>> groups = new ArrayList<>();

    /**
     * For a calendar, how many of the first groups all have it: they are not looked at again, or
     * many items alike in one calendar would take the square of their number.
     */
    private final Map<Calendar, Integer> full = new HashMap<>();

    /** Puts an item in the first group that has none of its calendars, which is returned if new. */
    Optional<Group<T>> add(T item, Collection<Calendar> holders) {
      int at = holders.stream().mapToInt(holder -> full.getOrDefault(holder, 0)).max().orElse(0);
      while (at < groups.size() && !Collections.disjoint(groups.get(at).calendars, holders)) {
        at++;
      }
      boolean fresh = at == groups.size();
      if (fresh) {
        groups.add(new Group<>());
      }
      Group<T> group = groups.get(at);
      group.items.add(item);
      group.calendars.addAll(holders);
      for (Calendar holder : holders) {
        int count = full.getOrDefault(holder, 0);
        while (count < groups.size() && groups.get(count).calendars.contains(holder)) {
          count++;
        }
        full.put(holder, count);
      }
      return fresh ? Optional.of(group) : Optional.empty();
    }
  }
}
