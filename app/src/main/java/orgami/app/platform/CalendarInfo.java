package orgami.app.platform;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A calendar, or a list of reminders, that a {@link SystemCalendar} or {@link SystemReminders} has.
 * Its texts are treated as those of a {@link SystemEvent}: they are shown and go nowhere else, but
 * for the name that the user has written to the preferences.
 *
 * @param name as the events and the reminders in it give it, to the character; may be empty
 * @param account that of the system which has it; files and subscriptions have none
 * @param color as {@code #rrggbb}
 */
public record CalendarInfo(
    String name, Optional<String> account, Optional<String> color, Kind kind, Origin origin) {
  /** What is in it. */
  public enum Kind {
    EVENTS,
    REMINDERS
  }

  /** Where it comes from. */
  public enum Origin {
    SYSTEM,
    FILE,
    SUBSCRIPTION
  }

  public CalendarInfo {
    Objects.requireNonNull(name);
    account = SystemEvent.usable(account);
    Objects.requireNonNull(color);
    Objects.requireNonNull(kind);
    Objects.requireNonNull(origin);
  }

  /** The colours that a calendar without one is given, which are those to choose from. */
  public static List<String> colors() {
    return ShownCalendar.COLORS;
  }

  /** Says neither its name nor its account: a log or a report may hold this. */
  @Override
  public String toString() {
    return "CalendarInfo[kind=" + kind + ", origin=" + origin + "]";
  }
}
