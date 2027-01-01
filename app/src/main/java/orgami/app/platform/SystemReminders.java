package orgami.app.platform;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import orgami.app.platform.SystemCalendar.State;

/**
 * The reminders of the system, which are only read (DEC-052). Nothing here can change one, nor say
 * that it is done. They are on every system those of files and of subscriptions, besides those that
 * the system itself may have.
 *
 * <p><b>Threads.</b> {@link #open}, {@link #reminders}, {@link #calendars} and {@link #close} may
 * take their time, even until the user has answered a question of the system: they are called one
 * after the other on a thread that is made for them, never on the JavaFX Application Thread. {@link
 * #setOnChange} is called once, before the others.
 *
 * <p><b>Permission.</b> Without the preference that asks for this source, nothing but {@link
 * #setOnChange} is ever called. The system may only ask the user during {@code open(true)}, which
 * is called when the user turns the preference on, or asks for it. The start of the application
 * calls {@code open(false)}. The permission is not that of the events of a {@link SystemCalendar}:
 * one may be given and the other refused.
 *
 * <p><b>Texts.</b> What the reminders say, and the names of their lists and accounts, must not be
 * in a log, a message of an exception or a file.
 */
public interface SystemReminders {
  /** The reminders of a system without any: nothing native is called. */
  SystemReminders NONE =
      new SystemReminders() {
        @Override
        public State open(boolean mayAsk) {
          return State.NOT_AVAILABLE;
        }

        @Override
        public List<SystemReminder> reminders(LocalDate doneSince) {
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
   * Returns the reminders of this system, {@link #NONE} without any; nothing is called of the
   * system yet. They share nothing with {@link SystemCalendar#current}: each is opened, closed and
   * asked on its own thread.
   */
  static SystemReminders current() {
    return SystemPresence.isSupported(System::getProperty)
        ? new MacReminders(new MacEventKit(), ZoneId::systemDefault)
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
   * Returns the reminders of all lists, in any order: all those that are not done, with a date or
   * without, and those that were done lately ({@link SystemReminder#isDoneSince}).
   *
   * @param doneSince the first day of those that are done
   * @throws IOException if they cannot be read; its message says nothing of them
   */
  List<SystemReminder> reminders(LocalDate doneSince) throws IOException;

  /**
   * Returns the lists, those without a reminder too, in the order to show them; none if they cannot
   * be read, which takes nothing from {@link #reminders}. Called once {@link #open} has answered
   * {@link State#ALLOWED}.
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
   * Sets what is told, on any thread, when reminders or lists have changed or the permission has:
   * {@link #open}, {@link #reminders} and {@link #calendars} are then called again. It may be told
   * more than once for one change, and not after {@link #close}.
   */
  void setOnChange(Runnable action);

  /** Lets go of everything: the preference is off. {@link #open} may be called again later. */
  void close();
}
