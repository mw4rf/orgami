package orgami.app.calendar;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.app.model.DateWords;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.DateMove;
import orgami.engine.operations.MoveTimestamp;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.When;
import orgami.engine.view.AgendaItem;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;

/**
 * The date that puts an item in the calendar, what can be done to it there, and the operation that
 * does it (plan/FIDELITY.md, F07): a scheduled date or a deadline is set again, which Emacs may
 * record; a timestamp or a range of the text is changed where it is. No text is made here. For one
 * item, immutable.
 */
final class MovableDate {
  /** Why the date cannot be changed in the calendar, by its nature and not that of its file. */
  enum Obstacle {
    /** Only the date itself moves, and its repeats with it. */
    REPEAT,
    /** An expression of the diary gives its days; to change it is to write another one. */
    COMPUTED,
    /** It is there because the entry was closed, and not because of a date that one could plan. */
    LOG_RECORD,
    /** It names the day, and plans nothing: a change to it would alter a record. */
    INACTIVE,
    /** It is there because it is in the note of the day, and has no date. */
    OF_NOTE,
    /** Emacs removes {@code CLOSED} when it sets a date: a drag must not. */
    CLOSED,
    /** The range has no length that could be kept. */
    END_BEFORE_START,
    /** Something in the timestamp, or a second one of its kind, that an operation refuses. */
    UNUSUAL;

    String key() {
      return "calendar.move." + name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  private static final int HOURS_OF_DAY = 24;

  /** Between two timestamps; the operations refuse other dashes, which the agenda accepts. */
  private static final Pattern RANGE = Pattern.compile("(?<=>)--(?=<)");

  private final SelectedEntry entry;
  private final AgendaItem reason;

  /** One timestamp, or the two of a range, as written. */
  private final List<String> texts;

  private final List<DateStamp> stamps = new ArrayList<>();
  private final Optional<Obstacle> obstacle;

  MovableDate(GridItem item) {
    EntryInfo info = item.row().entry();
    entry = new SelectedEntry(info);
    reason = item.reason();
    String written = info.file().document().source().text(reason.span());
    texts = List.of(RANGE.split(written));
    obstacle = item.isRepeat() ? Optional.of(Obstacle.REPEAT) : findObstacle();
  }

  private Optional<Obstacle> findObstacle() {
    if (reason.isComputed()) {
      return Optional.of(Obstacle.COMPUTED);
    }
    if (CalendarItems.isClosed(reason)) {
      return Optional.of(Obstacle.LOG_RECORD);
    }
    if (CalendarItems.isInactive(reason)) {
      return Optional.of(Obstacle.INACTIVE);
    }
    if (CalendarItems.isOfNote(reason)) {
      return Optional.of(Obstacle.OF_NOTE);
    }
    for (String text : texts) {
      if (!(OrgTimestamp.parse(text).orElse(null) instanceof DateStamp stamp)
          || !stamp.rest().isEmpty()
          || stamp.date().toLocalDate().isEmpty()
          || stamp.start().filter(time -> time.hour() >= HOURS_OF_DAY).isPresent()) {
        return Optional.of(Obstacle.UNUSUAL);
      }
      stamps.add(stamp);
    }
    if (planned().isPresent()) {
      List<PlanningKeyword> kinds =
          entry.info().entry().planning().stream()
              .flatMap(line -> line.pairs().stream())
              .map(PlanningPair::keyword)
              .toList();
      if (kinds.contains(PlanningKeyword.CLOSED)) {
        return Optional.of(Obstacle.CLOSED);
      }
      if (isRange() || kinds.stream().filter(planned().get()::equals).count() != 1) {
        return Optional.of(Obstacle.UNUSUAL);
      }
    }
    return written()
        .filter(slot -> slot.end().filter(end -> !end.isAfter(slot.start())).isPresent())
        .map(_ -> Obstacle.END_BEFORE_START);
  }

  SelectedEntry entry() {
    return entry;
  }

  Optional<Obstacle> obstacle() {
    return obstacle;
  }

  /** Returns what the planning line calls the date, if it is there. */
  private Optional<PlanningKeyword> planned() {
    return switch (reason.kind()) {
      case SCHEDULED -> Optional.of(PlanningKeyword.SCHEDULED);
      case DEADLINE -> Optional.of(PlanningKeyword.DEADLINE);
      default -> Optional.empty();
    };
  }

  private boolean isRange() {
    return texts.size() > 1;
  }

  /**
   * Returns when it is, as the timestamps say it: nothing if they have no time. The agenda also
   * finds a time in the title, which no operation on dates changes.
   */
  Optional<Slot> written() {
    DateStamp first = stamps.getFirst();
    if (first.start().isEmpty()) {
      return Optional.empty();
    }
    if (!isRange()) {
      return Optional.of(
          new Slot(at(first, first.start().get()), first.end().map(end -> at(first, end))));
    }
    DateStamp last = stamps.getLast();
    return last.start().isEmpty() || first.end().isPresent() || last.end().isPresent()
        ? Optional.empty()
        : Optional.of(
            new Slot(at(first, first.start().get()), Optional.of(at(last, last.start().get()))));
  }

  private static LocalDateTime at(DateStamp stamp, ClockTime time) {
    return stamp.date().toLocalDate().orElseThrow().atStartOfDay().plusMinutes(time.toMinutes());
  }

  /**
   * Returns the last minute at which it may end, from the midnight before its start: Org reads the
   * hours of one timestamp up to 29. The end of a range of dates has a date of its own.
   */
  long lastEnd() {
    return isRange() ? Integer.MAX_VALUE : 30 * 60 - 1;
  }

  /** Returns the time to show for a place that is not in the file yet. */
  String time(Slot slot, DateWords words) {
    return words.time(clock(minuteOfDay(slot.start())), slot.end().map(_ -> end(slot)));
  }

  private ClockTime end(Slot slot) {
    return isRange() ? clock(minuteOfDay(slot.end().orElseThrow())) : clock(slot.endMinutes());
  }

  private static ClockTime clock(int minutes) {
    return new ClockTime(minutes / 60, minutes % 60);
  }

  private static int minuteOfDay(LocalDateTime time) {
    return time.getHour() * 60 + time.getMinute();
  }

  /** Whether another item is there because of the same text of the same date. */
  boolean isSameDateAs(MovableDate other) {
    return reason.kind() == other.reason.kind()
        && reason.day().equals(other.reason.day())
        && texts.equals(other.texts)
        && reason.span().start() - entryStart() == other.reason.span().start() - other.entryStart();
  }

  // --- Operations --------------------------------------------------------------

  /**
   * Returns the change that takes the item from one place to another. Of the two, the days alone
   * count if there is no {@link #written} time.
   */
  Change change(Slot from, Slot to) {
    long minutes = Duration.between(from.start(), to.start()).toMinutes();
    boolean asLong = from.isAsLongAs(to);
    if (asLong && from.start().toLocalTime().equals(to.start().toLocalTime())) {
      int days = Math.toIntExact(Duration.between(from.start(), to.start()).toDays());
      return planned()
          .map(kind -> set(kind, onAnotherDay(days)))
          .orElseGet(() -> move(0, String.join("--", texts), new DateMove.ByDays(days)));
    }
    if (planned().isPresent()) {
      return set(planned().get(), when(to));
    }
    if (isRange()) {
      if (asLong) {
        return move(0, String.join("--", texts), byMinutes(minutes));
      }
      return minutes != 0
          ? move(0, texts.getFirst(), byMinutes(minutes))
          : move(
              texts.getFirst().length() + 2,
              texts.getLast(),
              byMinutes(
                  Duration.between(from.end().orElseThrow(), to.end().orElseThrow()).toMinutes()));
    }
    // Past midnight, these two write another end than the one that keeps the length.
    if (asLong && from.endsBeforeMidnight() && to.endsBeforeMidnight()) {
      return move(0, texts.getFirst(), byMinutes(minutes));
    }
    return move(
        0,
        texts.getFirst(),
        minutes == 0 && from.end().isPresent()
            ? new DateMove.Until(end(to))
            : new DateMove.To(when(to)));
  }

  private static DateMove byMinutes(long minutes) {
    return new DateMove.ByMinutes(Math.toIntExact(minutes));
  }

  private When onAnotherDay(int days) {
    DateStamp stamp = stamps.getFirst();
    LocalDate day = stamp.date().toLocalDate().orElseThrow().plusDays(days);
    return new When(OrgDate.of(day), stamp.start(), stamp.end());
  }

  private When when(Slot slot) {
    return new When(
        OrgDate.of(slot.start().toLocalDate()),
        Optional.of(clock(minuteOfDay(slot.start()))),
        slot.end().map(_ -> end(slot)));
  }

  /** The preferences may want a note, which the writer asks for. */
  private Change set(PlanningKeyword kind, When when) {
    return new Change(
        entry,
        answers -> new SetDate(kind, when, Optional.empty(), Optional.empty(), answers.note()));
  }

  private Change move(int offset, String written, DateMove move) {
    int at = reason.span().start() - entryStart() + offset;
    return Change.of(entry, new MoveTimestamp(at, written, move));
  }

  private int entryStart() {
    return entry.info().entry().span().start();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "MovableDate[" + reason + "]";
  }
}
