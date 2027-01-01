package orgami.app.model;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;

/**
 * Which calendars and lists of reminders the preferences show, whatever their source: {@code
 * calendar.system_calendars} and {@code calendar.hidden_calendars} (DEC-052).
 *
 * <p>An item of the two stands for every calendar of that name. One with a {@code /} also stands
 * for the calendars whose account is before the first {@code /} and whose name is all that is after
 * it. Names are compared to the character: an item in another case, or with a space more, is
 * another name.
 *
 * @param only the only ones that are shown; empty for all
 * @param hidden those that are not, even if they are in {@code only}
 */
public record CalendarNames(List<String> only, List<String> hidden) {
  /** Shows every calendar. */
  public static final CalendarNames ALL = new CalendarNames(List.of(), List.of());

  private static final char SEPARATOR = '/';

  public CalendarNames {
    only = List.copyOf(only);
    hidden = List.copyOf(hidden);
  }

  public boolean shows(String name, Optional<String> account) {
    return (only.isEmpty() || isIn(only, name, account)) && !isIn(hidden, name, account);
  }

  public boolean shows(CalendarInfo calendar) {
    return shows(calendar.name(), calendar.account());
  }

  /** Whether the calendar of an event is shown. A holiday of the preferences is in none. */
  public boolean shows(SystemEvent event) {
    return event.holiday() || shows(event.calendar(), event.account());
  }

  /** Whether the list of a reminder is shown. */
  public boolean shows(SystemReminder reminder) {
    return shows(reminder.calendar(), reminder.account());
  }

  private static boolean isIn(List<String> items, String name, Optional<String> account) {
    return items.stream().anyMatch(item -> standsFor(item, name, account));
  }

  /** Whether an item of the preferences stands for a calendar, perhaps among others. */
  public static boolean standsFor(String item, String name, Optional<String> account) {
    if (item.equals(name)) {
      return true;
    }
    int end = item.indexOf(SEPARATOR);
    return end >= 0
        && account.filter(item.substring(0, end)::equals).isPresent()
        && item.substring(end + 1).equals(name);
  }

  /**
   * Returns the item to write in the preferences for a calendar: its name, or {@code account/name}
   * if the name alone also stands for a calendar of another name or account. Events and reminders
   * are not told apart: a calendar and a list with the same name and account have the same item.
   *
   * <p>The item may still stand for others when nothing tells them apart: two files with one name,
   * or an account with a {@code /} in its own name.
   *
   * @param all those that are known, this one among them or not
   * @return empty if the preferences cannot name it: it has no name, and no account that helps
   */
  public static Optional<String> itemFor(CalendarInfo calendar, Collection<CalendarInfo> all) {
    String name = calendar.name();
    Optional<String> account = calendar.account();
    boolean named = !name.isBlank();
    boolean alone =
        all.stream()
            .filter(other -> !(other.name().equals(name) && other.account().equals(account)))
            .noneMatch(other -> standsFor(name, other.name(), other.account()));
    if (named && alone) {
      return Optional.of(name);
    }
    return account
        .map(text -> text + SEPARATOR + name)
        .filter(item -> standsFor(item, name, account))
        .or(() -> named ? Optional.of(name) : Optional.empty());
  }

  // --- What becomes of the two when the user shows or hides a calendar -----------------------

  /**
   * Returns what the preferences become when a calendar is shown, or hidden. The others stay as
   * they are, but for those that no item tells from this one, which follow it: a file named as a
   * calendar of an account, or two files of one name. What stands for a calendar that is not known
   * now is kept, unless it stands for this one too.
   *
   * @param all those that are known, this one among them
   * @return these names if they say so already, or if the preferences cannot name the calendar
   */
  public CalendarNames with(CalendarInfo calendar, boolean shown, Collection<CalendarInfo> all) {
    Optional<String> item = itemFor(calendar, all);
    return shows(calendar) == shown || item.isEmpty()
        ? this
        : shown ? showing(calendar, item.get(), all) : hiding(calendar, item.get(), all);
  }

  /**
   * Takes it out of {@code only} if it is there, which is one item less; else, or if the others
   * would not stay as they are, it goes among the hidden ones.
   */
  private CalendarNames hiding(CalendarInfo calendar, String item, Collection<CalendarInfo> all) {
    List<String> left = only.stream().filter(one -> !standsFor(one, calendar)).toList();
    // Without any item the list would stand for every calendar.
    if (left.size() < only.size()) {
      CalendarNames without = new CalendarNames(left, hidden);
      for (CalendarInfo other : all) {
        if (shows(other) && !without.isAmong(other)) {
          Optional<String> own = itemFor(other, all).filter(one -> !standsFor(one, calendar));
          without = own.map(without::withOnly).orElse(without);
        }
      }
      CalendarNames found = without;
      if (!found.only.isEmpty()
          && all.stream()
              .filter(other -> !isSame(other, calendar))
              .allMatch(other -> found.shows(other) == shows(other))) {
        return found;
      }
    }
    return withHidden(item);
  }

  /** What hides it goes; those that it hid as well, or that it shows as well, get their own. */
  private CalendarNames showing(CalendarInfo calendar, String item, Collection<CalendarInfo> all) {
    CalendarNames names =
        new CalendarNames(only, hidden.stream().filter(one -> !standsFor(one, calendar)).toList());
    if (!names.isAmong(calendar)) {
      names = names.withOnly(item);
    }
    for (CalendarInfo other : all) {
      if (!isSame(other, calendar) && !shows(other) && names.shows(other)) {
        Optional<String> own =
            itemFor(other, all)
                .filter(one ->
                    all.stream()
                        .filter(seen -> isSame(seen, calendar) || shows(seen))
                        .noneMatch(seen -> standsFor(one, seen)));
        names = own.map(names::withHidden).orElse(names);
      }
    }
    return names;
  }

  private boolean isAmong(CalendarInfo calendar) {
    return only.isEmpty() || isIn(only, calendar.name(), calendar.account());
  }

  private CalendarNames withOnly(String item) {
    return new CalendarNames(Stream.concat(only.stream(), Stream.of(item)).toList(), hidden);
  }

  private CalendarNames withHidden(String item) {
    return new CalendarNames(only, Stream.concat(hidden.stream(), Stream.of(item)).toList());
  }

  private static boolean standsFor(String item, CalendarInfo calendar) {
    return standsFor(item, calendar.name(), calendar.account());
  }

  private static boolean isSame(CalendarInfo one, CalendarInfo other) {
    return one.name().equals(other.name()) && one.account().equals(other.account());
  }

  /** Says no name: a log or a report may hold this. */
  @Override
  public String toString() {
    return "CalendarNames[only=" + only.size() + ", hidden=" + hidden.size() + "]";
  }
}
