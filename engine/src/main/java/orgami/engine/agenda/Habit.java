package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.agenda.HabitGraph.Stage;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.HabitPreferences;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * A habit of Org: an entry whose own property {@code STYLE} is {@code habit}, scheduled with a
 * repeater of whole days, possibly with a limit as in {@code .+2d/4d}. What is read and how the
 * graph is made follow {@code org-habit-parse-todo} and {@code org-habit-build-graph} (oracle
 * {@code agenda/habits*.habits}). Immutable. Days count from 1970-01-01.
 *
 * @param scheduled the scheduled date
 * @param interval the days of the repeater, at least 1
 * @param limit the days of the limit, more than {@code interval}
 * @param type what the date is counted from when the habit is done
 * @param done the days on which the logbook says that it was done, in text order; a day may be
 *     there several times
 * @param newestFirst whether the file has the latest record first
 */
public record Habit(
    long scheduled,
    long interval,
    OptionalLong limit,
    RepeaterType type,
    List<Long> done,
    boolean newestFirst) {
  /** The property that makes a habit. */
  public static final String PROPERTY = "STYLE";

  private static final String VALUE = "habit";

  private static final Pattern REPEATER =
      Pattern.compile(
          "<[0-9]{4}-[0-9]{2}-[0-9]{2} [^>\\n]*?"
              + "(?<text>(?<type>[.+]?\\+)[0-9]+[hdwmy](?:/(?<limit>[0-9]+[hdwmy]))?)");
  private static final Pattern DURATION = Pattern.compile("([0-9]+)([dwmy])");

  /** Longer than any calendar, and small enough for every sum. */
  private static final int MOST_DIGITS = 9;

  public Habit {
    done = List.copyOf(done);
  }

  private static final Pattern FIRST_DATE = Pattern.compile("^([^\\]>]*[\\]>]).*", Pattern.DOTALL);

  /** The marks of a repeater. */
  public enum RepeaterType {
    /** {@code +}: each time it is done, the date moves by one interval. */
    CUMULATE,
    /** {@code ++}: the date moves by as many intervals as it takes to be in the future. */
    CATCH_UP,
    /** {@code .+}: the date is counted from the day on which it was done. */
    RESTART
  }

  /** What an entry that calls itself a habit is. */
  public sealed interface Reading {}

  /** A habit that can be shown as one. */
  public record Read(Habit habit) implements Reading {}

  /** An entry that Org refuses as a habit: it is shown as any other entry. */
  public record Refused() implements Reading {}

  /** Reads an entry; nothing if it does not call itself a habit. */
  public static Optional<Reading> of(EntryInfo entry) {
    if (entry.ownProperty(PROPERTY).isEmpty() || !callsItselfHabit(entry)) {
      return Optional.empty();
    }
    // The agenda does not see the drawer below a planning line that it does not see.
    if (entry
        .entry()
        .planning()
        .filter(line -> !line.pairs().isEmpty() && line.agendaPairs().isEmpty())
        .isPresent()) {
      return Optional.empty();
    }
    return Optional.of(read(entry).<Reading>map(Read::new).orElseGet(Refused::new));
  }

  /** Returns the habit that an entry is, if it is one that Org reads. */
  static Optional<Habit> readable(EntryInfo entry) {
    return of(entry)
        .flatMap(reading ->
            reading instanceof Read(Habit habit) ? Optional.of(habit) : Optional.empty());
  }

  /** The last line {@code :STYLE:} counts; what lines {@code :STYLE+:} add makes no habit. */
  private static boolean callsItselfHabit(EntryInfo entry) {
    SourceText source = entry.file().document().source();
    return entry.entry().propertyDrawer().stream()
        .flatMap(drawer -> drawer.properties().stream())
        .filter(property -> !property.extendsValue(source))
        .filter(property ->
            property.name(source).map(source::text).filter(PROPERTY::equalsIgnoreCase).isPresent())
        .reduce((_, last) -> last)
        .flatMap(NodeProperty::value)
        .map(source::text)
        .filter(VALUE::equals)
        .isPresent();
  }

  private static Optional<Habit> read(EntryInfo entry) {
    if (entry.ownProperty(PROPERTY).map(PropertyValue::text).filter(VALUE::equals).isEmpty()) {
      return Optional.empty();
    }
    SourceText source = entry.file().document().source();
    Optional<String> stamp =
        entry
            .entry()
            .planning()
            .flatMap(line -> line.agendaPair(PlanningKeyword.SCHEDULED))
            .flatMap(pair -> pair.timestamp())
            .filter(timestamp -> timestamp.value().active())
            .map(timestamp -> source.text(timestamp.span()))
            // Of two dates the first one counts. Org also ends one with the other bracket.
            .map(text -> FIRST_DATE.matcher(text).replaceFirst("$1"));
    Optional<DateText> date = stamp.flatMap(text -> DateText.read(text.substring(1)));
    if (date.isEmpty()) {
      return Optional.empty();
    }
    Matcher repeater = REPEATER.matcher(stamp.get());
    if (!repeater.find()) {
      return Optional.empty();
    }
    OptionalLong interval = days(repeater.group("text"));
    if (interval.isEmpty() || interval.getAsLong() < 1) {
      return Optional.empty();
    }
    OptionalLong limit = OptionalLong.empty();
    if (repeater.group("limit") != null) {
      limit = days(repeater.group("limit"));
      // Org overlooks a limit in hours.
      if (limit.isPresent() && limit.getAsLong() <= interval.getAsLong()) {
        return Optional.empty();
      }
    }
    RepeaterType type =
        switch (repeater.group("type")) {
          case "+" -> RepeaterType.CUMULATE;
          case "++" -> RepeaterType.CATCH_UP;
          default -> RepeaterType.RESTART;
        };
    return Optional.of(
        new Habit(
            date.get().dayWithTime(),
            interval.getAsLong(),
            limit,
            type,
            doneDays(entry, source),
            entry.file().settings().log().statesOrderReversed()));
  }

  /** Returns the whole days of the first duration of a text that is not in hours. */
  private static OptionalLong days(String text) {
    Matcher duration = DURATION.matcher(text);
    if (!duration.find()) {
      return OptionalLong.empty();
    }
    String digits = duration.group(1).replaceFirst("^0+(?=.)", "");
    long amount =
        digits.length() > MOST_DIGITS ? (long) Math.pow(10, MOST_DIGITS) : Long.parseLong(digits);
    double unit =
        switch (duration.group(2)) {
          case "d" -> 1;
          case "w" -> 7;
          case "m" -> 30.4;
          default -> 365.25;
        };
    return OptionalLong.of((long) Math.floor(amount * unit));
  }

  /** Finds the records by their text, wherever they are in the entry, as Org does. */
  private static List<Long> doneDays(EntryInfo entry, SourceText source) {
    TodoKeywords keywords = entry.file().settings().keywords();
    String states =
        keywords.words().stream()
            .filter(keywords::isDone)
            .distinct()
            .map(Pattern::quote)
            .collect(Collectors.joining("|"));
    String date = "\\[([0-9]{4}-[0-9]{2}-[0-9]{2}(?: [^\\n]*?)?)\\]";
    Matcher record =
        Pattern.compile(
                "^[ \\t]*-[ \\t]+(?:State \"(?:"
                    + states
                    + ")\"[^\\n]*"
                    + date
                    + "|CLOSING NOTE "
                    + date
                    + ")",
                Pattern.MULTILINE | Pattern.UNIX_LINES)
            .matcher(source.text(entry.entry().ownSpan()));
    List<Long> days = new ArrayList<>();
    while (record.find()) {
      String stamp = record.group(1) != null ? record.group(1) : record.group(2);
      DateText.read(stamp).map(DateText::dayWithTime).ifPresent(days::add);
    }
    return days;
  }

  /** Returns the last day on which the habit can be done in time. */
  long deadline() {
    return scheduled + limit.orElse(interval) - interval;
  }

  /** Returns the number by which Org sorts the habits of a day, the most urgent first. */
  long urgency(LocalDate today) {
    long now = today.toEpochDay();
    long urgency = 1000 + (now - scheduled) * 10;
    if (scheduled != deadline() && now == deadline()) {
      urgency += 50;
    }
    long slip = now - (deadline() - 1);
    return urgency + slip * (slip > 0 ? 100 : 10);
  }

  /** Returns the days that Org looks at: the latest ones, no more than a graph has, sorted. */
  long[] doneDays(HabitPreferences preferences) {
    int most = preferences.precedingDays() + preferences.followingDays();
    int from = newestFirst ? 0 : Math.max(0, done.size() - most);
    return done.stream().skip(from).limit(most).mapToLong(Long::longValue).sorted().toArray();
  }

  /** Returns the graph as it is seen from a day. */
  public HabitGraph graph(LocalDate today, HabitPreferences preferences) {
    long now = today.toEpochDay();
    long[] all = doneDays(preferences);
    long first = now - preferences.precedingDays();
    long end = now + preferences.followingDays();
    List<HabitGraph.Day> days = new ArrayList<>();
    // How many of the days done are before the day, and the last of them.
    int next = 0;
    while (next < all.length && all[next] < first) {
      next++;
    }
    for (long day = first; day < end; day++) {
      boolean past = day < now;
      boolean isDone = next < all.length && all[next] == day;
      Stage stage;
      if (past && next == 0 && scheduled >= now) {
        // Nothing says when it was due before it was done for the first time.
        stage = isDone ? Stage.READY : Stage.CLEAR;
      } else if (past && next > 0) {
        long due = scheduledOn(all, next);
        stage = stage(day, due, due + limit.orElse(interval) - interval, isDone);
      } else {
        stage = stage(day, scheduled, deadline(), isDone);
      }
      boolean pale = day > now || past && stage != Stage.OVERDUE && !isDone;
      days.add(new HabitGraph.Day(LocalDate.ofEpochDay(day), stage, pale, isDone));
      while (next < all.length && all[next] == day) {
        next++;
      }
    }
    return new HabitGraph(today, scheduled <= now, days);
  }

  private static Stage stage(long day, long due, long deadline, boolean isDone) {
    if (day < due) {
      return Stage.CLEAR;
    }
    if (day < deadline) {
      return Stage.READY;
    }
    if (day == deadline) {
      return isDone ? Stage.READY : Stage.ALERT;
    }
    return Stage.OVERDUE;
  }

  /**
   * Returns the date for which the habit was scheduled after it had been done so many times.
   *
   * @param all the days done
   * @param times at least 1
   */
  private long scheduledOn(long[] all, int times) {
    if (times == all.length) {
      return scheduled;
    }
    long last = all[times - 1];
    return switch (type) {
      case RESTART -> last + interval;
      case CUMULATE -> scheduled - (all.length - times) * interval;
      case CATCH_UP -> {
        // From the first date after the first day done that leads to the date of today, each day
        // done moves it by the intervals that it takes to be after that day, and by one at least.
        long due = all[0] + interval - Math.floorMod(all[0] - scheduled, interval);
        if (all[0] != last) {
          for (long day : Arrays.copyOfRange(all, 1, all.length)) {
            due += (1 + Math.max(day - due, 0) / interval) * interval;
            if (day == last) {
              break;
            }
          }
        }
        yield due;
      }
    };
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Habit[done=" + done.size() + "]";
  }
}
