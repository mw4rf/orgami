package orgami.engine.calendars;

import java.util.Objects;
import java.util.Optional;
import orgami.engine.ical.ReadCalendar;

/**
 * A subscription as the window shows it. Not changed after it is made.
 *
 * @param key that of its {@link Address}, which names it in a log
 * @param name that of the preferences, else the one the calendar gives itself, else the host
 * @param color {@code #rrggbb} of the preferences, else what the calendar says of itself, which may
 *     also be the name of a colour
 * @param calendar what was read last, whatever became of the address since
 * @param ownExport whether that is the export of orgami, whose events are those of the user's
 *     entries
 */
public record SubscribedCalendar(
    String key,
    String name,
    Optional<String> color,
    SubscriptionState state,
    Optional<ReadCalendar> calendar,
    boolean ownExport) {
  public SubscribedCalendar {
    Objects.requireNonNull(key);
    Objects.requireNonNull(name);
    Objects.requireNonNull(color);
    Objects.requireNonNull(state);
    Objects.requireNonNull(calendar);
  }

  /** Without the name and the colour, which are the user's or the calendar's. */
  @Override
  public String toString() {
    return "SubscribedCalendar[key=" + key + ", state=" + state + "]";
  }
}
