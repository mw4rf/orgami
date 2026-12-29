package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.preferences.LogRecordKind;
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
   */
  record Planned(
      DatedEntry entry,
      Span span,
      boolean deadline,
      long day,
      Optional<Repetition> repetition,
      OptionalInt cookie,
      Optional<TimeOfDay> time)
      implements DateSource {}

  /**
   * A timestamp of the title or the body.
   *
   * @param written the date as written; nothing if it is not in the calendar
   * @param day the date that Emacs gives for its repeats
   */
  record Plain(
      DatedEntry entry,
      Span span,
      Optional<LocalDate> written,
      long day,
      Optional<Repetition> repetition,
      Optional<TimeOfDay> time)
      implements DateSource {}

  /** Two dates joined by dashes. */
  record Range(
      DatedEntry entry,
      Span span,
      long first,
      long last,
      Optional<TimeOfDay> firstTime,
      Optional<TimeOfDay> lastTime)
      implements DateSource {}

  /** A record of what was done on a day. */
  record Log(DatedEntry entry, Span span, LogRecordKind kind, long day, Optional<TimeOfDay> time)
      implements DateSource {}
}
