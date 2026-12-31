package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.engine.agenda.DateSource.Beside;
import orgami.engine.agenda.DateSource.Diary;
import orgami.engine.agenda.DateSource.Log;
import orgami.engine.agenda.DateSource.Plain;
import orgami.engine.agenda.DateSource.Planned;
import orgami.engine.agenda.DateSource.Range;
import orgami.engine.agenda.UnevaluatedDate.Place;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.diary.DiaryExpression;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningLine;

/**
 * Finds the dates of a file as the agenda of Emacs does, which searches the lines of the file and
 * then looks at what they are. The kinds of dates have different rules, all of them established by
 * the oracle ({@code agenda/several-timestamps.org}, {@code agenda/timestamp-*.org}, {@code
 * agenda/log-records.org}):
 *
 * <ul>
 *   <li>a timestamp must be one for Org, outside the planning line and outside any range;
 *   <li>a range counts everywhere but in comment lines and in source blocks, and one, two or three
 *       dashes make it. When another timestamp with a day name comes before it on the line, Emacs
 *       takes the range to start there, and so does this class;
 *   <li>a log record counts like a range, in the planning line or not.
 * </ul>
 *
 * <p>With inactive timestamps the same rules hold for both kinds of brackets (oracle {@code
 * agenda/inactive-*.org}): a range may start with one kind and end with the other, that of a clock
 * line is a range like another, and only an active timestamp is repeated.
 */
final class DateFinder {
  private static final String DATE = "[0-9]{4}-[0-9]{2}-[0-9]{2}(?: [^\\n]*?)?";
  private static final Pattern ACTIVE_RANGE =
      Pattern.compile("<(" + DATE + ")>--?-?<(" + DATE + ")>");
  private static final Pattern ANY_RANGE =
      Pattern.compile("[<\\[](" + DATE + ")[>\\]]--?-?[<\\[](" + DATE + ")[>\\]]");
  private static final Pattern PLANNING_START =
      Pattern.compile("[ \\t]*(?:SCHEDULED|DEADLINE|CLOSED):", Pattern.CASE_INSENSITIVE);
  private static final Pattern COMMENT = Pattern.compile("[ \\t]*#(?: |$)");
  private static final Pattern TIME = Pattern.compile(" ([012]?[0-9]:[0-9]{2})");
  private static final String DIARY = "%%(";
  private static final String CLOSED = "CLOSED:";
  private static final String CLOCK = "CLOCK:";
  private static final String STATE = "State \"";

  private final SourceText source;
  private final String text;
  private final LogRecords logRecords;
  private final boolean timeInHeadline;
  private final boolean inactive;

  private final List<DateSource> deadlines = new ArrayList<>();
  private final List<DateSource> logs = new ArrayList<>();
  private final List<DateSource> scheduled = new ArrayList<>();
  private final List<DateSource> ranges = new ArrayList<>();
  private final List<DateSource> plain = new ArrayList<>();
  private final List<DateSource> diaryLines = new ArrayList<>();

  /**
   * @param timeInHeadline whether a time in a title counts for a date without one
   * @param inactive whether inactive timestamps are dates too
   */
  DateFinder(FileOutline outline, boolean timeInHeadline, boolean inactive) {
    this.timeInHeadline = timeInHeadline;
    this.inactive = inactive;
    this.source = outline.file().document().source();
    this.text = source.text();
    this.logRecords = new LogRecords(outline.file().settings().keywords().words());
    for (EntryInfo entry : outline.entries()) {
      if (!entry.hidden()) {
        new Reader(entry).read();
      }
    }
  }

  /** Finds the dates of one entry, without its children. */
  DateFinder(EntryInfo entry) {
    this.timeInHeadline = true;
    this.inactive = false;
    this.source = entry.file().document().source();
    this.text = source.text();
    this.logRecords = new LogRecords(entry.file().settings().keywords().words());
    new Reader(entry).read();
  }

  List<DateSource> sources() {
    return Stream.of(deadlines, logs, scheduled, ranges, plain, diaryLines)
        .flatMap(Collection::stream)
        .toList();
  }

  /** Reads one entry, without its children. */
  private final class Reader {
    private final EntryInfo info;
    private final Span span;
    private DatedEntry dated;

    private Reader(EntryInfo info) {
      this.info = info;
      this.span = info.entry().ownSpan();
    }

    /** Made only for the entries that have a date. */
    private DatedEntry dated() {
      if (dated == null) {
        dated = DatedEntry.of(info);
      }
      return dated;
    }

    /** Returns what is searched for a time that a timestamp does not have. */
    private String headline() {
      return timeInHeadline ? dated().timeText() : "";
    }

    private void read() {
      info.entry().planning().ifPresent(this::readPlanning);
      int[] places = places();
      if (places.length == 0) {
        return;
      }
      DateContexts contexts = new DateContexts(source, info.entry(), places);
      int next = 0;
      while (next < places.length) {
        int line = source.positionAt(places[next]).line();
        int end = next;
        while (end < places.length && places[end] < source.lineEnd(line)) {
          end++;
        }
        readLine(line, places, next, end, contexts);
        next = end;
      }
    }

    private void readPlanning(PlanningLine line) {
      readPlanned(line, PlanningKeyword.DEADLINE);
      readPlanned(line, PlanningKeyword.SCHEDULED);
    }

    /** The agenda does not see a keyword in lower case (oracle {@code agenda/letter-case.org}). */
    private void readPlanned(PlanningLine line, PlanningKeyword keyword) {
      line.agendaPair(keyword)
          .flatMap(pair -> pair.timestamp())
          .filter(timestamp -> timestamp.value().active())
          .ifPresent(timestamp -> addPlanned(keyword, timestamp.span(), timestamp.value()));
    }

    private void addPlanned(PlanningKeyword keyword, Span place, OrgTimestamp value) {
      boolean deadline = keyword == PlanningKeyword.DEADLINE;
      String content = text.substring(place.start() + 1, place.end() - 1);
      Matcher found = TIME.matcher(content);
      Optional<TimeOfDay> time =
          TimeText.find(found.find() ? content.substring(found.start(1)) + " " : "", headline());
      if (value instanceof DiarySexp) {
        (deadline ? deadlines : scheduled)
            .add(diaryStamp(place, deadline ? Place.DEADLINE : Place.SCHEDULED, time));
        return;
      }
      DateText date = DateText.read(content).orElseThrow();
      (deadline ? deadlines : scheduled)
          .add(
              new Planned(
                  dated(),
                  place,
                  deadline,
                  date.dayWithTime(),
                  Cookies.repetition(date, content),
                  Cookies.delayDays(content),
                  time,
                  deadline ? beside() : Optional.empty(),
                  deadline ? Optional.empty() : habit()));
    }

    private Optional<Beside> beside() {
      return info.entry()
          .planning()
          .flatMap(line -> line.agendaPair(PlanningKeyword.SCHEDULED))
          .flatMap(pair -> pair.timestamp())
          .map(timestamp -> {
            Span place = timestamp.span();
            return DateText.read(text.substring(place.start() + 1, place.end()))
                .map(date -> new Beside(OptionalLong.of(date.dayWithTime())))
                .orElseGet(() -> new Beside(OptionalLong.empty()));
          });
    }

    private Diary diaryStamp(Span stamp, Place place, Optional<TimeOfDay> time) {
      Optional<DiaryExpression> expression =
          DiaryExpression.parseAt(text, stamp.start() + DIARY.length(), stamp.end() - 1)
              .map(DiaryExpression.Found::expression);
      return new Diary(dated(), stamp, place, expression, "", time);
    }

    private Diary diaryLine(Span line) {
      int start = text.indexOf('(', line.start());
      Optional<DiaryExpression.Found> found = DiaryExpression.parseAt(text, start, line.end());
      return new Diary(
          dated(),
          line,
          Place.LINE,
          found.map(DiaryExpression.Found::expression),
          found.map(read -> trimmed(read.end(), line.end())).orElse(""),
          Optional.empty());
    }

    /** {@code org-trim} on a line. */
    private String trimmed(int from, int to) {
      int start = from;
      int end = to;
      while (start < end && isBlank(text.charAt(start))) {
        start++;
      }
      while (start < end && isBlank(text.charAt(end - 1))) {
        end--;
      }
      return text.substring(start, end);
    }

    private static boolean isBlank(char c) {
      return c == ' ' || c == '\t' || c == '\r';
    }

    /** An entry that Org refuses as a habit has its dates as any other entry. */
    private Optional<Habit> habit() {
      return Habit.readable(info);
    }

    /** Returns the offsets at which a date, an expression or a log record may start. */
    private int[] places() {
      IntStream.Builder found = IntStream.builder();
      for (int at = next("<", span.start()); at >= 0; at = next("<", at + 1)) {
        if (isDate(at) || text.startsWith(DIARY, at + 1)) {
          found.add(at);
        }
      }
      if (inactive) {
        for (int at = next("[", span.start()); at >= 0; at = next("[", at + 1)) {
          if (isDate(at)) {
            found.add(at);
          }
        }
      }
      for (String mark : List.of(DIARY, CLOSED, CLOCK, STATE)) {
        for (int at = next(mark, span.start()); at >= 0; at = next(mark, at + 1)) {
          found.add(at);
        }
      }
      return found.build().sorted().distinct().toArray();
    }

    private int next(String mark, int from) {
      return text.indexOf(mark, from, span.end());
    }

    private boolean isDate(int at) {
      return at + 11 <= span.end()
          && isDigit(at + 1)
          && isDigit(at + 2)
          && isDigit(at + 3)
          && isDigit(at + 4)
          && text.charAt(at + 5) == '-'
          && isDigit(at + 6)
          && isDigit(at + 7)
          && text.charAt(at + 8) == '-'
          && isDigit(at + 9)
          && isDigit(at + 10);
    }

    private boolean isDigit(int at) {
      return text.charAt(at) >= '0' && text.charAt(at) <= '9';
    }

    private void readLine(int number, int[] places, int from, int to, DateContexts contexts) {
      int start = source.lineStart(number);
      String line = text.substring(start, source.lineContentEnd(number));
      if (contexts.isInSourceBlock(places[from]) || COMMENT.matcher(line).lookingAt()) {
        return;
      }
      logRecords
          .find(line)
          .forEach(record ->
              logs.add(
                  new Log(
                      dated(),
                      new Span(start + record.start(), start + record.end()),
                      record.kind(),
                      record.day(),
                      record.time())));
      Matcher range = (inactive ? ANY_RANGE : ACTIVE_RANGE).matcher(line);
      while (range.find()) {
        addRange(new Span(start + range.start(), start + range.end()), range);
      }
      if (line.startsWith(DIARY) || line.startsWith("&" + DIARY)) {
        // Nothing else on the line is a timestamp.
        diaryLines.add(diaryLine(new Span(start, start + line.length())));
      } else if (!isPlanning(number, line)) {
        for (int i = from; i < to; i++) {
          if (isOpening(text.charAt(places[i]))
              && contexts.isTimestamp(places[i])
              && !isInRange(line, places[i] - start)) {
            addPlain(places[i], start + line.length());
          }
        }
      }
    }

    private void addRange(Span place, Matcher range) {
      DateText first = DateText.read(range.group(1)).orElseThrow();
      DateText last = DateText.read(range.group(2)).orElseThrow();
      String firstText = "<" + range.group(1) + ">";
      String lastText = "<" + range.group(2) + ">";
      String headline = headline();
      boolean sameDay = first.dayWithTime() == last.dayWithTime();
      ranges.add(
          new Range(
              dated(),
              place,
              first.dayWithTime(),
              last.dayWithTime(),
              TimeText.find(sameDay ? firstText + "--" + lastText : firstText, headline),
              TimeText.find(lastText, headline),
              isInactive(place)));
    }

    private void addPlain(int place, int lineEnd) {
      int end = place + 1;
      while (end < lineEnd && text.charAt(end) != '>' && text.charAt(end) != ']') {
        end++;
      }
      if (text.startsWith("%", place + 1)) {
        int close = text.indexOf('>', place, lineEnd);
        if (close >= 0) {
          Span stamp = new Span(place, close + 1);
          plain.add(
              diaryStamp(stamp, Place.TIMESTAMP, TimeText.find(source.text(stamp), headline())));
        }
        return;
      }
      if (end == lineEnd) {
        return;
      }
      Span stamp = new Span(place, end + 1);
      String content = source.text(stamp);
      DateText date = DateText.read(content.substring(1)).orElseThrow();
      plain.add(
          new Plain(
              dated(),
              stamp,
              date.inCalendar() ? Optional.of(LocalDate.ofEpochDay(date.day())) : Optional.empty(),
              date.dayWithTime(),
              isInactive(stamp) ? Optional.empty() : Cookies.plainRepetition(date, content),
              TimeText.find(content, headline()),
              isInactive(stamp)));
    }

    /** The first bracket says it, also for a range that ends with another one. */
    private boolean isInactive(Span place) {
      return text.charAt(place.start()) == '[';
    }

    /** The line after the headline, if it starts with a planning keyword in any letter case. */
    private boolean isPlanning(int number, String line) {
      return number == info.line() + 1 && PLANNING_START.matcher(line).lookingAt();
    }
  }

  /**
   * Returns whether Emacs takes a timestamp for a part of a range. It tries a range at the bracket
   * of the timestamp and at the bracket before it.
   */
  private static boolean isInRange(String line, int at) {
    if (!line.contains("-<") && !line.contains("-[")) {
      return false;
    }
    int first = groupStart(line, at + 1);
    return reaches(line, first, at) || reaches(line, groupStart(line, groupEnd(line, first)), at);
  }

  /** Returns the end of the last run of brackets before an offset, or 0. */
  private static int groupEnd(String line, int offset) {
    int at = offset;
    while (at > 0 && !isOpening(line.charAt(at - 1))) {
      at--;
    }
    return at;
  }

  /** Returns the start of the run of brackets that ends at an offset. */
  private static int groupStart(String line, int offset) {
    int at = offset;
    while (at > 0 && isOpening(line.charAt(at - 1))) {
      at--;
    }
    return at;
  }

  private static boolean isOpening(char c) {
    return c == '<' || c == '[';
  }

  private static boolean reaches(String line, int from, int at) {
    Matcher range = ANY_RANGE.matcher(line).region(from, line.length());
    return range.lookingAt() && range.end() > at;
  }
}
