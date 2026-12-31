package orgami.engine.preferences;

import java.util.Optional;

/**
 * Section {@code log}: what Org writes about changes of an entry.
 *
 * @param done on completion
 * @param intoDrawer the drawer that receives state changes and notes; empty for the body
 * @param reschedule on a change of the scheduled date
 * @param redeadline on a change of the deadline
 * @param repeat on completion of a repeating task
 * @param statesOrderReversed whether the latest state change comes first
 * @param clockIntoDrawer where clock lines go
 * @param refile as {@code org-log-refile}: on a move under another heading. The {@code #+STARTUP:}
 *     line of a file may say otherwise when it is changed, which the settings of the file do not
 *     tell; so it is for {@code clockOutNote}.
 * @param clockOutNote as {@code org-log-note-clock-out}: whether a clock that stops wants a note
 * @param doneWithTime as {@code org-log-done-with-time}: whether {@code CLOSED} has the time of day
 * @param keepClosed as {@code org-closed-keep-when-no-todo}: whether {@code CLOSED} stays when the
 *     keyword of an entry is removed
 */
public record LogPreferences(
    LogMode done,
    Optional<String> intoDrawer,
    LogMode reschedule,
    LogMode redeadline,
    LogMode repeat,
    boolean statesOrderReversed,
    ClockDrawer clockIntoDrawer,
    LogMode refile,
    boolean clockOutNote,
    boolean doneWithTime,
    boolean keepClosed) {
  public static final LogPreferences DEFAULTS =
      new LogPreferences(
          LogMode.NONE,
          Optional.empty(),
          LogMode.NONE,
          LogMode.NONE,
          LogMode.TIME,
          true,
          new ClockDrawer.SameAsLog(),
          LogMode.NONE,
          false,
          true,
          false);

  /** Where clock lines are written. */
  public sealed interface ClockDrawer {
    /** In the drawer of {@link LogPreferences#intoDrawer}, or {@code LOGBOOK} without one. */
    record SameAsLog() implements ClockDrawer {}

    /** In the body of the entry. */
    record Body() implements ClockDrawer {}

    /** In a drawer of its own. */
    record Named(String drawer) implements ClockDrawer {}

    /**
     * As {@link SameAsLog}, but an entry without that drawer gets it only with so many clock lines;
     * those before are in its body.
     *
     * @param lines at least 1
     */
    record FromLine(int lines) implements ClockDrawer {}
  }
}
