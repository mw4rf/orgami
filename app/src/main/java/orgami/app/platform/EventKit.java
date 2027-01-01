package orgami.app.platform;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * What {@link MacCalendar} needs of EventKit, call by call, so that what it decides is tested
 * without the system. Any method may fail with any exception or error, none of which has a text of
 * an event. All are for the thread of the calendar.
 */
interface EventKit {
  /** What a calendar holds, and a permission is for: {@code EKEntityType}. */
  enum Entity {
    EVENTS(0),
    REMINDERS(1);

    private final long number;

    Entity(long number) {
      this.number = number;
    }

    long number() {
      return number;
    }
  }

  /**
   * An event as the system gives it. Its texts are treated as those of a {@link SystemEvent}.
   *
   * @param start seconds since 1970
   * @param end seconds since 1970
   * @param calendar the name of its calendar
   * @param account the name of the account that has the calendar
   * @param address its {@code URL}, as it is written
   */
  record Found(
      String title,
      double start,
      double end,
      boolean allDay,
      String calendar,
      Optional<Rgb> color,
      Optional<String> place,
      Optional<String> account,
      Optional<String> notes,
      Optional<String> address) {
    /** Makes an event without an account, notes or an address. */
    Found(
        String title,
        double start,
        double end,
        boolean allDay,
        String calendar,
        Optional<Rgb> color,
        Optional<String> place) {
      this(
          title,
          start,
          end,
          allDay,
          calendar,
          color,
          place,
          Optional.empty(),
          Optional.empty(),
          Optional.empty());
    }

    @Override
    public String toString() {
      return "Found[allDay=" + allDay + "]";
    }
  }

  /** A calendar as the system gives it. Its texts are treated as those of an event. */
  record FoundCalendar(String name, Optional<Rgb> color, Optional<String> account) {
    @Override
    public String toString() {
      return "FoundCalendar[]";
    }
  }

  /** A colour in sRGB, each part from 0 to 1 but for what the system rounds. */
  record Rgb(double red, double green, double blue) {}

  /** Returns a text of the Info.plist of the application, if it has it. Asks EventKit nothing. */
  Optional<String> info(String key);

  /**
   * Returns the names without which nothing else may be called, and which this system does not
   * know: those of classes, and those of the store. Asks the user nothing.
   */
  List<EventKitNames> missing();

  /**
   * Returns how many objects that were read did not know a message, by the number of its
   * {@linkplain EventKitNames row}, since the last {@link #close}: each time that one is read
   * counts. On any thread.
   */
  Map<Integer, Long> unanswered();

  /** Returns the {@code EKAuthorizationStatus}. Asks the user nothing. */
  long status(Entity entity);

  /**
   * Tells, on a thread of its own, when events have changed or the user has answered, until {@link
   * #close}. Asks the user nothing.
   */
  void watch(Runnable action);

  /** Has the system ask the user, and waits for the answer for a while. */
  void ask(Entity entity, Duration limit);

  /** Forgets what was read, and what was allowed when it was. */
  void renew();

  /** Returns the calendars that hold events, or reminders, in the order of the system. */
  List<FoundCalendar> calendars(Entity entity);

  /** Reads the events that touch a time of four years at most, one for each time they occur. */
  void read(Instant start, Instant end, Consumer<Found> consumer);

  void close();
}
