package orgami.app.write;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import orgami.app.write.DateChanges.Plan;
import orgami.app.write.DateChanges.Remark;
import orgami.app.write.DateDraft.Times;
import orgami.app.write.DateDraft.Wanted;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The place in a calendar where entries of a list are dropped, and what that makes of the scheduled
 * date of each: what the Schedule command does with the same date and times. Immutable, pure
 * computation.
 *
 * @param start the time of a place among the hours; without it, an entry keeps the times it has
 */
public record TimeBlock(LocalDate day, Optional<ClockTime> start) {
  private static final int DAY_MINUTES = 24 * 60;

  /** Org reads the hour of an end up to 29. */
  private static final int LAST_END = 30 * 60 - 1;

  private static final int STEP = 5;

  public TimeBlock {
    Objects.requireNonNull(day);
    Objects.requireNonNull(start);
  }

  /** Returns the minutes that the preferences give to what has no range, 0 for no end. */
  public static int addedMinutes(Preferences preferences) {
    return preferences.calendar().gestures().dropAddsEnd()
        ? preferences.agenda().defaultEventMinutes()
        : 0;
  }

  /**
   * Returns the times that an entry has there. A range keeps its length, and starts earlier if Org
   * could not write its end. What has no range gets one, which ends with the day at the latest.
   *
   * @param defaultLength the minutes given to what has no range; with 0, it has no end
   * @return nothing for an entry without a time that gets none
   */
  public Optional<Times> times(SelectedEntry entry, int defaultLength) {
    Optional<Times> old =
        DateChanges.planned(entry, PlanningKeyword.SCHEDULED)
            .flatMap(DateChanges::stamp)
            .flatMap(Times::of);
    if (start.isEmpty()) {
      return old;
    }
    int from = start.get().toMinutes();
    int length =
        old.flatMap(times -> times.end().map(end -> end.toMinutes() - times.start().toMinutes()))
            .orElse(0);
    if (length <= 0 && defaultLength == 0) {
      return Optional.of(new Times(clock(from), Optional.empty()));
    }
    if (length <= 0) {
      return Optional.of(times(from, Math.min(from + defaultLength, DAY_MINUTES)));
    }
    if (from + length > LAST_END) {
      from = Math.max(0, (LAST_END - length) / STEP * STEP);
    }
    return Optional.of(times(from, from + length));
  }

  private static Times times(int from, int to) {
    return new Times(clock(from), Optional.of(clock(to)));
  }

  private static ClockTime clock(int minutes) {
    return new ClockTime(minutes / 60, minutes % 60);
  }

  /** Schedules an entry there. The repetition and the delay stay as they are. */
  public Plan schedule(SelectedEntry entry, int defaultLength) {
    Wanted<Times> time =
        start.isEmpty() ? new Wanted.Own<>() : Wanted.of(times(entry, defaultLength));
    return DateChanges.set(
        entry,
        PlanningKeyword.SCHEDULED,
        new DateDraft(day, time, new Wanted.Own<>(), new Wanted.Own<>()));
  }

  /**
   * Returns what any other date would cost an entry although nobody asks for it. The Schedule
   * command warns of it before the user decides, which a drop cannot do.
   */
  public static Optional<Remark> loss(SelectedEntry entry) {
    // The day matters only in that it is another one.
    Optional<LocalDate> now =
        DateChanges.planned(entry, PlanningKeyword.SCHEDULED)
            .flatMap(DateChanges::stamp)
            .flatMap(stamp -> stamp.date().toLocalDate());
    LocalDate other = LocalDate.EPOCH.plusDays(now.equals(Optional.of(LocalDate.EPOCH)) ? 1 : 0);
    return new TimeBlock(other, Optional.empty()).schedule(entry, 1)
            instanceof DateChanges.Do(_, Optional<Remark> loss)
        ? loss
        : Optional.empty();
  }
}
