package orgami.orgcore.fuzz;

import static orgami.orgcore.fuzz.PropertyViolation.require;

import java.util.Optional;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.TimestampParser;
import orgami.orgcore.timestamp.TimestampParser.Found;

/** What must hold for the timestamps found at any offset of any text. */
final class TimestampProperties {
  private TimestampProperties() {}

  static void check(String text) {
    TimeBudget.DEFAULT.run(
        "timestamps",
        text.length(),
        () -> {
          scan(text);
          return true;
        });
    int length = text.length();
    for (int limit : new int[] {length, length - length / 3, length / 2}) {
      // Every offset of a short text; a long one is there for the time it takes.
      for (int offset = 0; offset <= Math.min(limit, 200); offset++) {
        Optional<Found> found = TimestampParser.parseAt(text, offset, limit);
        require(
            found.equals(TimestampParser.parseAt(text, offset, limit)),
            "timestamp determinism",
            offset);
        if (found.isPresent()) {
          int end = found.get().end();
          require(end > offset && end <= limit, "timestamp inside limit", offset);
          checkValue(text.substring(offset, end), found.get().timestamp(), offset);
        }
      }
    }
  }

  /** Looks for a timestamp at each offset, as a caller does that goes through a text. */
  private static void scan(String text) {
    int at = 0;
    while (at < text.length()) {
      at = TimestampParser.parseAt(text, at, text.length()).map(Found::end).orElse(at + 1);
    }
  }

  /** Checks a value with the text it was read from. */
  static void checkValue(String written, OrgTimestamp value, int offset) {
    require(written.indexOf('\n') < 0, "timestamp on one line", offset);
    require(OrgTimestamp.parse(written).equals(Optional.of(value)), "timestamp read alone", offset);
    require(value.formatOver(written).equals(written), "timestamp kept as written", offset);
    String formatted = value.format();
    Optional<OrgTimestamp> again = OrgTimestamp.parse(formatted);
    require(again.equals(Optional.of(value)), "timestamp round trip", offset);
    require(again.orElseThrow().format().equals(formatted), "timestamp format", offset);
    switch (value) {
      case DateStamp stamp -> checkStamp(written, stamp, offset);
      case DateRange range -> {
        checkStamp(written, range.start(), offset);
        range.end().date().toLocalDate();
      }
      case DiarySexp _ -> require(value.active(), "timestamp diary", offset);
    }
  }

  private static void checkStamp(String written, DateStamp stamp, int offset) {
    require(stamp.active() == written.startsWith("<"), "timestamp active", offset);
    require(stamp.end().isEmpty() || stamp.start().isPresent(), "timestamp times", offset);
    stamp.date().toLocalDate();
    stamp.start().ifPresent(time -> require(time.toMinutes() >= 0, "timestamp times", offset));
  }
}
