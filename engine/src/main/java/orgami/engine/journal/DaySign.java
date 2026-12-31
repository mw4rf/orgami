package orgami.engine.journal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import orgami.engine.agenda.RangePart;
import orgami.orgcore.logbook.LogNote;

/**
 * Why a line is in the part of the day in which it stands, when its date does not say it. Every
 * number of days is 1 or more.
 */
public sealed interface DaySign {
  /**
   * There is nothing to add: the date is the day itself, a query found the entry, or the graph of a
   * habit says it. The kind of the {@link DayLine#item} tells a deadline from the rest.
   */
  record None() implements DaySign {}

  /** It was scheduled that many days before today. */
  record DaysLate(int days) implements DaySign {}

  /** Its deadline was that many days before today. */
  record DaysPast(int days) implements DaySign {}

  /** Its deadline comes in that many days. */
  record DaysLeft(int days) implements DaySign {}

  /** The day is one of a range of several. */
  record PartOfRange(RangePart part) implements DaySign {}

  /**
   * Its clock runs.
   *
   * @param minutes from the start until now, 0 for a clock that is ahead of the time
   */
  record Running(LocalDateTime since, long minutes) implements DaySign {}

  /**
   * Time was clocked on it.
   *
   * @param start as the clock line says, which may be on an earlier day
   * @param minutes those of the day only
   */
  record Clocked(LocalDateTime start, long minutes) implements DaySign {}

  /** It was closed; the line has the time. */
  record Closed() implements DaySign {}

  /**
   * Its keyword changed; the line has the time.
   *
   * @param from nothing if there was none, or if the record does not say it as Org does
   * @param to likewise, if there is none any more
   */
  record StateChanged(Optional<String> from, Optional<String> to) implements DaySign {
    /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "StateChanged[from=" + from.isPresent() + ", to=" + to.isPresent() + "]";
    }
  }

  /**
   * A note was added to its log; the line has the time.
   *
   * @param record gives the text, with the source of the file of the entry
   */
  record NoteTaken(LogNote record) implements DaySign {}

  /** It was left open in the note of an earlier day. */
  record LeftInNote(LocalDate day) implements DaySign {}
}
