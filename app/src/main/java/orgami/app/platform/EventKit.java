package orgami.app.platform;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * What {@link MacCalendar} needs of EventKit, call by call, so that what it decides is tested
 * without the system. Any method may fail with any exception or error, none of which has a text of
 * an event. All are for the thread of the calendar.
 */
interface EventKit {
  /**
   * An event as the system gives it. Its texts are treated as those of a {@link SystemEvent}.
   *
   * @param start seconds since 1970
   * @param end seconds since 1970
   * @param calendar the name of its calendar
   */
  record Found(
      String title,
      double start,
      double end,
      boolean allDay,
      String calendar,
      Optional<Rgb> color,
      Optional<String> place) {
    @Override
    public String toString() {
      return "Found[allDay=" + allDay + "]";
    }
  }

  /** A colour in sRGB, each part from 0 to 1 but for what the system rounds. */
  record Rgb(double red, double green, double blue) {}

  /** Returns a text of the Info.plist of the application, if it has it. Asks EventKit nothing. */
  Optional<String> info(String key);

  /** Returns the {@code EKAuthorizationStatus} for events. Asks the user nothing. */
  long status();

  /**
   * Tells, on a thread of its own, when events have changed or the user has answered, until {@link
   * #close}. Asks the user nothing.
   */
  void watch(Runnable action);

  /** Has the system ask the user, and waits for the answer for a while. */
  void ask(Duration limit);

  /** Forgets what was read, and what was allowed when it was. */
  void renew();

  /** Reads the events that touch a time of four years at most, one for each time they occur. */
  void read(Instant start, Instant end, Consumer<Found> consumer);

  void close();
}
