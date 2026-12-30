package orgami.cli.apply;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.When;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.NotePeriod;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.StructureDigest.Property;

/** Reads the values of options. A wrong one is an {@link IllegalArgumentException}. */
final class Values {
  private static final Pattern TIME = Pattern.compile("([0-9]{1,2}):([0-9]{2})");

  private Values() {}

  static LocalDate day(String text) {
    try {
      return LocalDate.parse(text);
    } catch (DateTimeException e) {
      throw new IllegalArgumentException(e);
    }
  }

  static NotePeriod period(String text) {
    return Stream.of(NotePeriod.values())
        .filter(period -> period.word().equals(text))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("not a period"));
  }

  /** Reads {@code 2026-03-01T09:30}, or with a space. */
  static LocalDateTime time(String text) {
    try {
      return LocalDateTime.parse(text.replace(' ', 'T'));
    } catch (DateTimeException e) {
      throw new IllegalArgumentException(e);
    }
  }

  static ClockTime clockTime(String text) {
    Matcher parts = TIME.matcher(text);
    if (!parts.matches()) {
      throw new IllegalArgumentException("not a time");
    }
    return new ClockTime(Integer.parseInt(parts.group(1)), Integer.parseInt(parts.group(2)));
  }

  /**
   * Reads what a timestamp of Org has between its brackets: a date, then if wanted a time or a
   * range of times, a repeater and a warning. A date that is in no calendar passes: refusing it is
   * for the operation.
   */
  static PlannedDate date(String text) {
    if (!(OrgTimestamp.parse("<" + text + ">").orElse(null) instanceof DateStamp stamp)
        || !stamp.rest().isEmpty()) {
      throw new IllegalArgumentException("not a date");
    }
    return new PlannedDate(
        new When(stamp.date(), stamp.start(), stamp.end()), stamp.repeater(), stamp.delay());
  }

  /** Reads a date without repeater and warning. */
  static When when(String text) {
    PlannedDate date = date(text);
    if (date.repeater().isPresent() || date.delay().isPresent()) {
      throw new IllegalArgumentException("neither a repeater nor a warning");
    }
    return date.when();
  }

  static PlanningKeyword kind(String text) {
    return switch (text) {
      case "scheduled" -> PlanningKeyword.SCHEDULED;
      case "deadline" -> PlanningKeyword.DEADLINE;
      default -> throw new IllegalArgumentException("not a date of the planning line");
    };
  }

  static LogMode logMode(String text) {
    for (LogMode mode : LogMode.values()) {
      if (mode.word().equals(text)) {
        return mode;
      }
    }
    throw new IllegalArgumentException("not a mode");
  }

  /**
   * Reads {@code a:b:c}, with a colon at both ends too, as in a headline. An empty text is no tag.
   */
  static List<String> tags(String text) {
    boolean group = text.length() > 1 && text.startsWith(":") && text.endsWith(":");
    String inner = group ? text.substring(1, text.length() - 1) : text;
    return inner.isEmpty() ? List.of() : List.of(inner.split(":", -1));
  }

  /** Reads {@code KEY=VALUE}. */
  static Property property(String text) {
    int equal = text.indexOf('=');
    if (equal < 0) {
      throw new IllegalArgumentException("no equals sign");
    }
    return new Property(text.substring(0, equal), text.substring(equal + 1));
  }

  /** Reads a number from 1. */
  static int count(String text) {
    int count = Integer.parseInt(text);
    if (count < 1) {
      throw new IllegalArgumentException("not from 1");
    }
    return count;
  }
}
