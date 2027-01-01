package orgami.app.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.engine.preferences.CalendarReminders;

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

    public static Rule of(CalendarReminders preferences) {
      return new Rule(preferences.showDone(), preferences.lateDays());
    }

    public Rule {
      if (lateDays < 0) {
        throw new IllegalArgumentException("late days: " + lateDays);
      }
    }
  }

  /**
   * What a source has for some days, asked for at once, so that what each of them shows can be
   * found on another thread. Immutable.
   */
  public static final class Known {
    /** There are none. */
    public static final Known NONE = new Known(new TreeMap<>(), LocalDate.EPOCH, Rule.DEFAULT);

    private final TreeMap<LocalDate, List<SystemReminder>> byDay;
    private final LocalDate today;
    private final Rule rule;

    private Known(TreeMap<LocalDate, List<SystemReminder>> byDay, LocalDate today, Rule rule) {
      this.byDay = byDay;
      this.today = today;
      this.rule = rule;
    }

    /**
     * Asks a source.
     *
     * @param last included
     */
    public static Known of(
        EventSource source, LocalDate first, LocalDate last, LocalDate today, Rule rule) {
      boolean hasToday = !today.isBefore(first) && !today.isAfter(last);
      LocalDate earliest = today.minusDays(rule.lateDays());
      return new Known(
          source.reminders(hasToday && earliest.isBefore(first) ? earliest : first, last).stream()
              .filter(reminder -> reminder.due().isPresent())
              .collect(
                  Collectors.groupingBy(
                      reminder -> reminder.due().orElseThrow(), TreeMap::new, Collectors.toList())),
          today,
          rule);
    }

    public boolean isEmpty() {
      return byDay.isEmpty();
    }

    /** Returns those that one of the days shows, as {@link DayReminders#of}. */
    public List<SystemReminder> on(LocalDate day) {
      return DayReminders.of(source(), day, today, rule);
    }

    /**
     * Returns those that are due on some days, each day after the other, without those that {@link
     * #late} has for these days: where no title says the day, one is shown once.
     *
     * @param to included
     */
    public List<SystemReminder> due(LocalDate from, LocalDate to) {
      List<SystemReminder> late = late(from, to);
      return byDay.subMap(from, true, to, true).keySet().stream()
          .flatMap(day -> DayReminders.due(source(), day, rule).stream())
          .filter(reminder -> !late.contains(reminder))
          .toList();
    }

    /** Returns those that are late today; none if today is not one of the days. */
    public List<SystemReminder> late(LocalDate from, LocalDate to) {
      return today.isBefore(from) || today.isAfter(to)
          ? List.of()
          : DayReminders.late(source(), today, today, rule);
    }

    private EventSource source() {
      return new EventSource() {
        @Override
        public List<SystemEvent> between(LocalDate from, LocalDate to) {
          return List.of();
        }

        @Override
        public List<SystemReminder> reminders(LocalDate from, LocalDate to) {
          return to.isBefore(from)
              ? List.of()
              : byDay.subMap(from, true, to, true).values().stream().flatMap(List::stream).toList();
        }
      };
    }

    /** Says nothing of its content: a log or a report may hold this. */
    @Override
    public String toString() {
      return "Known[]";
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
