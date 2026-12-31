package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The full names of the days of the week and of the months in one language, for the words {@code
 * {EEEE}} and {@code {MMMM}} of {@link Placeholders}. They are given by whoever knows the language:
 * the runtime image has those of English only (plan/CONFIG.md §14).
 *
 * @param days seven, from Monday on
 * @param months twelve
 */
public record DateNames(List<String> days, List<String> months) {
  public static final DateNames ENGLISH =
      new DateNames(
          Stream.of(DayOfWeek.values())
              .map(day -> day.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
              .toList(),
          Stream.of(Month.values())
              .map(month -> month.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
              .toList());

  public DateNames {
    days = List.copyOf(days);
    months = List.copyOf(months);
    if (days.size() != 7 || months.size() != 12) {
      throw new IllegalArgumentException("not the names of a week and of a year");
    }
  }

  String of(DayOfWeek day) {
    return days.get(day.getValue() - 1);
  }

  String of(Month month) {
    return months.get(month.getValue() - 1);
  }
}
