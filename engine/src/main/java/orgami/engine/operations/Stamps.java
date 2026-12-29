package orgami.engine.operations;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.Optional;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.Repeater;

/** Writes timestamps with the day names of the preferences. */
final class Stamps {
  private final Locale language;

  Stamps(FormatPreferences format) {
    this.language = format.dayNames();
  }

  /**
   * Returns whether the Java runtime knows the day names. Without the data of a language it gives
   * the English ones, or numbers (plan/CONFIG.md §14).
   */
  boolean canWriteDayNames() {
    boolean english = language.getLanguage().equals(Locale.ENGLISH.getLanguage());
    return english
        || !name(DayOfWeek.MONDAY, language).equals(name(DayOfWeek.MONDAY, Locale.ENGLISH))
        || !name(DayOfWeek.SUNDAY, language).equals(name(DayOfWeek.SUNDAY, Locale.ENGLISH));
  }

  /** Returns a moment as Org records it: {@code [2024-02-29 Thu 14:05]}. */
  DateStamp inactive(LocalDateTime time) {
    return stamp(
        false,
        time.toLocalDate(),
        Optional.of(new ClockTime(time.getHour(), time.getMinute())),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  /** Returns a timestamp of a date, which gets its day name here. */
  DateStamp stamp(
      boolean active,
      LocalDate date,
      Optional<ClockTime> start,
      Optional<ClockTime> end,
      Optional<Repeater> repeater,
      Optional<Delay> delay) {
    return new DateStamp(
        active,
        OrgDate.of(date),
        Optional.of(name(date.getDayOfWeek(), language)),
        start,
        end,
        repeater,
        delay,
        "");
  }

  /**
   * Returns cookies as they are written in a timestamp: {@code +1w -2d} (oracle {@code
   * schedule-change-both-cookies}).
   */
  static String cookies(Optional<Repeater> repeater, Optional<Delay> delay) {
    DateStamp any =
        new DateStamp(
            true,
            new OrgDate(0, 0, 0),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            repeater,
            delay,
            "");
    String text = any.format();
    return text.substring("<0000-00-00".length(), text.length() - 1).strip();
  }

  private static String name(DayOfWeek day, Locale language) {
    return day.getDisplayName(TextStyle.SHORT, language);
  }
}
