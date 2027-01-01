package orgami.engine.ical;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A date, or a date and a time, as a calendar writes it (RFC 5545 §3.3.4 and §3.3.5).
 *
 * @param time midnight for a date
 * @param wholeDay whether it is a date
 * @param zone nothing for a date and for a time that is the same on every clock
 */
record Moment(LocalDateTime time, boolean wholeDay, Optional<Zone> zone) {
  private static final Pattern WRITTEN =
      Pattern.compile("(\\d{4})(\\d\\d)(\\d\\d)(?:[Tt](\\d\\d)(\\d\\d)(\\d\\d)([Zz])?)?");

  /**
   * @param zone that of the property, for a time that does not say that it is in UTC
   */
  static Optional<Moment> of(String written, Optional<Zone> zone) {
    Matcher matcher = WRITTEN.matcher(written.strip());
    if (!matcher.matches()) {
      return Optional.empty();
    }
    boolean wholeDay = matcher.group(4) == null;
    try {
      LocalDateTime time =
          LocalDateTime.of(
              number(matcher, 1),
              number(matcher, 2),
              number(matcher, 3),
              wholeDay ? 0 : number(matcher, 4),
              wholeDay ? 0 : number(matcher, 5),
              // A leap second is the last one of its minute.
              wholeDay ? 0 : Math.min(number(matcher, 6), 59));
      return Optional.of(
          new Moment(
              time,
              wholeDay,
              wholeDay
                  ? Optional.empty()
                  : matcher.group(7) != null ? Optional.of(Zone.UTC) : zone));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  private static int number(Matcher matcher, int group) {
    return Integer.parseInt(matcher.group(group));
  }

  /** Where the clock of this goes on: one that has no zone has no change of clock either. */
  Zone clock() {
    return zone.orElse(Zone.UTC);
  }

  /**
   * Returns the time that this is for an event, on the clock of the event.
   *
   * @param local the zone in which a time without zone is, for one that has a zone
   */
  LocalDateTime on(Moment event, Zone local) {
    if (wholeDay || event.wholeDay || zone.isEmpty()) {
      // Through the zone too: an hour that a clock leaves out is the next one, here as there.
      return event.clock().at(time).toLocalDateTime();
    }
    return event.zone.orElse(local).at(clock().at(time).toInstant()).toLocalDateTime();
  }

  /**
   * Returns the time that the clock of the user shows then: the same for a date, and for a time
   * that is the same on every clock.
   *
   * @param local the zone of the user
   */
  LocalDateTime shown(Zone local) {
    return zone.isEmpty() ? time : local.at(clock().at(time).toInstant()).toLocalDateTime();
  }

  @Override
  public String toString() {
    return "Moment[wholeDay=" + wholeDay + "]";
  }
}
