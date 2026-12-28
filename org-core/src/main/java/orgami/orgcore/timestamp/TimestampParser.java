package orgami.orgcore.timestamp;

import java.util.Optional;

/**
 * Recognises a timestamp at a place in a text.
 *
 * <p>As in Emacs, a date is enough: between it and the first {@code >} or {@code ]}, the day name,
 * the time and the cookies are taken wherever they are, and the rest is ignored but kept in {@link
 * DateStamp#rest}. The closing bracket need not match the opening one.
 *
 * <p>One restriction keeps the search for timestamps in a text linear: a timestamp does not contain
 * the start of another one.
 */
public final class TimestampParser {
  private static final String DIARY_START = "<%%";

  /** Length of {@code <2026-12-02}. */
  private static final int DATE_LENGTH = 11;

  private TimestampParser() {}

  /**
   * A timestamp found in a text.
   *
   * @param end offset after its last character
   */
  public record Found(OrgTimestamp timestamp, int end) {}

  /**
   * Returns the timestamp that starts exactly at an offset and ends, on the same line, at {@code
   * limit} or before. Two dates joined by {@code --} are one range.
   */
  public static Optional<Found> parseAt(String text, int offset, int limit) {
    if (offset >= limit) {
      return Optional.empty();
    }
    if (text.startsWith(DIARY_START, offset)) {
      return diary(text, offset, limit);
    }
    int end = stampEnd(text, offset, limit);
    if (end < 0) {
      return Optional.empty();
    }
    DateStamp first = stamp(text, offset, end);
    int second = end + 2;
    if (second < limit && text.startsWith("--", end)) {
      int secondEnd = stampEnd(text, second, limit);
      if (secondEnd >= 0) {
        DateRange range = new DateRange(first, stamp(text, second, secondEnd));
        return Optional.of(new Found(range, secondEnd));
      }
    }
    return Optional.of(new Found(first, end));
  }

  private static Optional<Found> diary(String text, int offset, int limit) {
    int start = offset + DIARY_START.length();
    int close = start;
    while (close < limit && text.charAt(close) != '>') {
      if (text.charAt(close) == '\n' || text.startsWith(DIARY_START, close)) {
        return Optional.empty();
      }
      close++;
    }
    if (close >= limit) {
      return Optional.empty();
    }
    String content = text.substring(start, close);
    return isDiaryText(content)
        ? Optional.of(new Found(new DiarySexp(content), close + 1))
        : Optional.empty();
  }

  /** An expression in parentheses that is not empty, and anything after it. */
  static boolean isDiaryText(String text) {
    return text.startsWith("(")
        && text.lastIndexOf(')') >= 2
        && text.indexOf('>') < 0
        && text.indexOf('\n') < 0
        && !text.contains(DIARY_START);
  }

  /** Returns the end of the date stamp at an offset, or -1 if there is none. */
  private static int stampEnd(String text, int offset, int limit) {
    int dateEnd = offset + DATE_LENGTH;
    if (dateEnd >= limit
        || !isOpening(text.charAt(offset))
        || Digits.count(text, offset + 1, offset + 5) != 4
        || text.charAt(offset + 5) != '-'
        || Digits.count(text, offset + 6, offset + 8) != 2
        || text.charAt(offset + 8) != '-'
        || Digits.count(text, offset + 9, dateEnd) != 2) {
      return -1;
    }
    if (isClosing(text.charAt(dateEnd))) {
      return dateEnd + 1;
    }
    if (text.charAt(dateEnd) != ' ') {
      return -1;
    }
    int close = contentEnd(text, dateEnd, limit);
    return close < limit && isClosing(text.charAt(close)) ? close + 1 : -1;
  }

  /** Returns the offset of the first character that cannot be inside a date stamp. */
  private static int contentEnd(String text, int start, int limit) {
    int at = start;
    while (at < limit) {
      char c = text.charAt(at);
      boolean startsAnother = isOpening(c) && at + 1 < limit && Digits.isDigit(text.charAt(at + 1));
      if (isClosing(c) || c == '\n' || startsAnother) {
        break;
      }
      at++;
    }
    return at;
  }

  static boolean fitsInBrackets(String text) {
    return contentEnd(text, 0, text.length()) == text.length();
  }

  private static boolean isOpening(char c) {
    return c == '<' || c == '[';
  }

  private static boolean isClosing(char c) {
    return c == '>' || c == ']';
  }

  private static DateStamp stamp(String text, int offset, int end) {
    int dateEnd = offset + DATE_LENGTH;
    OrgDate date =
        new OrgDate(
            Digits.value(text, offset + 1, offset + 5),
            Digits.value(text, offset + 6, offset + 8),
            Digits.value(text, offset + 9, dateEnd));
    // Without the closing bracket.
    return new Content(text.substring(dateEnd, end - 1)).read(text.charAt(offset) == '<', date);
  }

  /** Any character but blanks, line ends, digits, {@code +}, {@code -}, {@code ]}, {@code >}. */
  private static boolean isDayNameCharacter(char c) {
    return switch (c) {
      case ' ', '\t', '\r', '\n', '+', '-', ']', '>' -> false;
      default -> !Digits.isDigit(c);
    };
  }

  static boolean isDayName(String text) {
    return !text.isEmpty() && dayNameEnd(text, 0) == text.length() && fitsInBrackets(text);
  }

  /** The dot of {@code .+1w} is not part of the name before it. */
  private static int dayNameEnd(String text, int start) {
    int at = start;
    while (at < text.length()
        && isDayNameCharacter(text.charAt(at))
        && !text.startsWith(".+", at)) {
      at++;
    }
    return at;
  }

  /** Reads what follows the date. Each part is taken once; a second one goes to the rest. */
  private static final class Content {
    private final String text;
    private int at;

    private Optional<String> dayName = Optional.empty();
    private Optional<ClockTime> start = Optional.empty();
    private Optional<ClockTime> stop = Optional.empty();
    private Optional<Repeater> repeater = Optional.empty();
    private Optional<Delay> delay = Optional.empty();

    private Content(String text) {
      this.text = text;
    }

    private DateStamp read(boolean active, OrgDate date) {
      StringBuilder rest = new StringBuilder();
      while (at < text.length()) {
        if (isBlank(text.charAt(at))) {
          at++;
        } else if (!readRepeater() && !readDelay() && !readTimes() && !readDayName()) {
          if (!rest.isEmpty()) {
            rest.append(' ');
          }
          while (at < text.length() && !isBlank(text.charAt(at))) {
            rest.append(text.charAt(at++));
          }
        }
      }
      return new DateStamp(active, date, dayName, start, stop, repeater, delay, rest.toString());
    }

    private static boolean isBlank(char c) {
      return c == ' ' || c == '\t';
    }

    private boolean readRepeater() {
      Repeater.Kind kind;
      if (text.startsWith("++", at)) {
        kind = Repeater.Kind.CATCH_UP;
      } else if (text.startsWith(".+", at)) {
        kind = Repeater.Kind.RESTART;
      } else if (text.startsWith("+", at)) {
        kind = Repeater.Kind.CUMULATE;
      } else {
        return false;
      }
      int intervalStart = at + kind.mark().length();
      int intervalEnd = intervalEnd(intervalStart);
      if (repeater.isPresent() || intervalEnd < 0) {
        return false;
      }
      at = intervalEnd;
      Optional<Interval> limit = Optional.empty();
      if (text.startsWith("/", at)) {
        int limitEnd = intervalEnd(at + 1);
        if (limitEnd >= 0) {
          limit = Optional.of(interval(at + 1, limitEnd));
          at = limitEnd;
        }
      }
      repeater = Optional.of(new Repeater(kind, interval(intervalStart, intervalEnd), limit));
      return true;
    }

    private boolean readDelay() {
      if (delay.isPresent() || !text.startsWith("-", at)) {
        return false;
      }
      boolean firstOnly = text.startsWith("--", at);
      int intervalStart = at + (firstOnly ? 2 : 1);
      int intervalEnd = intervalEnd(intervalStart);
      if (intervalEnd < 0) {
        return false;
      }
      delay = Optional.of(new Delay(firstOnly, interval(intervalStart, intervalEnd)));
      at = intervalEnd;
      return true;
    }

    private boolean readTimes() {
      int startEnd = timeEnd(at);
      if (start.isPresent() || startEnd < 0) {
        return false;
      }
      start = Optional.of(time(at, startEnd));
      at = startEnd;
      if (text.startsWith("-", at)) {
        int stopEnd = timeEnd(at + 1);
        if (stopEnd >= 0) {
          stop = Optional.of(time(at + 1, stopEnd));
          at = stopEnd;
        }
      }
      return true;
    }

    private boolean readDayName() {
      int nameEnd = dayNameEnd(text, at);
      if (dayName.isPresent() || nameEnd == at) {
        return false;
      }
      dayName = Optional.of(text.substring(at, nameEnd));
      at = nameEnd;
      return true;
    }

    /** Returns the end of an interval such as {@code 3d}, or -1. */
    private int intervalEnd(int from) {
      int digits = Digits.count(text, from, text.length());
      int unit = from + digits;
      boolean interval =
          digits > 0
              && digits <= Digits.MAX_RUN
              && unit < text.length()
              && unit(text.charAt(unit)).isPresent();
      return interval ? unit + 1 : -1;
    }

    private Interval interval(int from, int to) {
      return new Interval(
          Digits.value(text, from, to - 1), unit(text.charAt(to - 1)).orElseThrow());
    }

    private static Optional<Interval.Unit> unit(char letter) {
      for (Interval.Unit unit : Interval.Unit.values()) {
        if (unit.letter() == letter) {
          return Optional.of(unit);
        }
      }
      return Optional.empty();
    }

    /** Returns the end of a time such as {@code 9:05}, or -1. */
    private int timeEnd(int from) {
      int hours = Digits.count(text, from, text.length());
      int colon = from + hours;
      boolean time =
          hours >= 1
              && hours <= 2
              && text.startsWith(":", colon)
              && Digits.count(text, colon + 1, text.length()) == 2;
      return time ? colon + 3 : -1;
    }

    private ClockTime time(int from, int to) {
      return new ClockTime(Digits.value(text, from, to - 3), Digits.value(text, to - 2, to));
    }
  }
}
