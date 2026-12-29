package orgami.app.model;

import java.text.Normalizer;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.app.i18n.Messages;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.When;
import orgami.engine.query.DateExpression;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/**
 * Reads the date that the user types for a new entry. Immutable and pure.
 *
 * <p>A text is a day, a time, or a day then a time. Letter case and accents do not matter.
 *
 * <table>
 *   <caption>The forms</caption>
 *   <tr><td>{@code 2026-12-02}</td><td>that day</td></tr>
 *   <tr><td>{@code today}, {@code tomorrow}, {@code yesterday}</td><td>also in the language of the
 *       interface</td></tr>
 *   <tr><td>{@code +3d}, {@code -1w}, {@code +2m}, {@code +1y}</td><td>counted from today</td></tr>
 *   <tr><td>{@code fri}, {@code friday}</td><td>the next one, today included, as Org reads it; also
 *       in the language of the interface</td></tr>
 *   <tr><td>{@code 14:00}, {@code 14:00-15:30}</td><td>today if there is no day</td></tr>
 * </table>
 *
 * <p>Whether a time exists and a range goes forward is for the operation to say.
 */
public final class TypedDates {
  private static final Pattern TIME =
      Pattern.compile("(\\d{1,2}):(\\d{2})(?:-(\\d{1,2}):(\\d{2}))?");

  /** Org finds dates of four digits only. */
  private static final int FIRST_YEAR = 1000;

  private static final int LAST_YEAR = 9999;

  private final LocalDate today;
  private final Map<String, LocalDate> names = new HashMap<>();

  public TypedDates(Messages messages, LocalDate today) {
    this.today = today;
    for (DayOfWeek day : DayOfWeek.values()) {
      LocalDate next = today.with(TemporalAdjusters.nextOrSame(day));
      name(day.name(), next);
      name(messages.text("day." + day.getValue()), next);
    }
    names.put(plain(messages.text("date.today")), today);
    names.put(plain(messages.text("date.tomorrow")), today.plusDays(1));
    names.put(plain(messages.text("date.yesterday")), today.minusDays(1));
  }

  private void name(String day, LocalDate next) {
    String name = plain(day);
    names.put(name, next);
    names.put(name.substring(0, 3), next);
  }

  /** Returns the date that a text stands for; nothing if it is none. */
  public Optional<PlannedDate> parse(String text) {
    String[] words = plain(text).split(" ", -1);
    Matcher last = TIME.matcher(words[words.length - 1]);
    boolean timed = last.matches();
    if (words.length > (timed ? 2 : 1)) {
      return Optional.empty();
    }
    Optional<LocalDate> day = timed && words.length == 1 ? Optional.of(today) : day(words[0]);
    return day.filter(date -> date.getYear() >= FIRST_YEAR && date.getYear() <= LAST_YEAR)
        .map(date ->
            PlannedDate.of(
                new When(
                    OrgDate.of(date),
                    timed ? Optional.of(time(last, 1)) : Optional.empty(),
                    timed && last.group(3) != null
                        ? Optional.of(time(last, 3))
                        : Optional.empty())));
  }

  private Optional<LocalDate> day(String word) {
    return Optional.ofNullable(names.get(word))
        .or(() ->
            DateExpression.parse(word)
                .filter(date ->
                    date instanceof DateExpression.Day || date instanceof DateExpression.Relative)
                .map(date -> date.days(today, DayOfWeek.MONDAY).first()));
  }

  private static ClockTime time(Matcher matcher, int group) {
    return new ClockTime(
        Integer.parseInt(matcher.group(group)), Integer.parseInt(matcher.group(group + 1)));
  }

  /** Without case, accents, typographic apostrophes and needless blanks. */
  private static String plain(String text) {
    return Normalizer.normalize(text.strip(), Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .replace('’', '\'')
        .replaceAll("\\s+", " ")
        .toLowerCase(Locale.ROOT);
  }
}
