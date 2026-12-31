package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import orgami.engine.agenda.UnevaluatedDate.Place;
import orgami.engine.preferences.LogRecordKind;
import orgami.orgcore.diary.DateOrder;
import orgami.orgcore.diary.DiaryExpression;
import orgami.orgcore.diary.DiaryRule;
import orgami.orgcore.text.Span;

/** Something in a file that puts its entry on days of the agenda. Days count from 1970-01-01. */
sealed interface DateSource {
  DatedEntry entry();

  /** Returns where the timestamp or the record is. */
  Span span();

  /**
   * The timestamp of {@code SCHEDULED} or {@code DEADLINE}.
   *
   * @param day the date, on which nothing depends but itself when the timestamp is repeated
   * @param cookie the days of the cookie {@code -3d}
   * @param beside for a deadline, the scheduled date of the entry
   * @param habit what a scheduled date is the date of, if Org reads the entry as a habit
   */
  record Planned(
      DatedEntry entry,
      Span span,
      boolean deadline,
      long day,
      Optional<Repetition> repetition,
      OptionalInt cookie,
      Optional<TimeOfDay> time,
      Optional<Beside> beside,
      Optional<Habit> habit)
      implements DateSource {}

  /**
   * The timestamp of {@code SCHEDULED} of an entry with a deadline. An inactive one counts too.
   *
   * @param day nothing for an expression of the diary
   */
  record Beside(OptionalLong day) {}

  /**
   * A timestamp of the title or the body.
   *
   * @param written the date as written; nothing if it is not in the calendar
   * @param day the date that Emacs gives for its repeats
   * @param inactive whether it is in square brackets; it has no repeats then
   */
  record Plain(
      DatedEntry entry,
      Span span,
      Optional<LocalDate> written,
      long day,
      Optional<Repetition> repetition,
      Optional<TimeOfDay> time,
      boolean inactive)
      implements DateSource {}

  /**
   * Two dates joined by dashes.
   *
   * @param inactive whether the first one is in square brackets
   */
  record Range(
      DatedEntry entry,
      Span span,
      long first,
      long last,
      Optional<TimeOfDay> firstTime,
      Optional<TimeOfDay> lastTime,
      boolean inactive)
      implements DateSource {}

  /** A record of what was done on a day. */
  record Log(DatedEntry entry, Span span, LogRecordKind kind, long day, Optional<TimeOfDay> time)
      implements DateSource {}

  /**
   * An expression of the Emacs diary.
   *
   * @param expression nothing if it is not one of those that are read
   * @param text what follows it on its line; empty for a timestamp
   * @param time the time of a timestamp; that of a line is in the text of each day
   */
  record Diary(
      DatedEntry entry,
      Span span,
      Place place,
      Optional<DiaryExpression> expression,
      String text,
      Optional<TimeOfDay> time)
      implements DateSource {
    /** Returns the days, or nothing if only Emacs knows them. */
    Optional<DiaryRule> rule(DateOrder order) {
      return expression.flatMap(read -> read.rule(order, text));
    }

    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Diary[place=" + place + ", span=" + span + "]";
    }
  }
}
