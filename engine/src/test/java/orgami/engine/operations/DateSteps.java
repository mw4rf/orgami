package orgami.engine.operations;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.operations.FeatureCases.FilesTranslation;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.Interval;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.TimestampNode;

/**
 * What the commands of Emacs that ask for a date, or change the one at the cursor, are here. The
 * keys typed at a prompt become the plain values that the interface of orgami would give.
 */
final class DateSteps {
  private static final Pattern STAMP =
      Pattern.compile("[<\\[]\\d{4}-\\d\\d-\\d\\d[^>\\]\\n]*[>\\]]");

  private DateSteps() {}

  /** {@code org-schedule} and {@code org-deadline}, read with the preferences of the case. */
  static FilesTranslation planned(PlanningKeyword which) {
    return (step, files) ->
        List.of(
            FileChange.onEntry(
                step.file(),
                files.entry(),
                planned(
                    which,
                    step,
                    files.file(),
                    files.entry(),
                    files.preferences().dates().preferFuture())));
  }

  /** A date, C-u, or C-u C-u. */
  private static Operation planned(
      PlanningKeyword which, Step step, OrgFile file, int entry, boolean preferFuture) {
    Object prefix =
        step.prefix().orElseGet(() -> step.has(0) ? step.arguments().getFirst() : List.of());
    if (prefix.equals(List.of(4L))) {
      return new RemoveDate(which, step.note());
    }
    Optional<DateStamp> old = lastStamp(which, file, entry);
    if (prefix.equals(List.of(16L))) {
      LocalDate from = date(typed(step.input().orElseThrow(), old));
      long days = ChronoUnit.DAYS.between(from, date(old.orElseThrow()));
      return new SetWarning(which, Math.toIntExact(Math.abs(days)));
    }
    if (!prefix.equals(List.of())) {
      throw new IllegalArgumentException("prefix " + prefix);
    }
    DateStamp stamp =
        step.input().isPresent()
            ? typed(
                old.isPresent()
                    ? step.input().get()
                    : withYear(step.input().get(), step.time().toLocalDate(), preferFuture),
                old)
            : read(step.text(1));
    return new SetDate(which, when(stamp), stamp.repeater(), stamp.delay(), step.note());
  }

  private static Optional<DateStamp> lastStamp(PlanningKeyword which, OrgFile file, int entry) {
    return file.document()
        .allEntries()
        .get(entry)
        .planning()
        .flatMap(line -> line.pair(which))
        .flatMap(pair -> pair.timestamp())
        .map(TimestampNode::value)
        .map(DateStamp.class::cast);
  }

  private static DateStamp read(String text) {
    String stamp = text.startsWith("<") ? text : "<" + text + ">";
    return (DateStamp) OrgTimestamp.parse(stamp).orElseThrow();
  }

  private static LocalDate date(DateStamp stamp) {
    return stamp.date().toLocalDate().orElseThrow();
  }

  static When when(DateStamp stamp) {
    return new When(stamp.date(), stamp.start(), stamp.end());
  }

  /**
   * Gives a month and a day typed alone, such as {@code 2-10}, the year that the prompt gives them
   * where there is no old date: that of today, or the next one if the day is past and {@code
   * org-read-date-prefer-future} is set. Other keys stay as they are.
   */
  private static String withYear(String keys, LocalDate today, boolean preferFuture) {
    Matcher typed = Pattern.compile("(\\d{1,2})-(\\d{1,2}) RET").matcher(keys);
    if (!typed.matches()) {
      return keys;
    }
    LocalDate day =
        LocalDate.of(
            today.getYear(), Integer.parseInt(typed.group(1)), Integer.parseInt(typed.group(2)));
    return (preferFuture && day.isBefore(today) ? day.plusYears(1) : day) + " RET";
  }

  /**
   * Returns what the keys give at the prompt, which proposes the old date and time.
   *
   * @return a date without cookies
   */
  private static DateStamp typed(String keys, Optional<DateStamp> old) {
    if (keys.equals("RET")) {
      return bare(old.orElseThrow(), 0);
    }
    if (keys.equals("S-<right> RET")) {
      return bare(old.orElseThrow(), 1);
    }
    Matcher text =
        Pattern.compile(
                "(?:C-a C-k )?(?:(\\d{4}-\\d\\d-\\d\\d))?(?: SPC )?"
                    + "(?:(\\d{1,2}):(\\d\\d)(?:\\+(\\d)|(-\\d{1,2}:\\d\\d))?)? RET")
            .matcher(keys);
    if (!text.matches()) {
      throw new IllegalArgumentException("keys " + keys);
    }
    String day = text.group(1) == null ? date(old.orElseThrow()).toString() : text.group(1);
    if (text.group(2) == null) {
      return read(day);
    }
    String start = text.group(2) + ":" + text.group(3);
    String end =
        text.group(4) == null
            ? Optional.ofNullable(text.group(5)).orElse("")
            : "-"
                + (Integer.parseInt(text.group(2)) + Integer.parseInt(text.group(4)))
                + ":"
                + text.group(3);
    return read(day + " " + start + end);
  }

  private static DateStamp bare(DateStamp old, int days) {
    return new DateStamp(
        true,
        OrgDate.of(date(old).plusDays(days)),
        Optional.empty(),
        old.start(),
        old.end(),
        Optional.empty(),
        Optional.empty(),
        "");
  }

  /** A timestamp around the cursor, and the part in which the cursor is. */
  private record Cursor(int at, String written, int inside) {}

  /** The text of {@code :at} is the first one in the entry: a neighbour may add another. */
  private static Cursor cursor(Step step, OrgFile file, int entry) {
    String at = step.at().orElseThrow();
    String own = ownText(file, entry);
    int found = own.indexOf(at.replace("|", ""));
    int cursor = found + at.indexOf('|');
    Matcher stamps = STAMP.matcher(own);
    while (found >= 0 && stamps.find()) {
      if (stamps.start() <= cursor && cursor < stamps.end()) {
        return new Cursor(stamps.start(), stamps.group(), cursor - stamps.start());
      }
    }
    throw new IllegalArgumentException("no timestamp at the cursor");
  }

  private static String ownText(OrgFile file, int entry) {
    SourceText source = file.document().source();
    Entry target = file.document().allEntries().get(entry);
    return source.text(target.ownSpan());
  }

  /** {@code org-timestamp-up-day}. */
  static Operation byDays(Step step, OrgFile file, int entry) {
    Cursor cursor = cursor(step, file, entry);
    return new MoveTimestamp(cursor.at(), cursor.written(), new DateMove.ByDays(times(step)));
  }

  private static int times(Step step) {
    return step.prefix().map(Long.class::cast).map(Math::toIntExact).orElse(1);
  }

  /** {@code org-timestamp-up} and {@code org-timestamp-down}: what changes is at the cursor. */
  static Operation byPart(int sign, Step step, OrgFile file, int entry) {
    Cursor cursor = cursor(step, file, entry);
    int by = sign * times(step);
    DateStamp stamp = (DateStamp) OrgTimestamp.parse(cursor.written()).orElseThrow();
    Matcher parts =
        Pattern.compile(".(\\d{4})-(\\d\\d)-(\\d\\d)[^\\d]*(?:(\\d+):(\\d+))?(?:-(\\d+):(\\d+))?.*")
            .matcher(cursor.written());
    if (!parts.matches()) {
      throw new IllegalArgumentException("timestamp");
    }
    int part = 1;
    while (parts.start(part) < 0 || cursor.inside() > parts.end(part)) {
      part++;
    }
    DateMove move =
        switch (part) {
          case 1, 2 -> {
            LocalDate old = date(stamp);
            // A day that the month does not have overflows into the next one.
            LocalDate first = old.withDayOfMonth(1).plusMonths(part == 1 ? 12L * by : by);
            LocalDate moved = first.plusDays(old.getDayOfMonth() - 1);
            yield new DateMove.ByDays((int) ChronoUnit.DAYS.between(old, moved));
          }
          case 3 -> new DateMove.ByDays(by);
          case 4 -> new DateMove.ByMinutes(60 * by);
          case 5 -> new DateMove.ByMinutes(minutes(step, sign, stamp.start().orElseThrow()));
          case 6, 7 -> {
            ClockTime end = stamp.end().orElseThrow();
            int minutes = end.toMinutes() + (part == 6 ? 60 * by : minutes(step, sign, end));
            yield new DateMove.Until(new ClockTime(minutes / 60, minutes % 60));
          }
          default -> throw new IllegalArgumentException("part " + part);
        };
    return new MoveTimestamp(cursor.at(), cursor.written(), move);
  }

  /** Without a number the minutes go to the next multiple of five. */
  private static int minutes(Step step, int sign, ClockTime time) {
    if (step.prefix().isPresent()) {
      return sign * times(step);
    }
    int past = time.minute() % 5;
    return sign > 0 ? 5 - past : past == 0 ? -5 : -past;
  }

  /** {@code org-timestamp} on a timestamp. */
  static Operation replaced(Step step, OrgFile file, int entry) {
    Cursor cursor = cursor(step, file, entry);
    DateStamp stamp =
        typed(
            step.input().orElseThrow(),
            OrgTimestamp.parse(cursor.written()).map(DateStamp.class::cast));
    return new MoveTimestamp(cursor.at(), cursor.written(), new DateMove.To(when(stamp)));
  }

  static List<FeatureCases.Sample> samples(PlanningKeyword which) {
    return List.of(
        (random, _, _) ->
            new SetDate(
                which, anyWhen(random), anyRepeater(random), anyDelay(random), anyNote(random)),
        (random, _, _) -> new RemoveDate(which, anyNote(random)),
        (random, _, _) -> new SetWarning(which, random.nextInt(40)));
  }

  /** One of the timestamps of the entry, wherever it is, or a place without one. */
  static Operation anyMove(Random random, OrgFile file, int entry) {
    List<Span> found =
        STAMP
            .matcher(ownText(file, entry))
            .results()
            .map(stamp -> new Span(stamp.start(), stamp.end()))
            .toList();
    DateMove move =
        switch (random.nextInt(6)) {
          case 0, 1 -> new DateMove.ByDays(random.nextInt(-400, 400));
          case 2 -> new DateMove.ByMinutes(random.nextInt(-3000, 3000));
          case 3 -> new DateMove.Until(anyTime(random));
          default -> new DateMove.To(anyWhen(random));
        };
    if (found.isEmpty()) {
      return new MoveTimestamp(random.nextInt(-1, 20), "<2026-01-05 Mon>", move);
    }
    Span stamp = found.get(random.nextInt(found.size()));
    String text = ownText(file, entry).substring(stamp.start(), stamp.end());
    return new MoveTimestamp(stamp.start(), text, move);
  }

  /** What orgami writes in place of the two expectations of a case. */
  static FeatureCases.Deviation writes(String defaults, String sample) {
    return new FeatureCases.Deviation(
        Map.of(
            "org-defaults", Map.of(OperationCase.INPUT, defaults),
            "sample-preferences", Map.of(OperationCase.INPUT, sample)),
        Optional.empty(),
        true);
  }

  static NoteInput anyNote(Random random) {
    return random.nextInt(4) == 0 ? F01Cases.anyNote(random) : new NoteInput.Unasked();
  }

  private static When anyWhen(Random random) {
    OrgDate date =
        random.nextInt(20) == 0
            ? new OrgDate(2026, 2, 30)
            : OrgDate.of(LocalDate.of(2026, 1, 1).plusDays(random.nextInt(-9000, 9000)));
    Optional<ClockTime> start =
        random.nextBoolean() ? Optional.of(anyTime(random)) : Optional.empty();
    Optional<ClockTime> end =
        start
            .filter(_ -> random.nextBoolean())
            .map(time -> new ClockTime(time.hour() + random.nextInt(4), 59 - random.nextInt(50)));
    return new When(date, start, end);
  }

  private static ClockTime anyTime(Random random) {
    return new ClockTime(random.nextInt(random.nextInt(10) == 0 ? 40 : 24), random.nextInt(60));
  }

  private static Optional<Repeater> anyRepeater(Random random) {
    Repeater.Kind[] kinds = Repeater.Kind.values();
    return random.nextInt(3) == 0
        ? Optional.of(
            new Repeater(
                kinds[random.nextInt(kinds.length)],
                anyInterval(random),
                random.nextInt(3) == 0 ? Optional.of(anyInterval(random)) : Optional.empty()))
        : Optional.empty();
  }

  private static Optional<Delay> anyDelay(Random random) {
    return random.nextInt(3) == 0
        ? Optional.of(new Delay(random.nextInt(4) == 0, anyInterval(random)))
        : Optional.empty();
  }

  private static Interval anyInterval(Random random) {
    Interval.Unit[] units = Interval.Unit.values();
    return new Interval(1 + random.nextInt(12), units[random.nextInt(units.length)]);
  }
}
