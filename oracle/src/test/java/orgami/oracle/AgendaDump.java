package orgami.oracle;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What the Emacs agenda lists for some days of one file: a dump {@code *.agenda}, in the format
 * described in {@code oracle/README.md}. {@link AgendaRun} finds the dumps.
 *
 * @param source path of the dumped file, as in {@link EntriesDump}
 * @param profile name of the preferences under which Org read the file
 * @param now the present for Org, in the zone {@code zone}
 * @param zone time zone of the run, {@code UTC} or a POSIX rule
 * @param offsets offsets from UTC, such as {@code +0100}, at noon of the first and of the last day
 * @param first first day asked for
 * @param length number of days asked for
 * @param logMode kinds of log records asked for, usually none
 * @param settings as in {@link EntriesDump}
 * @param days the days that have items, in order
 */
public record AgendaDump(
    String source,
    String profile,
    LocalDateTime now,
    String zone,
    List<String> offsets,
    LocalDate first,
    int length,
    List<String> logMode,
    Map<String, String> settings,
    List<Day> days) {

  /** The items of a day, in the order in which Emacs shows them. */
  public record Day(LocalDate date, List<Item> items) {}

  /** Why an entry is listed. */
  public enum Kind {
    /** On the date of {@code SCHEDULED}, or on a repeat after today. */
    SCHEDULED,
    /** Today, scheduled earlier and not done. */
    SCHEDULED_REMINDER,
    /** On the date of {@code DEADLINE}, or on a repeat after today. */
    DEADLINE,
    /** Today, before the deadline. */
    DEADLINE_WARNING,
    /** Today, after the deadline. */
    DEADLINE_OVERDUE,
    /** On the date of an active timestamp outside the planning line, or on a repeat. */
    TIMESTAMP,
    /** On a day of a range {@code <…>--<…>}. */
    RANGE,
    /** On the date of a {@code CLOSED} record, in log mode. */
    CLOSED,
    /** On the date of a {@code CLOCK} record, in log mode. */
    CLOCK,
    /** On the date of a change of state, in log mode. */
    STATE,
    /** A line {@code %%(…)}, an expression of the diary and a text. */
    SEXP;

    private static Kind of(String name) {
      return valueOf(name.replace('-', '_').toUpperCase(Locale.ROOT));
    }
  }

  /**
   * One line of the agenda.
   *
   * @param kind why it is there
   * @param entry line of the headline
   * @param line line of the timestamp
   * @param date date written in the timestamp, which a repeat does not change; absent for a range,
   *     a log record and a sexp line
   * @param distance for a reminder, a warning or an overdue deadline, number of days between today
   *     and {@code date}, positive
   * @param part for a range of several days, which day it is, such as {@code 2/3}
   * @param time time of day, taken from the timestamp or else from the title; its hour may be 24 to
   *     29, for the night after the day
   * @param minutes length when an end is given; negative when the end is before the start
   * @param keyword TODO keyword of the entry; absent for log records and sexp lines
   * @param done whether the keyword is a done one
   * @param diary whether the date comes from a diary sexp
   * @param habit whether Org lists it as a habit, with a graph
   * @param text for a sexp line only, what Emacs shows, without the time of day
   */
  public record Item(
      Kind kind,
      int entry,
      int line,
      Optional<LocalDate> date,
      Optional<Integer> distance,
      Optional<String> part,
      Optional<String> time,
      Optional<Integer> minutes,
      Optional<String> keyword,
      boolean done,
      boolean diary,
      boolean habit,
      boolean inactive,
      Optional<String> text) {}

  private static final DateTimeFormatter NOW =
      DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]", Locale.ROOT);

  /**
   * Reads a dump.
   *
   * @throws IllegalArgumentException if {@code text} is not one; the message gives the line number,
   *     not the content
   */
  public static AgendaDump parse(String text) {
    DumpReader reader = new DumpReader(text);
    String source = reader.required("source");
    String profile = reader.required("profile");
    String now = reader.required("now");
    LocalDateTime present = reader.convert(() -> LocalDateTime.parse(now, NOW));
    String zone = reader.required("zone");
    List<String> offsets = DumpReader.words(reader.required("offsets"));
    LocalDate first = date(reader, reader.required("first"));
    String days = reader.required("days");
    int length = reader.convert(() -> Integer.parseInt(days));
    List<String> logMode = DumpReader.words(reader.optional("log-mode").orElse(""));
    Map<String, String> settings = reader.settings();
    List<Day> found = new ArrayList<>();
    while (reader.blankLine()) {
      LocalDate day = date(reader, reader.required("day"));
      List<Item> items = new ArrayList<>();
      items.add(item(reader, reader.required("item")));
      Optional<String> item;
      while ((item = reader.optional("item")).isPresent()) {
        items.add(item(reader, item.get()));
      }
      found.add(new Day(day, List.copyOf(items)));
    }
    reader.end();
    return new AgendaDump(
        source,
        profile,
        present,
        zone,
        offsets,
        first,
        length,
        logMode,
        settings,
        List.copyOf(found));
  }

  private static LocalDate date(DumpReader reader, String value) {
    return reader.convert(() -> LocalDate.parse(value));
  }

  private static Item item(DumpReader reader, String text) {
    List<String> words = DumpReader.words(text);
    Map<String, String> values = new LinkedHashMap<>();
    for (String word : words.subList(1, words.size())) {
      int equals = word.indexOf('=');
      reader.require(equals > 0, "not name=value");
      String name = word.substring(0, equals);
      reader.require(values.put(name, word.substring(equals + 1)) == null, "repeated value");
    }
    Kind kind = reader.convert(() -> Kind.of(words.get(0)));
    Optional<String> shown =
        kind == Kind.SEXP ? Optional.of(reader.required("text")) : Optional.empty();
    Item item =
        reader.convert(() ->
            new Item(
                kind,
                Integer.parseInt(values.remove("entry")),
                Integer.parseInt(values.remove("line")),
                Optional.ofNullable(values.remove("date")).map(LocalDate::parse),
                Optional.ofNullable(values.remove("days")).map(Integer::valueOf),
                Optional.ofNullable(values.remove("part")),
                Optional.ofNullable(values.remove("time")).map(AgendaDump::time),
                Optional.ofNullable(values.remove("minutes")).map(Integer::valueOf),
                Optional.ofNullable(values.remove("keyword")),
                "done".equals(values.remove("state")),
                "yes".equals(values.remove("diary")),
                "yes".equals(values.remove("habit")),
                "yes".equals(values.remove("inactive")),
                shown));
    reader.require(values.isEmpty(), "unknown value");
    return item;
  }

  private static String time(String value) {
    if (!value.matches("[0-2][0-9]:[0-5][0-9]")) {
      throw new IllegalArgumentException("not a time");
    }
    return value;
  }
}
