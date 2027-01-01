package orgami.app.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import orgami.app.platform.SystemReminder;

/**
 * The reminders of the system that a day shows, in the order to show them (DEC-052): those that are
 * due that day, then, on today only, those of earlier days that are not done. Every page that shows
 * a day asks here, so that all of them show the same ones.
 */
public final class DayReminders {
  /**
   * What the preferences say of them ({@code calendar.reminders}).
   *
   * @param showDone whether those that are done are shown on the day they were due
   * @param lateDays how many days one that is not done stays on today; 0 for never
   */
  public record Rule(boolean showDone, int lateDays) {
    /** That of preferences that say nothing. */
    public static final Rule DEFAULT = new Rule(false, 30);

    public Rule {
      if (lateDays < 0) {
        throw new IllegalArgumentException("late days: " + lateDays);
      }
    }
  }

  private static final Comparator<SystemReminder> BY_TIME =
      Comparator.comparing(
          (SystemReminder reminder) -> reminder.time().orElse(LocalTime.MAX),
          Comparator.naturalOrder());

  private DayReminders() {}

  /**
   * Returns those that a day shows: the ones due that day, with a time first and in the order of
   * their times, then, if the day is today, the late ones.
   */
  public static List<SystemReminder> of(
      EventSource source, LocalDate day, LocalDate today, Rule rule) {
    return Stream.concat(due(source, day, rule).stream(), late(source, day, today, rule).stream())
        .toList();
  }

  /** Returns those that are due on a day, with a time first and in the order of their times. */
  public static List<SystemReminder> due(EventSource source, LocalDate day, Rule rule) {
    return source.reminders(day, day).stream()
        .filter(reminder -> reminder.isOn(day) && (rule.showDone() || !reminder.done()))
        .sorted(BY_TIME)
        .toList();
  }

  /**
   * Returns those that are late on a day: none unless the day is today; else those that are not
   * done and were due in the days before that the rule counts, the last due first.
   */
  public static List<SystemReminder> late(
      EventSource source, LocalDate day, LocalDate today, Rule rule) {
    if (!day.equals(today) || rule.lateDays() == 0) {
      return List.of();
    }
    LocalDate first = today.minusDays(rule.lateDays());
    return source.reminders(first, today.minusDays(1)).stream()
        .filter(reminder -> reminder.isLateOn(today))
        .sorted(
            Comparator.comparing(
                    (SystemReminder reminder) -> reminder.due().orElseThrow(),
                    Comparator.reverseOrder())
                .thenComparing(BY_TIME))
        .toList();
  }
}
