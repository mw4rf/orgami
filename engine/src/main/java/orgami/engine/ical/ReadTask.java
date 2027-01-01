package orgami.engine.ical;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

/**
 * A task of a calendar that is read (a {@code VTODO} of RFC 5545), in the time zone of the user:
 * what the window calls a reminder of the system. One that repeats is there once, at the date it
 * states.
 *
 * @param uid the identity that its program gives it; may be empty, and is for no eyes
 * @param title on one line; may be empty
 * @param due the day it is due, or else the day it starts; nothing if it says neither, or if what
 *     it says cannot be read
 * @param time when it is due on that day; always nothing without a day
 * @param doneOn nothing if it is not done, or if the day is not known
 * @param notes never empty if there are any; the lines are separated by {@code \n}
 * @param address as written, not checked to be one: nothing may open it without a look at it
 */
public record ReadTask(
    String uid,
    String title,
    Optional<LocalDate> due,
    Optional<LocalTime> time,
    boolean done,
    Optional<LocalDate> doneOn,
    Priority priority,
    Optional<String> notes,
    Optional<String> address) {
  /** How much it matters: the numbers of RFC 5545 §3.8.1.9, in the three steps it names. */
  public enum Priority {
    /** It says none, or nothing that is a priority. */
    NONE,
    /** From 1 to 4. */
    HIGH,
    /** 5. */
    MEDIUM,
    /** From 6 to 9. */
    LOW;

    static Priority of(String written) {
      if (!written.matches("[1-9]")) {
        return NONE;
      }
      int number = Integer.parseInt(written);
      return number < 5 ? HIGH : number == 5 ? MEDIUM : LOW;
    }
  }

  /**
   * @throws IllegalArgumentException if there is a time without a day, or a day on which it was
   *     done and it is not
   */
  public ReadTask {
    if (time.isPresent() && due.isEmpty() || doneOn.isPresent() && !done) {
      throw new IllegalArgumentException("a time without a day, or done on a day and not done");
    }
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ReadTask[done=" + done + "]";
  }
}
