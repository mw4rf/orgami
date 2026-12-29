package orgami.engine.operations;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/**
 * A timestamp of a file as {@code org-timestamp-change} takes it apart: the date and the times,
 * which are written anew, and the cookies, which are kept as they are written, blanks and order
 * included (oracle {@code move-day-spaces}).
 *
 * @param cookies the repeater and the warning with the blanks before each; may be empty
 */
record StampText(
    boolean active,
    LocalDate date,
    Optional<ClockTime> start,
    Optional<ClockTime> end,
    String cookies) {
  private static final int MINUTES_OF_DAY = 24 * 60;

  /** The whole of a timestamp: Org drops what does not fit here when it writes the new one. */
  private static final Pattern STAMP =
      Pattern.compile(
          "[<\\[](\\d{4})-(\\d\\d)-(\\d\\d)(?: +[^\\]+0-9>\\r\\n -]+)?"
              + "(?: +(\\d{1,2}):(\\d\\d)(?:-([012]\\d):([0-5]\\d))?)?"
              + "((?: +[.+]?-?[-+]\\d+[hdwmy](?:/\\d+[hdwmy])?)*)[>\\]]");

  /** {@code org-ts-regexp3}, on the whole of a timestamp. */
  private static final Pattern FOUND =
      Pattern.compile(
          "[<\\[]\\d{4}-\\d\\d-\\d\\d(?: *[^\\]+0-9>\\r\\n -]+)?(?: \\d{1,2}:\\d\\d)?"
              + "[^\\]>\\n]{0,16}[>\\]]");

  /** What {@code org-schedule} and {@code org-deadline} keep of the old timestamp. */
  private static final Pattern KEPT = Pattern.compile("[.+-]+\\d+[hdwmy](?:[/ ][-+]?\\d+[hdwmy])?");

  /** What {@code org-timestamp} keeps of the old timestamp when a new date is typed. */
  private static final Pattern RETYPED = Pattern.compile("(?:[.+-]+\\d+[hdwmy] ?)+");

  /**
   * Returns the parts of a timestamp; nothing if it has others, or if its date or its start is not
   * in the calendar.
   */
  static Optional<StampText> of(String text) {
    Matcher parts = STAMP.matcher(text);
    if (!parts.matches() || text.startsWith("<") != text.endsWith(">")) {
      return Optional.empty();
    }
    Optional<LocalDate> date =
        new OrgDate(number(parts, 1), number(parts, 2), number(parts, 3)).toLocalDate();
    Optional<ClockTime> start = time(parts, 4);
    if (date.isEmpty()
        || start.filter(time -> !isTimeOfDay(time.hour(), time.minute())).isPresent()) {
      return Optional.empty();
    }
    return Optional.of(
        new StampText(text.startsWith("<"), date.get(), start, time(parts, 6), parts.group(8)));
  }

  /**
   * Tells whether the commands of Org that change a timestamp find this one: with more than 16
   * characters after the time, the end of a range included, they do not (oracle {@code
   * repeat-long-cookies}, {@code move-day-long-cookies}, {@code move-day-sixteen-characters}).
   */
  static boolean isFoundByEmacs(String text) {
    return FOUND.matcher(text).matches();
  }

  static boolean isTimeOfDay(int hour, int minute) {
    return hour < 24 && minute < 60;
  }

  private static Optional<ClockTime> time(Matcher parts, int group) {
    return parts.group(group) == null
        ? Optional.empty()
        : Optional.of(new ClockTime(number(parts, group), number(parts, group + 1)));
  }

  private static int number(Matcher parts, int group) {
    return Integer.parseInt(parts.group(group));
  }

  /**
   * Returns the cookies that stay when a date is set: the first one, with the next if it follows
   * after one space (oracle {@code schedule-change-keeps-repeater}, {@code
   * deadline-change-keeps-warning}). A delay {@code --2d} after a repeater does not stay (oracle
   * {@code schedule-change-first-delay}), nor one after the repeater of a habit or after two spaces
   * (oracle {@code schedule-change-habit-delay}, {@code schedule-change-cookies-apart}).
   */
  static Optional<String> keptCookies(String text) {
    Matcher cookies = KEPT.matcher(text);
    return cookies.find() ? Optional.of(cookies.group()) : Optional.empty();
  }

  /** Returns a timestamp with cookies before its closing bracket. */
  static String withCookies(String stamp, String cookies) {
    int end = stamp.length() - 1;
    return stamp.substring(0, end) + cookies + stamp.substring(end);
  }

  /** Returns another date, with the same times and cookies. */
  StampText on(LocalDate day) {
    return new StampText(active, day, start, end, cookies);
  }

  /** Returns another date and other times, with the same cookies. */
  StampText at(LocalDate day, Optional<ClockTime> newStart, Optional<ClockTime> newEnd) {
    return new StampText(active, day, newStart, newEnd, cookies);
  }

  /**
   * Returns the same date with the cookies that stay when another one is typed over it: the end of
   * a habit's repeater, and what follows it, do not (oracle {@code move-new-date-habit}, {@code
   * move-new-range-at-timestamp}).
   */
  StampText retyped() {
    Matcher kept = RETYPED.matcher(cookies);
    return new StampText(active, date, start, end, kept.find() ? " " + kept.group() : "");
  }

  /**
   * Returns whether there is one space before each cookie: no oracle case has others typed over.
   */
  boolean hasSingleSpaces() {
    return !cookies.contains("  ");
  }

  /**
   * Moves the start, which must be there, and the end with it. The start changes day when it passes
   * midnight, the end is folded into the hours of a day (oracle {@code move-hour-past-midnight},
   * {@code move-hour-end-past-midnight}).
   */
  StampText later(long minutes) {
    ClockTime old = start.orElseThrow();
    LocalDateTime moved = date.atTime(old.hour(), old.minute()).plusMinutes(minutes);
    return at(
        moved.toLocalDate(),
        Optional.of(new ClockTime(moved.getHour(), moved.getMinute())),
        end.map(time -> {
          int folded = Math.floorMod(time.toMinutes() + minutes, MINUTES_OF_DAY);
          return new ClockTime(folded / 60, folded % 60);
        }));
  }

  /** Returns the new text, with the day name of the preferences. */
  String write(Stamps stamps) {
    return withCookies(
        stamps.stamp(active, date, start, end, Optional.empty(), Optional.empty()).format(),
        cookies);
  }

  /** Describes the shape only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "StampText[active=" + active + ", timed=" + start.isPresent() + "]";
  }
}
