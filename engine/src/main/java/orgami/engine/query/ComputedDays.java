package orgami.engine.query;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import orgami.engine.agenda.ComputedDate;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.diary.DateOrder;
import orgami.orgcore.diary.DiaryRule;

/**
 * Finds the days that the expressions of the diary stand for. They are never listed one by one: a
 * question about them looks for the next one or the one before.
 *
 * @param today the day from which the next one is looked for
 * @param order of the dates in the expressions
 */
public record ComputedDays(LocalDate today, DateOrder order) {
  /** Takes the order of the dates from the preferences. */
  public static ComputedDays of(Preferences preferences, LocalDate today) {
    return new ComputedDays(today, preferences.agenda().diaryDateStyle().order());
  }

  /** Returns whether one of the days of a date is among some days. */
  boolean isIn(ComputedDate date, Days days) {
    Optional<DiaryRule> rule = date.rule(order);
    if (rule.isEmpty()) {
      return false;
    }
    return days.first().equals(LocalDate.MIN)
        ? rule.get().previous(days.last()).isPresent()
        : rule.get().next(days.first()).filter(day -> !day.isAfter(days.last())).isPresent();
  }

  /**
   * Returns the day under which an entry with these dates is listed where it has one place only:
   * the next one from today, today included; if all of them are past, the last one.
   */
  public Optional<LocalDate> nearest(List<ComputedDate> dates) {
    Optional<LocalDate> next = first(dates, rule -> rule.next(today), Comparator.naturalOrder());
    return next.isPresent()
        ? next
        : first(dates, rule -> rule.previous(today), Comparator.reverseOrder());
  }

  private Optional<LocalDate> first(
      List<ComputedDate> dates,
      Function<DiaryRule, Optional<LocalDate>> day,
      Comparator<LocalDate> before) {
    return dates.stream().flatMap(date -> date.rule(order).flatMap(day).stream()).min(before);
  }
}
