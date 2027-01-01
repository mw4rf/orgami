package orgami.app.shell;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import orgami.app.platform.NativePart;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemReminders;
import orgami.engine.preferences.Preferences;

/**
 * What {@link OtherCalendars} has to know of a source. Another source is another one of these in
 * its list, in the order in which an item that several sources have takes its calendar (DEC-053).
 *
 * @param kind which one it is
 * @param events what gives its events, if it has any
 * @param reminders what gives its reminders, if it has any. A source with both is one thing: {@code
 *     events} alone is opened, closed, asked for the calendars of both, and told from
 * @param wish what it is to read, by the preferences; nothing while it is off. Another answer opens
 *     it again
 * @param give takes the wish over, on the thread of the source, before each opening
 * @param renew is run on the thread of the source before an opening that the user, or the end of
 *     the sleep of the machine, has asked for: what is fetched from far is fetched now
 * @param leave what is to be done once, on the thread of the source, when the preferences ask for
 *     nothing of it, also if they never did; nothing for as long as it may not be done by these
 *     preferences. It is done before the source is closed
 * @param question of the system, for a source that needs the permission of the user
 * @param notice what the user is told of it
 * @param <T> what the preferences say of it
 */
record CalendarSource<T>(
    Kind kind,
    Optional<SystemCalendar> events,
    Optional<SystemReminders> reminders,
    Function<Preferences, Optional<T>> wish,
    Consumer<T> give,
    Runnable renew,
    Function<Preferences, Optional<Runnable>> leave,
    Optional<Question> question,
    SourceNotice notice) {
  /** The sources that there are. */
  enum Kind {
    SYSTEM_EVENTS("orgami-calendar"),
    SYSTEM_REMINDERS("orgami-calendar-reminders"),
    FILES("orgami-calendar-files"),
    SUBSCRIPTIONS("orgami-calendar-subscriptions");

    private final String thread;

    Kind(String thread) {
      this.thread = thread;
    }

    /** Returns the name of its thread. */
    String thread() {
      return thread;
    }
  }

  /**
   * What is special in a source that the system keeps behind a permission.
   *
   * @param part its native code, which is called only after a record on disk that it is tried
   * @param key whether the preferences have it, in a dry run too: only who turns this on in the
   *     window is asked
   */
  record Question(NativePart part, Predicate<Preferences> key) {}

  CalendarSource {
    if (events.isEmpty() && reminders.isEmpty()) {
      throw new IllegalArgumentException(kind.name());
    }
    Objects.requireNonNull(question);
    Objects.requireNonNull(notice);
  }

  /** Makes the events of the system. */
  static CalendarSource<Boolean> systemEvents(SystemCalendar calendar, SourceNotice notice) {
    return ofSystem(
        Kind.SYSTEM_EVENTS,
        Optional.of(calendar),
        Optional.empty(),
        new Question(NativePart.SYSTEM_CALENDAR, all -> all.calendar().systemEvents()),
        notice);
  }

  /** Makes the reminders of the system. */
  static CalendarSource<Boolean> systemReminders(SystemReminders reminders, SourceNotice notice) {
    return ofSystem(
        Kind.SYSTEM_REMINDERS,
        Optional.empty(),
        Optional.of(reminders),
        new Question(NativePart.SYSTEM_REMINDERS, all -> all.calendar().systemReminders()),
        notice);
  }

  /** A dry run writes nothing, and without the record of a trial the system is not called. */
  private static CalendarSource<Boolean> ofSystem(
      Kind kind,
      Optional<SystemCalendar> events,
      Optional<SystemReminders> reminders,
      Question question,
      SourceNotice notice) {
    return new CalendarSource<>(
        kind,
        events,
        reminders,
        all ->
            question.key().test(all) && !all.safety().dryRun()
                ? Optional.of(true)
                : Optional.empty(),
        _ -> {},
        () -> {},
        _ -> Optional.empty(),
        Optional.of(question),
        notice);
  }
}
