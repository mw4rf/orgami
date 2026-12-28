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
 */
public record LogPreferences(
    LogMode done,
    Optional<String> intoDrawer,
    LogMode reschedule,
    LogMode redeadline,
    LogMode repeat,
    boolean statesOrderReversed,
    ClockDrawer clockIntoDrawer) {
  public static final LogPreferences DEFAULTS =
      new LogPreferences(
          LogMode.NONE,
          Optional.empty(),
          LogMode.NONE,
          LogMode.NONE,
          LogMode.TIME,
          true,
          new ClockDrawer.SameAsLog());

  /** Where clock lines are written. */
  public sealed interface ClockDrawer {
    /** In the drawer of {@link LogPreferences#intoDrawer}, or {@code LOGBOOK} without one. */
    record SameAsLog() implements ClockDrawer {}

    /** In the body of the entry. */
    record Body() implements ClockDrawer {}

    /** In a drawer of its own. */
    record Named(String drawer) implements ClockDrawer {}
  }
}
