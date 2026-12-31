package orgami.engine.preferences;

import java.util.Optional;

/**
 * Section {@code clock}: what starting and stopping a clock does. Where its lines are written is in
 * {@link LogPreferences}.
 *
 * @param whenAnotherRuns what becomes of a clock that runs when another one is started
 * @param removeZero as {@code org-clock-out-remove-zero-time-clocks}: whether the line of a clock
 *     that ends at 0:00 goes away
 * @param roundingMinutes as {@code org-clock-rounding-minutes}: the times of a clock are multiples
 *     of so many minutes; 0 for the time as it is
 * @param outWhenDone as {@code org-clock-out-when-done}: whether an entry that is done stops its
 *     clock
 * @param inState as {@code org-clock-in-switch-to-state}: the state that an entry gets when its
 *     clock starts
 * @param outState as {@code org-clock-out-switch-to-state}: the state that it gets when its clock
 *     is stopped, but not when it is because the entry is done
 * @param atQuit as {@code org-clock-ask-before-exiting}: what becomes of a clock that runs when
 *     orgami quits
 */
public record ClockPreferences(
    WhenAnotherRuns whenAnotherRuns,
    boolean removeZero,
    int roundingMinutes,
    boolean outWhenDone,
    Optional<String> inState,
    Optional<String> outState,
    AtQuit atQuit) {
  public static final ClockPreferences DEFAULTS =
      new ClockPreferences(
          WhenAnotherRuns.ASK, false, 0, true, Optional.empty(), Optional.empty(), AtQuit.KEEP);

  /** What becomes of the clock that runs. */
  public enum WhenAnotherRuns implements PreferenceWord {
    /** The user says it each time. */
    ASK("ask"),
    /** It stops now, and its time is kept. */
    STOP("stop"),
    /** Its line goes away. */
    DISCARD("discard");

    private final String word;

    WhenAnotherRuns(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What becomes of a clock that runs when orgami quits. */
  public enum AtQuit implements PreferenceWord {
    /** It goes on, in the file. */
    KEEP("keep"),
    /** The user says it each time. */
    ASK("ask");

    private final String word;

    AtQuit(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
