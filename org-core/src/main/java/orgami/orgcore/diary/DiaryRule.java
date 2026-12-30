package orgami.orgcore.diary;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/** The days of an expression, and what Emacs shows on each of them. A pure function of the day. */
public final class DiaryRule {
  /** What is done with the text that follows the expression. */
  private enum Reading {
    AS_IS,
    /** It is a pattern of {@code format}, for a number and its ordinal suffix. */
    PATTERN,
    /** It is cut at each semicolon that a space follows. */
    IN_PARTS
  }

  private static final String PART_END = "; ";

  /** Emacs has no year zero, and a date of Org has four digits. */
  private static final int LAST_YEAR = 9999;

  /**
   * How many years in which the entry may be are looked at. Its days come back every year, or every
   * eight years at worst for 29 February.
   */
  private static final int MOST_YEARS = 12;

  private final DiaryRules.Days days;
  private final Reading reading;
  private final String text;

  private DiaryRule(DiaryRules.Days days, Reading reading, String text) {
    this.days = days;
    this.reading = reading;
    this.text = text;
  }

  static Optional<DiaryRule> of(DiaryForm form, DiaryRules.Days days, String text) {
    Reading reading =
        switch (form) {
          case ORG_ANNIVERSARY, DIARY_ANNIVERSARY, DIARY_CYCLIC -> Reading.PATTERN;
          case ORG_CLASS -> Reading.IN_PARTS;
          case DIARY_FLOAT, DIARY_BLOCK, DIARY_DATE -> Reading.AS_IS;
        };
    return reading == Reading.PATTERN && filled(text, 0).isEmpty()
        ? Optional.empty()
        : Optional.of(new DiaryRule(days, reading, text));
  }

  /**
   * Returns the texts of the entry on a day, one for each line of the agenda, some of them possibly
   * empty; none if the day does not have the entry, or is not in the years 1 to 9999.
   */
  public List<String> on(LocalDate day) {
    OptionalLong number =
        day.getYear() > 0 && day.getYear() <= LAST_YEAR ? days.on(day) : OptionalLong.empty();
    if (number.isEmpty()) {
      return List.of();
    }
    return switch (reading) {
      case AS_IS -> List.of(text);
      case PATTERN -> List.of(filled(text, number.getAsLong()).orElseThrow());
      case IN_PARTS -> List.of(text.split(PART_END, -1));
    };
  }

  /** Returns the first day that has the entry, from a day on; it is quick, however far that is. */
  public Optional<LocalDate> next(LocalDate from) {
    int looked = 0;
    for (int year = Math.max(1, from.getYear()); year <= LAST_YEAR && looked < MOST_YEARS; year++) {
      if (days.mayBeIn(year)) {
        looked++;
        LocalDate day = year == from.getYear() ? from : LocalDate.of(year, 1, 1);
        for (; day.getYear() == year; day = day.plusDays(1)) {
          if (days.on(day).isPresent()) {
            return Optional.of(day);
          }
        }
      }
    }
    return Optional.empty();
  }

  /** Returns the last day that has the entry, up to a day that counts. */
  public Optional<LocalDate> previous(LocalDate to) {
    int looked = 0;
    for (int year = Math.min(LAST_YEAR, to.getYear()); year > 0 && looked < MOST_YEARS; year--) {
      if (days.mayBeIn(year)) {
        looked++;
        LocalDate day = year == to.getYear() ? to : LocalDate.of(year, 12, 31);
        for (; day.getYear() == year; day = day.minusDays(1)) {
          if (days.on(day).isPresent()) {
            return Optional.of(day);
          }
        }
      }
    }
    return Optional.empty();
  }

  /** Returns the texts of {@link #on} if they are the same on each day that has the entry. */
  public Optional<List<String>> texts() {
    return switch (reading) {
      case AS_IS -> Optional.of(List.of(text));
      case PATTERN -> {
        String one = filled(text, 1).orElseThrow();
        yield one.equals(filled(text, 2).orElseThrow())
            ? Optional.of(List.of(one))
            : Optional.empty();
      }
      case IN_PARTS -> Optional.of(List.of(text.split(PART_END, -1)));
    };
  }

  /**
   * Fills a pattern as {@code format} does. Its first directive, {@code %d} or {@code %s}, is the
   * number, its second one the suffix, which only {@code %s} takes; there is no third one. Nothing
   * for any other directive: Emacs refuses most of them, and then shows nothing.
   */
  private static Optional<String> filled(String pattern, long number) {
    StringBuilder filled = new StringBuilder();
    int given = 0;
    for (int at = 0; at < pattern.length(); at++) {
      char c = pattern.charAt(at);
      if (c != '%') {
        filled.append(c);
        continue;
      }
      at++;
      char directive = at < pattern.length() ? pattern.charAt(at) : 0;
      if (directive == '%') {
        filled.append('%');
      } else if (given == 0 && (directive == 'd' || directive == 's')) {
        filled.append(number);
        given++;
      } else if (given == 1 && directive == 's') {
        filled.append(suffix(number));
        given++;
      } else {
        return Optional.empty();
      }
    }
    return Optional.of(filled.toString());
  }

  /** {@code diary-ordinal-suffix}. */
  private static String suffix(long number) {
    long tens = number % 100;
    if (tens >= 11 && tens <= 13) {
      return "th";
    }
    return switch ((int) (number % 10)) {
      case 1 -> "st";
      case 2 -> "nd";
      case 3 -> "rd";
      default -> "th";
    };
  }

  /** Says nothing of the text. */
  @Override
  public String toString() {
    return "DiaryRule[" + reading + "]";
  }
}
