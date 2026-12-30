package orgami.app.model;

import java.time.LocalDate;
import java.util.List;
import orgami.app.platform.SystemEvent;

/**
 * The events of the calendar of the system that the user has in sight, for the pages. Used on the
 * JavaFX Application Thread.
 */
@FunctionalInterface
public interface EventSource {
  /** There are none. */
  EventSource NONE = (_, _) -> List.of();

  /**
   * Returns the events known on some days, at once. If some are not known yet they are asked for,
   * and the pages are told when they are there: no entry waits for an event.
   *
   * @param last included
   */
  List<SystemEvent> between(LocalDate first, LocalDate last);
}
