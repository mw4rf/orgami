package orgami.engine.ical;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;

/**
 * A time zone, of Java or defined by a file, which cannot be a {@link ZoneId}. Both kinds do the
 * same with a change of clock as {@link java.time.ZonedDateTime}: a time that the clock leaves out
 * is as much later as the clock goes forward, and of a time that comes twice it is the first.
 */
record Zone(ZoneRules rules) {
  static final Zone UTC = of(ZoneOffset.UTC);

  static Zone of(ZoneId id) {
    return new Zone(id.getRules());
  }

  OffsetDateTime at(LocalDateTime time) {
    ZoneOffsetTransition change = rules.getTransition(time);
    if (change == null) {
      return time.atOffset(rules.getOffset(time));
    }
    return change.isGap()
        ? time.plus(change.getDuration()).atOffset(change.getOffsetAfter())
        : time.atOffset(change.getOffsetBefore());
  }

  OffsetDateTime at(Instant instant) {
    return instant.atOffset(rules.getOffset(instant));
  }

  @Override
  public String toString() {
    return "Zone";
  }
}
