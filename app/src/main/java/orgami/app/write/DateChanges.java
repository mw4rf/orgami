package orgami.app.write;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import orgami.app.write.DateDraft.Times;
import orgami.engine.operations.DateMove;
import orgami.engine.operations.MoveTimestamp;
import orgami.engine.operations.RemoveDate;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.SetWarning;
import orgami.engine.operations.When;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.Interval;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TimestampNode;

/**
 * Finds the operation that gives a date the form that the user wants (plan/FIDELITY.md, F05 to
 * F07). It writes no timestamp and chooses among the commands of Org only: what none of them does
 * is told, and not made out of several.
 */
public final class DateChanges {
  private static final long DAY = 24 * 60;

  private DateChanges() {}

  /** What becomes of a wish. */
  public sealed interface Plan {}

  /** The date is so already: nothing is written, nor recorded. */
  public record Same() implements Plan {}

  /**
   * One operation does it.
   *
   * @param loss what goes away with the old date although the user has not asked for it
   */
  public record Do(Change change, Optional<Remark> loss) implements Plan {}

  /** No operation does it. */
  public record Impossible(Remark reason) implements Plan {}

  /** What the user is told of a wish. */
  public enum Remark {
    /** Org has no command that takes the last cookie away and leaves the date. */
    LAST_COOKIE,
    /** Org would write the repeater and lose the delay. */
    DELAY_NOT_WRITTEN,
    INVALID_TIME,
    /** The date is not in the calendar, or would leave it. */
    NO_SUCH_DAY,
    COOKIE_LOST,
    RANGE_LOST,
    HABIT_LOST;

    public String key() {
      return "popover.date.remark." + name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  /** Returns the timestamp of a planned date, as the operations read it. */
  public static Optional<OrgTimestamp> planned(SelectedEntry entry, PlanningKeyword which) {
    return node(entry, which).map(TimestampNode::value);
  }

  private static Optional<TimestampNode> node(SelectedEntry entry, PlanningKeyword which) {
    return entry
        .info()
        .entry()
        .planning()
        .flatMap(line -> line.pair(which))
        .flatMap(PlanningPair::timestamp);
  }

  /** Returns the date of a timestamp, the first one of a range. */
  public static Optional<DateStamp> stamp(OrgTimestamp timestamp) {
    return switch (timestamp) {
      case DateStamp stamp -> Optional.of(stamp);
      case DateRange range -> Optional.of(range.start());
      case DiarySexp _ -> Optional.empty();
    };
  }

  /** Whether the date of an entry has a repeater or a delay, one of which stays. */
  public static boolean hasCookie(DateStamp stamp) {
    return stamp.repeater().isPresent() || stamp.delay().isPresent();
  }

  /** Schedules an entry or gives it a deadline. */
  public static Plan set(SelectedEntry entry, PlanningKeyword which, DateDraft wish) {
    Optional<OrgTimestamp> old = planned(entry, which);
    Optional<DateStamp> stamp = old.flatMap(DateChanges::stamp);
    DateDraft draft = wish;
    if (wish.shift().isPresent()) {
      if (old.isEmpty()) {
        // There is nothing to move.
        return new Same();
      }
      Optional<LocalDate> day =
          stamp
              .flatMap(value -> value.date().toLocalDate())
              .map(wish.shift().get()::from)
              .filter(DateDraft::isWritable);
      if (day.isEmpty()) {
        return new Impossible(Remark.NO_SUCH_DAY);
      }
      draft = wish.at(day.get());
    }
    Optional<Repeater> oldRepeater = stamp.flatMap(DateStamp::repeater);
    Optional<Delay> oldDelay = stamp.flatMap(DateStamp::delay);
    Optional<Repeater> repeater = draft.repeater().over(oldRepeater);
    Optional<Delay> delay = draft.delay().over(oldDelay);
    When when = draft.when(stamp.flatMap(Times::of));
    boolean sameWhen = stamp.filter(value -> when(value).equals(when)).isPresent();
    boolean sameCookies = repeater.equals(oldRepeater) && delay.equals(oldDelay);
    if (sameWhen && sameCookies) {
      return new Same();
    }
    if (when.defect().isPresent()) {
      return new Impossible(Remark.INVALID_TIME);
    }
    Optional<Remark> range = old.filter(DateRange.class::isInstance).map(_ -> Remark.RANGE_LOST);
    if (sameCookies) {
      // The operation keeps the old ones, as far as Org does.
      boolean loses =
          node(entry, which)
              .map(node -> entry.file().document().source().text(node.span()))
              .filter(text -> !SetDate.keepsCookies(text))
              .isPresent();
      return set(
          entry,
          which,
          when,
          Optional.empty(),
          Optional.empty(),
          range.or(() -> loses ? Optional.of(Remark.COOKIE_LOST) : Optional.empty()));
    }
    if (repeater.isEmpty() && delay.isEmpty()) {
      return new Impossible(Remark.LAST_COOKIE);
    }
    if (sameWhen
        && range.isEmpty()
        && repeater.equals(oldRepeater)
        && delay.filter(DateChanges::isInDays).isPresent()
        && oldDelay.filter(Delay::firstOnly).isEmpty()) {
      // Org changes this cookie where it is, and records nothing.
      return new Do(
          Change.of(entry, new SetWarning(which, delay.get().interval().amount())),
          Optional.empty());
    }
    if (repeater.isPresent() && delay.isPresent() && !fitTogether(repeater.get(), delay.get())) {
      return new Impossible(Remark.DELAY_NOT_WRITTEN);
    }
    return set(entry, which, when, repeater, delay, range);
  }

  private static Plan set(
      SelectedEntry entry,
      PlanningKeyword which,
      When when,
      Optional<Repeater> repeater,
      Optional<Delay> delay,
      Optional<Remark> loss) {
    return new Do(
        new Change(entry, answers -> new SetDate(which, when, repeater, delay, answers.note())),
        loss);
  }

  private static boolean isInDays(Delay delay) {
    return !delay.firstOnly() && delay.interval().unit() == Interval.Unit.DAY;
  }

  /**
   * Whether Org sees both cookies of a date that it sets (oracle {@code
   * schedule-change-both-cookies}, {@code schedule-change-first-delay}, {@code
   * schedule-change-habit-delay}).
   */
  private static boolean fitTogether(Repeater repeater, Delay delay) {
    return repeater.limit().isEmpty() && !delay.firstOnly();
  }

  /** Removes a planned date. */
  public static Change remove(SelectedEntry entry, PlanningKeyword which) {
    return new Change(entry, answers -> new RemoveDate(which, answers.note()));
  }

  /**
   * Changes a timestamp where it is. Its cookies stay as they are: no command changes them. Of a
   * range across days, both dates move by as many days, and the times stay.
   */
  public static Plan move(SelectedEntry entry, DateEditor.Timestamp target, DateDraft draft) {
    OrgTimestamp old = OrgTimestamp.parse(target.written()).orElseThrow();
    DateStamp stamp = stamp(old).orElseThrow();
    Optional<LocalDate> day = stamp.date().toLocalDate();
    When when = draft.when(Times.of(stamp));
    boolean sameTimes =
        old instanceof DateRange
            || stamp.start().equals(when.start()) && stamp.end().equals(when.end());
    if (sameTimes && day.isPresent()) {
      int days = (int) ChronoUnit.DAYS.between(day.get(), draft.day());
      return days == 0 ? new Same() : move(entry, target, new DateMove.ByDays(days), false);
    }
    if (when.defect().isPresent()) {
      return new Impossible(Remark.INVALID_TIME);
    }
    if (day.isPresent() && stamp.start().isPresent() && when.start().isPresent()) {
      ClockTime before = stamp.start().get();
      ClockTime after = when.start().get();
      if (day.get().equals(draft.day())
          && before.equals(after)
          && stamp.end().isPresent()
          && when.end().isPresent()) {
        return move(entry, target, new DateMove.Until(when.end().get()), false);
      }
      int later = after.toMinutes() - before.toMinutes();
      Optional<Integer> end = stamp.end().map(time -> time.toMinutes() + later);
      if (end.equals(when.end().map(ClockTime::toMinutes))
          && end.filter(minutes -> minutes >= DAY).isEmpty()) {
        long minutes = DAY * ChronoUnit.DAYS.between(day.get(), draft.day()) + later;
        if (Math.abs(minutes) <= Integer.MAX_VALUE) {
          return move(entry, target, new DateMove.ByMinutes((int) minutes), false);
        }
      }
    }
    return move(
        entry,
        target,
        new DateMove.To(when),
        stamp.repeater().filter(repeater -> repeater.limit().isPresent()).isPresent());
  }

  private static Plan move(
      SelectedEntry entry, DateEditor.Timestamp target, DateMove move, boolean losesHabit) {
    return new Do(
        Change.of(entry, new MoveTimestamp(target.at(), target.written(), move)),
        losesHabit ? Optional.of(Remark.HABIT_LOST) : Optional.empty());
  }

  private static When when(DateStamp stamp) {
    return new When(stamp.date(), stamp.start(), stamp.end());
  }
}
