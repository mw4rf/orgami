package orgami.orgcore.timestamp;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Optional;

/**
 * A date as a timestamp writes it. Org reads any digits, so the date may not exist in the calendar:
 * {@code 2026-02-30} is one.
 */
public record OrgDate(int year, int month, int day) {
  /**
   * @throws IllegalArgumentException if a part does not fit in its digits
   */
  public OrgDate {
    if (year < 0 || year > 9999 || month < 0 || month > 99 || day < 0 || day > 99) {
      throw new IllegalArgumentException("a date has four, two and two digits");
    }
  }

  public static OrgDate of(LocalDate date) {
    return new OrgDate(date.getYear(), date.getMonthValue(), date.getDayOfMonth());
  }

  /** Returns the date, or nothing if it is not in the calendar. */
  public Optional<LocalDate> toLocalDate() {
    try {
      return Optional.of(LocalDate.of(year, month, day));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  void appendTo(StringBuilder out) {
    out.repeat('0', 4 - Integer.toString(year).length()).append(year).append('-');
    Digits.appendTwo(out, month);
    out.append('-');
    Digits.appendTwo(out, day);
  }
}
