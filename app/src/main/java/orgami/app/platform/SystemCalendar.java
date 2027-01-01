package orgami.app.platform;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * The calendar of the system, which is only read (DEC-040). Nothing here can change it. The one
 * that is there on every system is that of files, {@link FileCalendar} (DEC-041).
 *
 * <p><b>Threads.</b> {@link #open}, {@link #events}, {@link #calendars} and {@link #close} may take
 * their time, even until the user has answered a question of the system: they are called one after
 * the other on a thread that is made for them, never on the JavaFX Application Thread. {@link
 * #setOnChange} is called once, before the others.
 *
 * <p><b>Permission.</b> Without the preference {@code calendar.system_events}, nothing but {@link
 * #setOnChange} is ever called. The system may only ask the user during {@code open(true)}, which
 * is called when the user turns the preference on, or asks for it. The start of the application
 * calls {@code open(false)}.
 *
 * <p><b>Texts.</b> What the events say, and the names of calendars and accounts, must not be in a
 * log, a message of an exception or a file.
 */
public interface SystemCalendar {
  /** Whether there are events to be had. */
  enum State {
    /** The preference is off, or there is no answer yet. Never the answer of {@link #open}. */
    OFF,
    /** The user was never asked. */
    NOT_ASKED,
    /** {@link SystemCalendar#events} can be called. */
    ALLOWED,
    /** The user, or whoever manages the machine, does not allow it. */
    REFUSED,
    /** This system, or this version of orgami, has no such calendar. */
    NOT_AVAILABLE,
    /** Something went wrong. */
    FAILED,
    /**
     * It ended the application the last time and is left alone ({@link NativeTrials}). Never the
     * answer of {@link #open}.
     */
    ENDED_THE_APPLICATION
  }

  /** The calendar of a system without one: nothing native is called. */
  SystemCalendar NONE =
      new SystemCalendar() {
        @Override
        public State open(boolean mayAsk) {
          return State.NOT_AVAILABLE;
        }

        @Override
        public List<SystemEvent> events(LocalDate first, LocalDate last) {
          return List.of();
        }

        @Override
        public List<CalendarInfo> calendars() {
          return List.of();
        }

        @Override
        public void setOnChange(Runnable action) {}

        @Override
        public void close() {}
      };

  /**
   * Returns the calendar of this system, {@link #NONE} without one; nothing is called of the system
   * yet.
   */
  static SystemCalendar current() {
    return SystemPresence.isSupported(System::getProperty)
        ? new MacCalendar(new MacEventKit(), ZoneId::systemDefault)
        : NONE;
  }

  /**
   * Gets ready to read, and says whether it is possible. It is called again to ask for the state,
   * as after a change: what is open already stays so.
   *
   * @param mayAsk whether the system may ask the user for the permission now, if it never did; else
   *     the answer is then {@link State#NOT_ASKED}
   */
  State open(boolean mayAsk);

  /**
   * Returns the events that touch some days, of all calendars, in any order. Several years may be
   * asked for at once.
   *
   * @param last included
   * @throws IOException if they cannot be read; its message says nothing of them
   */
  List<SystemEvent> events(LocalDate first, LocalDate last) throws IOException;

  /**
   * Returns the calendars of the events, those without an event too, in the order to show them;
   * none if they cannot be read, which takes nothing from {@link #events}. Called once {@link
   * #open} has answered {@link State#ALLOWED}.
   */
  List<CalendarInfo> calendars();

  /**
   * Returns the number of the name of the system that is missing, when that is why {@link #open}
   * answered {@link State#NOT_AVAILABLE}; else nothing. On any thread.
   */
  default OptionalInt missingName() {
    return OptionalInt.empty();
  }

  /**
   * Returns how many objects that were read did not know a name of the system, by its number, in
   * the order of the numbers, since this was opened: each time that one is read counts. What they
   * did not say is missing in what was read. On any thread.
   */
  default Map<Integer, Long> unansweredNames() {
    return Map.of();
  }

  /**
   * Returns how often {@link #calendars} had none to give because they could not be read, since
   * this was made: with it, a failure is told from a system without any. On any thread.
   */
  default long failedCalendarReadings() {
    return 0;
  }

  /**
   * Sets what is told, on any thread, when events or calendars have changed or the permission has:
   * {@link #open}, {@link #events} and {@link #calendars} are then called again. It may be told
   * more than once for one change, and not after {@link #close}.
   */
  void setOnChange(Runnable action);

  /** Lets go of everything: the preference is off. {@link #open} may be called again later. */
  void close();
}
