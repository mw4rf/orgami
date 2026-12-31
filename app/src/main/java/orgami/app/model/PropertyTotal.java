package orgami.app.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.engine.journal.DayProperties;
import orgami.engine.preferences.Preferences;
import orgami.engine.report.DurationStyle;
import orgami.engine.report.Total;

/**
 * What a property of the days of a period comes to, in words. Immutable.
 *
 * @param name what the property is called
 * @param total the sum of its numbers or durations; nothing for another type or without a value
 * @param mean over the days that have a value; there if the sum is
 * @param days on how many days it has a value
 * @param leftOut what the figures leave out; empty for nothing
 */
public record PropertyTotal(
    String name, Optional<String> total, Optional<String> mean, String days, String leftOut) {
  /** Returns them in the order of the table; none without a property. */
  public static List<PropertyTotal> of(
      DayProperties.Table table, Preferences preferences, Messages messages, LocalDate today) {
    PropertyWords words =
        new PropertyWords(messages, new DateWords(messages, today), DurationStyle.of(preferences));
    List<PropertyTotal> all = new ArrayList<>();
    for (int i = 0; i < table.columns().size(); i++) {
      int column = i;
      Optional<DayProperties.Sum> sum = table.sums().get(i);
      Optional<Total> total = sum.map(DayProperties.Sum::total).filter(one -> one.values() > 0);
      int invalid = sum.map(DayProperties.Sum::invalid).orElse(0);
      long days =
          table.days().stream().filter(day -> day.cells().get(column).value().isPresent()).count();
      all.add(
          new PropertyTotal(
              table.columns().get(i).label(),
              total.map(words::text),
              total.flatMap(words::mean),
              messages.count("journal.period.days", days),
              invalid == 0 ? "" : messages.count("list.total.invalid", invalid)));
    }
    return all;
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PropertyTotal";
  }
}
