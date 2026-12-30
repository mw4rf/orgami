package orgami.engine.ical;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Optional;

/** The time zones that the calendars name, among those that Java knows. */
final class TimeZones {
  private TimeZones() {}

  /**
   * Returns the zone of a name. Some programs put their own address before the name of a zone,
   * after a slash (RFC 5545 §3.8.3.1): {@code /example.org/20240101/Europe/Paris}.
   */
  static Optional<ZoneId> of(String id) {
    String name = id.strip();
    Optional<ZoneId> known = known(name);
    while (known.isEmpty() && name.startsWith("/")) {
      int next = name.indexOf('/', 1);
      if (next < 0) {
        return Optional.empty();
      }
      known = known(name.substring(next + 1));
      name = name.substring(next);
    }
    return known;
  }

  private static Optional<ZoneId> known(String name) {
    try {
      return Optional.of(ZoneId.of(name));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }
}
