package orgami.engine.agenda;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.timestamp.ClockTime;

/**
 * Finds the time of day of an occurrence in texts, as the agenda of Emacs does (oracle {@code
 * agenda/title-times.org}): the first time of the timestamp, else the first one of the headline,
 * which is also searched for {@code 9am}. A pair of times joined by one or two dashes is a period.
 */
final class TimeText {
  /**
   * A character of a word, as {@link OrgCharacters#isWord} defines it: a time is not part of a
   * longer word.
   */
  static final String WORD = wordClass();

  /**
   * The expression is built from the table of {@code org-core}, so that it cannot differ from it.
   * ASCII has a class of its own: Java tries the hundreds of ranges of the rest one after the
   * other, which took most of the time of the agenda.
   */
  private static String wordClass() {
    String ascii = ranges(0, 0x7F);
    String rest = ranges(0x80, Character.MAX_CODE_POINT);
    return "(?:" + ascii + "|(?![\\x00-\\x7F])" + rest + ")";
  }

  private static String ranges(int from, int to) {
    StringBuilder ranges = new StringBuilder("[");
    int first = -1;
    for (int point = from; point <= to + 1; point++) {
      boolean word =
          point <= to
              && (point < Character.MIN_SURROGATE || point > Character.MAX_SURROGATE)
              && OrgCharacters.isWord(point);
      if (word && first < 0) {
        first = point;
      } else if (!word && first >= 0) {
        ranges
            .append("\\x{")
            .append(Integer.toHexString(first))
            .append("}-\\x{")
            .append(Integer.toHexString(point - 1))
            .append('}');
        first = -1;
      }
    }
    return ranges.append(']').toString();
  }

  /**
   * One or more characters of a word. A repeated class does not recurse, unlike a repeated group: a
   * day name may have any length.
   */
  private static final String WORDS = ranges(0, Character.MAX_CODE_POINT) + "+";

  private static final String TIME =
      "(?<!" + WORD + ")([012]?[0-9])(?::([0-5][0-9])([AaPp][Mm])?|([AaPp][Mm]))(?!" + WORD + ")";
  private static final Pattern FIRST_TIME = Pattern.compile(TIME);
  private static final Pattern PLAIN = Pattern.compile(TIME + "(?:--?" + TIME + ")?");
  private static final String STAMP_TIME = "([012][0-9]):([0-5][0-9])";

  /** A timestamp with times, or two with the same date and day name: a period within a day. */
  private static final Pattern STAMP =
      Pattern.compile(
          "<([0-9]{4}-[0-9]{2}-[0-9]{2} +"
              + WORDS
              + " +)"
              + STAMP_TIME
              + "(?:-"
              + STAMP_TIME
              + ")?[^\\n\\r>]*?>"
              + "(?:--?<\\1"
              + STAMP_TIME
              + ">)?");

  private TimeText() {}

  /**
   * Returns the time of day.
   *
   * @param date text of the timestamp, or the part of it that may hold a time
   * @param headline what {@link Headlines#timeText} returns, empty if it does not count
   */
  static Optional<TimeOfDay> find(String date, String headline) {
    // Nearly all have no time at all.
    if (!mayHoldTime(date) && !mayHoldTime(headline)) {
      return Optional.empty();
    }
    String text = date + headline;
    Matcher first = FIRST_TIME.matcher(text);
    if (!first.find()) {
      return Optional.empty();
    }
    Optional<ClockTime> end;
    Matcher stamp = STAMP.matcher(text);
    if (stamp.find()) {
      int group = stamp.group(4) != null ? 4 : 6;
      end =
          Optional.ofNullable(stamp.group(group))
              .map(hour ->
                  new ClockTime(Integer.parseInt(hour), Integer.parseInt(stamp.group(group + 1))));
    } else {
      Matcher plain = PLAIN.matcher(text);
      end = plain.find() && plain.group(5) != null ? Optional.of(time(plain, 5)) : Optional.empty();
    }
    return Optional.of(new TimeOfDay(time(first, 1), end));
  }

  private static boolean mayHoldTime(String text) {
    for (int i = 1; i < text.length(); i++) {
      char before = text.charAt(i - 1);
      if (before >= '0' && before <= '9' && ":aApP".indexOf(text.charAt(i)) >= 0) {
        return true;
      }
    }
    return false;
  }

  /** Reads the four groups of {@link #TIME}, the first of which has this number. */
  private static ClockTime time(Matcher matcher, int group) {
    int hour = Integer.parseInt(matcher.group(group));
    String minute = matcher.group(group + 1);
    String half =
        matcher.group(group + 2) != null ? matcher.group(group + 2) : matcher.group(group + 3);
    if (half != null) {
      boolean afternoon = half.charAt(0) == 'p' || half.charAt(0) == 'P';
      hour = (hour == 12 ? 0 : hour) + (afternoon ? 12 : 0);
    }
    return new ClockTime(hour, minute == null ? 0 : Integer.parseInt(minute));
  }
}
