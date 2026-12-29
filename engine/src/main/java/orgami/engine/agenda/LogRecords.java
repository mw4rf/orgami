package orgami.engine.agenda;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.preferences.LogRecordKind;

/**
 * Finds the records of a line that log mode shows (oracle {@code agenda/log-records.org}). They are
 * recognised by their text, inside a drawer or not. The headline is not searched for a time.
 */
final class LogRecords {
  private static final Pattern MARK = Pattern.compile("CLOSED:|CLOCK:|State \"");
  private static final Pattern DATE = Pattern.compile("\\[(?=[0-9]{4}-[0-9]{2}-[0-9]{2})");
  private static final Pattern STAMP =
      Pattern.compile("\\[[0-9]{4}-[0-9]{2}-[0-9]{2}(?: [^\\n]*?)?\\]");
  private static final Pattern CLOCK_END =
      Pattern.compile("([0-9]{1,2}:[0-9]{2})\\].*?[0-9]{1,2}:[0-9]{2}");

  /** What makes a record of the date that follows. */
  private final Pattern before;

  /**
   * @param keywords those of the file: a change to another one is not seen
   */
  LogRecords(Collection<String> keywords) {
    String word = "(?<!" + TimeText.WORD + ")";
    String states =
        keywords.stream().distinct().map(Pattern::quote).collect(Collectors.joining("|"));
    String state = keywords.isEmpty() ? "" : "|- +State \"(?:" + states + ")\".*$";
    this.before =
        Pattern.compile(word + "(CLOSED:) *$|" + word + "(CLOCK:) *$" + state, Pattern.DOTALL);
  }

  /** A record; the offsets are in the line, from its first character to the end of a date. */
  record Found(LogRecordKind kind, int start, int end, long day, Optional<TimeOfDay> time) {}

  /** Returns the records of a line, one for each day: a change of state may have several dates. */
  List<Found> find(String line) {
    List<Found> found = new ArrayList<>();
    if (!MARK.matcher(line).find()) {
      return found;
    }
    Matcher dates = DATE.matcher(line);
    while (dates.find()) {
      DateText date = DateText.read(line.substring(dates.end())).orElseThrow();
      Matcher mark = before.matcher(line).region(0, dates.start());
      if (date.inCalendar()
          && found.stream().noneMatch(other -> other.day() == date.day())
          && mark.find()) {
        LogRecordKind kind =
            mark.group(1) != null
                ? LogRecordKind.CLOSED
                : mark.group(2) != null ? LogRecordKind.CLOCK : LogRecordKind.STATE;
        found.add(record(line, kind, mark.start(), date.day()));
      }
    }
    return found;
  }

  /** The time is that of the first date of the record, whichever date the day is. */
  private static Found record(String line, LogRecordKind kind, int start, long day) {
    Matcher stamp = STAMP.matcher(line);
    if (!stamp.find(start)) {
      return new Found(kind, start, line.length(), day, TimeText.find(line.substring(start), ""));
    }
    int end = stamp.end();
    String text = line.substring(start, end);
    Matcher clockEnd = CLOCK_END.matcher(line).region(end, line.length());
    if (kind == LogRecordKind.CLOCK && clockEnd.find()) {
      text = line.substring(start, end - 1) + "-" + clockEnd.group(1) + "]";
    }
    return new Found(kind, start, end, day, TimeText.find(text, ""));
  }
}
