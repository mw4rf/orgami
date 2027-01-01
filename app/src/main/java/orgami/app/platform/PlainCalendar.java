package orgami.app.platform;

import java.util.Map;
import java.util.OptionalInt;

/**
 * A source of events and of reminders that calls nothing of the system. It is one source: it is
 * opened, closed and told from once for both, and {@link #calendars} has those of both.
 */
interface PlainCalendar extends SystemCalendar, SystemReminders {
  @Override
  default OptionalInt missingName() {
    return OptionalInt.empty();
  }

  @Override
  default Map<Integer, Long> unansweredNames() {
    return Map.of();
  }

  @Override
  default long failedCalendarReadings() {
    return 0;
  }
}
