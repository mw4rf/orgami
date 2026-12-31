package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Decides which days a timeline asks for. Near an end of what it has, it asks for more; if there
 * was nothing in them, it does not go on by itself, as it would never end, but only when the user
 * goes on, and then by longer and longer steps.
 */
final class TimelineWindow {
  static final int LONGEST_STEP = 2 * 365;

  /** How many days are asked for at a time. */
  private int days = TimelinePeriod.STEP;

  /** One end of the days. */
  private final class End {
    private int step = days;

    /** Whether the last days asked for on this side had nothing. */
    private boolean quiet;

    void arrived(boolean nothing) {
      quiet = nothing;
      step = nothing ? Math.min(2 * step, Math.max(days, LONGEST_STEP)) : days;
    }
  }

  private Optional<TimelinePeriod> shown = Optional.empty();
  private Optional<TimelinePeriod> wanted = Optional.empty();
  private End start = new End();
  private End end = new End();

  /** Sets how many days are asked for at a time. If that is new, those shown count no more. */
  void setDays(int value) {
    if (value != days) {
      days = value;
      shown = Optional.empty();
      wanted = Optional.empty();
      start = new End();
      end = new End();
    }
  }

  /** Returns the days asked for last, which are those shown if no answer is awaited. */
  Optional<TimelinePeriod> wanted() {
    return wanted;
  }

  private boolean isWaiting() {
    return !wanted.equals(shown);
  }

  /** Returns what to ask for when an end is near. */
  Optional<TimelinePeriod> near(boolean nearStart, boolean nearEnd) {
    return ask(nearStart && !start.quiet, nearEnd && !end.quiet);
  }

  /** Returns what to ask for when the user is at an end and goes on. */
  Optional<TimelinePeriod> push(boolean atEnd) {
    return ask(!atEnd, atEnd);
  }

  private Optional<TimelinePeriod> ask(boolean before, boolean after) {
    if (shown.isEmpty() || isWaiting() || !before && !after) {
      return Optional.empty();
    }
    TimelinePeriod now = shown.get();
    wanted =
        Optional.of(
            new TimelinePeriod(
                before ? now.first().minusDays(start.step) : now.first(),
                after ? now.last().plusDays(end.step) : now.last()));
    return wanted;
  }

  /** Returns what to ask for to go to a day that is not one of those shown. */
  TimelinePeriod jump(LocalDate day) {
    TimelinePeriod period = TimelinePeriod.around(day, days);
    wanted = Optional.of(period);
    return period;
  }

  /** Takes note of what is shown now. An answer to an earlier question ends no wait. */
  void show(TimelineModel model) {
    TimelinePeriod now = model.period();
    if (shown.filter(now::contains).isPresent()) {
      TimelinePeriod before = shown.get();
      if (now.first().isBefore(before.first())) {
        start.arrived(model.from(before.first()) == 0);
      }
      if (now.last().isAfter(before.last())) {
        end.arrived(model.from(before.last().plusDays(1)) == model.days().size());
      }
    } else {
      start = new End();
      end = new End();
    }
    if (!isWaiting()) {
      wanted = Optional.of(now);
    }
    shown = Optional.of(now);
  }
}
