package orgami.app.calendar;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;
import orgami.app.model.DayMarks;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.SidebarPreferences.MonthMark;

/**
 * Finds the marks of the days in sight, off the JavaFX thread, and gives them to what draws them.
 * One for each month or row. Used on the JavaFX Application Thread.
 */
public final class DayMarker {
  /** The marks that a day may have, all of them. */
  public static final Set<MonthMark> ALL = Set.copyOf(EnumSet.allOf(MonthMark.class));

  /**
   * What the marks follow, besides the days.
   *
   * @param closed whether an entry counts on the day it was closed too
   * @param wanted the marks that are looked for
   */
  public record Source(SessionState state, Filter filter, boolean closed, Set<MonthMark> wanted) {
    /** Does not print the state. */
    @Override
    public String toString() {
      return "Source" + wanted;
    }
  }

  private record Asked(LocalDate first, LocalDate last, Source source) {}

  private final Background.Slot slot;
  private final Consumer<DayMarks> show;
  private final Consumer<Throwable> failed;
  private Asked asked;
  private boolean busy;

  /**
   * @param show is given the marks, whatever they were before
   * @param failed is told what went wrong; the marks stay as they were
   */
  public DayMarker(Background background, Consumer<DayMarks> show, Consumer<Throwable> failed) {
    this.slot = background.slot();
    this.show = show;
    this.failed = failed;
  }

  /** Looks for the marks of some days, unless it has done so for the same source. */
  public void mark(LocalDate first, LocalDate last, Source source) {
    Asked wanted = new Asked(first, last, source);
    if (wanted.equals(asked)) {
      return;
    }
    asked = wanted;
    busy = true;
    slot.submit(
        () ->
            MarkedDays.marks(
                first, last, source.filter(), source.state(), source.closed(), source.wanted()),
        marks -> {
          busy = false;
          show.accept(marks);
        },
        failure -> {
          busy = false;
          failed.accept(failure);
        });
  }

  /** Whether the marks that were asked for last are given. */
  public boolean isReady() {
    return !busy;
  }

  /** Drops the marks that are awaited. */
  public void cancel() {
    slot.cancel();
    busy = false;
    asked = null;
  }
}
