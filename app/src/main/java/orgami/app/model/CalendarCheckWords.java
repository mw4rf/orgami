package orgami.app.model;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.CalendarCheck.Group;
import orgami.app.model.CalendarCheck.Line;
import orgami.app.model.CalendarCheck.Mark;
import orgami.app.model.CalendarCheck.Part;
import orgami.app.model.CalendarCheck.Value;
import orgami.app.platform.FileCalendar.Fault;
import orgami.app.platform.SystemVersions;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.SubscriptionState.Counts;

/** Says what a {@link CalendarCheck} has found, on the screen and as a text. Immutable. */
public final class CalendarCheckWords {
  private static final String KEY = "calendar.check.";

  private final Messages messages;
  private final ZoneId zone;

  /** Whether moments are written as numbers, the same in every country. */
  private final boolean plain;

  /**
   * @param zone that of the user
   */
  public CalendarCheckWords(Messages messages, ZoneId zone) {
    this(messages, zone, false);
  }

  private CalendarCheckWords(Messages messages, ZoneId zone, boolean plain) {
    this.messages = messages;
    this.zone = zone;
    this.plain = plain;
  }

  /**
   * Returns the check as a text to be given to others: always in English, so that whoever helps
   * reads every report the same way.
   */
  public static String report(CalendarCheck check, SystemVersions versions, ZoneId zone) {
    CalendarCheckWords words = new CalendarCheckWords(Messages.load(Language.ENGLISH), zone, true);
    StringBuilder text =
        new StringBuilder("orgami ")
            .append(versions.application())
            .append(", ")
            .append(versions.system());
    check.ended().ifPresent(at -> text.append(", ").append(words.moment(at)));
    text.append('\n');
    for (Group group : check.groups()) {
      text.append('\n').append(words.title(group.part())).append('\n');
      for (Line line : group.lines()) {
        text.append('[')
            .append(
                switch (line.mark()) {
                  case PASSED -> "ok";
                  case FAILED -> "failed";
                  case NOT_RUN -> "not run";
                  case RUNNING -> "running";
                })
            .append("] ")
            .append(words.title(line));
        // The mark has said it.
        if (line.said() != CalendarCheck.Said.NOT_RUN) {
          text.append(": ").append(words.sentence(line));
        }
        text.append('\n');
      }
    }
    // Plain text: a space that breaks no line is of use in a window only.
    return text.toString().replace('\u00a0', ' ');
  }

  /** Returns the title of a source. */
  public String title(Part part) {
    return messages.text(KEY + "part." + name(part));
  }

  public String mark(Mark mark) {
    return messages.text(KEY + "mark." + name(mark));
  }

  /** Returns what a line is about. */
  public String title(Line line) {
    String key = KEY + "step." + name(line.step());
    OptionalInt number = line.number();
    return number.isPresent()
        ? messages.text(key, Integer.toString(number.getAsInt()))
        : messages.text(key);
  }

  /** Returns what has become of it. */
  public String sentence(Line line) {
    return messages.text(
        KEY + "said." + name(line.said()),
        line.values().stream().map(this::word).toArray(Object[]::new));
  }

  private String word(Value value) {
    return switch (value) {
      case Value.Count(CalendarCheck.Noun noun, long number) ->
          messages.count(KEY + "count." + name(noun), number);
      case Value.Number(long number) -> messages.whole(number);
      case Value.Moment(Instant at) -> moment(at);
      case Value.Names(SortedMap<Integer, Long> times) ->
          times.entrySet().stream()
              .map(one ->
                  messages.text(
                      KEY + "name",
                      Integer.toString(one.getKey()),
                      messages.count(KEY + "times", one.getValue())))
              .collect(Collectors.joining(", "));
      case Value.Missed(Counts counts) ->
          CalendarCheckLines.missed(counts) == 0
              ? messages.text(KEY + "understood")
              : messages.text(
                  KEY + "missed",
                  messages.whole(counts.unknownZones()),
                  messages.whole(counts.unknownRules()),
                  messages.whole(counts.undatedEvents()),
                  messages.whole(counts.undatedReminders()),
                  messages.whole(counts.repeatedReminders()));
      case Value.FileFault(Fault fault) -> messages.text(KEY + "fault." + name(fault));
      case Value.Reason(Fetch.Kind kind, OptionalInt statusClass) ->
          SubscriptionWords.reason(messages, kind, statusClass);
      case Value.Failure failure -> failure.classes().toString();
    };
  }

  private String moment(Instant at) {
    LocalDateTime local = LocalDateTime.ofInstant(at, zone);
    if (plain) {
      return String.format(
          Locale.ROOT, "%s %02d:%02d", local.toLocalDate(), local.getHour(), local.getMinute());
    }
    return messages.text(
        "date.with-time",
        new DateWords(messages, local.toLocalDate()).dayMonthAndYear(local.toLocalDate()),
        new ClockWords(messages, local.toLocalDate()).time(local));
  }

  private static String name(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
