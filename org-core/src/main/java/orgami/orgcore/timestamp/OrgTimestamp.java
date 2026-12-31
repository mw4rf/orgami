package orgami.orgcore.timestamp;

import java.time.LocalDate;
import java.util.Optional;

/**
 * The value of a timestamp (plan/ORG-FORMAT.md §4). It has no position and no time zone.
 *
 * <p>A value does not remember how it was spelled: {@code 9:05} and {@code 09:05}, several spaces
 * or one, are the same value. {@link #format} writes the usual spelling, the one of Emacs. To
 * rewrite a timestamp of a file use {@link #formatOver}, which leaves an unchanged one as it is.
 */
public sealed interface OrgTimestamp permits DateStamp, DateRange, DiarySexp {
  /** Returns whether it is written with angle brackets, which puts it in the agenda. */
  boolean active();

  /**
   * Returns the day of a timestamp, the first one of a range; nothing for a diary expression and
   * for a date that is not in the calendar.
   */
  default Optional<LocalDate> firstDay() {
    return switch (this) {
      case DateStamp stamp -> stamp.date().toLocalDate();
      case DateRange range -> range.start().date().toLocalDate();
      case DiarySexp _ -> Optional.empty();
    };
  }

  /**
   * Returns the usual spelling. Parsing it gives an equal value, provided that this value was
   * parsed, or has no {@link DateStamp#rest}.
   */
  String format();

  /**
   * Returns what replaces a timestamp of a file: {@code original} itself if it already has this
   * value, else {@link #format}.
   */
  default String formatOver(String original) {
    return parse(original).filter(this::equals).isPresent() ? original : format();
  }

  /** Returns the value of a text that is one timestamp and nothing more. */
  static Optional<OrgTimestamp> parse(String text) {
    return TimestampParser.parseAt(text, 0, text.length())
        .filter(found -> found.end() == text.length())
        .map(TimestampParser.Found::timestamp);
  }
}
