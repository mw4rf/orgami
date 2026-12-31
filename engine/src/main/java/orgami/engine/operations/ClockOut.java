package orgami.engine.operations;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.clock.RunningClock;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Stops the clock of an entry (plan/FIDELITY.md, F16), as {@code org-clock-out} does: the end and
 * the duration on its line, and a note below it if the user gives one. The preferences may round
 * the end to some minutes, and have the line of a clock without duration removed, with the drawer
 * that it was alone in (oracle {@code clock-rounding-*}, {@code clock-out-zero-*}).
 *
 * @param end when the clock stopped, never rounded and not to come; empty for the time of the
 *     change
 * @param note asked for if the preferences or the {@code #+STARTUP:} line of the file say so,
 *     written whenever it is given; an empty one writes nothing (oracle {@code
 *     clock-out-note-empty}). There is none for a line that is removed.
 */
public record ClockOut(Optional<LocalDateTime> end, NoteInput note) implements Operation {
  public ClockOut {
    Objects.requireNonNull(end);
    Objects.requireNonNull(note);
  }

  /** The clock stops at the time of the change. */
  public ClockOut(NoteInput note) {
    this(Optional.empty(), note);
  }

  @Override
  public String name() {
    return "clock-out";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(target);
    Optional<RunningClock> found = running(plan, entry, target);
    if (found.isEmpty()) {
      return plan.build();
    }
    RunningClock clock = found.get();
    int offset = clock.stamp().start();
    FormatPreferences format = situation.preferences().format();
    Stamps stamps = new Stamps(format);
    LocalDateTime stop = end.map(ClockOut::minute).orElseGet(() -> now(situation));
    if (stop.isBefore(clock.start())) {
      plan.refuse(Refusal.CLOCK_ENDS_BEFORE_START, offset);
    } else if (end.isPresent() && stop.isAfter(minute(situation.now()))) {
      plan.refuse(Refusal.INVALID_TIME, offset);
    } else if (!stamps.canWriteDayNames()) {
      plan.refuse(Refusal.DAY_NAMES_MISSING, offset);
    }
    if (plan.isRefused()) {
      return plan.build();
    }
    if (isRemoved(clock, stop, situation)) {
      if (note instanceof NoteInput.Text) {
        plan.refuse(Refusal.NOTE_NOT_EXPECTED, offset);
      } else {
        remove(plan, clock, entry, situation);
      }
      return plan.build();
    }
    if (note instanceof NoteInput.Unasked
        && StructureOptions.of(situation.file().document())
            .clockOutNote()
            .orElse(situation.preferences().log().clockOutNote())) {
      return new Outcome.NeedsInput(Outcome.Question.CLOCK_NOTE);
    }
    close(plan, clock, stop, stamps);
    if (note instanceof NoteInput.Text(String text)) {
      new Logbook(plan, target, new Metadata(plan, target, format.adaptIndentation()))
          .addBelow(offset, LogText.clockNote(text));
    }
    return plan.build();
  }

  /** Returns the clock of an entry, or refuses if there is not one only. */
  static Optional<RunningClock> running(PlanBuilder plan, EntryInfo entry, int index) {
    List<RunningClock> running = RunningClocks.of(entry, index);
    if (running.size() == 1) {
      return Optional.of(running.getFirst());
    }
    if (running.isEmpty()) {
      plan.refuse(Refusal.NO_RUNNING_CLOCK, entry.entry().span().start());
    } else {
      plan.refuse(Refusal.SEVERAL_RUNNING_CLOCKS, running.get(1).stamp().start());
    }
    return Optional.empty();
  }

  /** Returns the end of a clock that stops at the time of the change. */
  static LocalDateTime now(Situation situation) {
    return ClockTimes.stop(situation.now(), situation.preferences().clock().roundingMinutes());
  }

  /** Whether the preferences want no line of a clock that ran less than a minute. */
  static boolean isRemoved(RunningClock clock, LocalDateTime stop, Situation situation) {
    return situation.preferences().clock().removeZero() && minutes(clock, stop) == 0;
  }

  /**
   * Removes the line of a clock. An empty drawer goes with it only if it is where the clocks of the
   * entry go (oracle {@code clock-out-zero-other-drawer}).
   */
  private static void remove(
      PlanBuilder plan, RunningClock clock, EntryInfo entry, Situation situation) {
    boolean adapts = situation.preferences().format().adaptIndentation();
    Optional<String> drawer = ClockRules.of(entry).drawer();
    new Logbook(plan, clock.index(), new Metadata(plan, clock.index(), adapts))
        .removeClock(
            clock.stamp().start(), name -> drawer.filter(name::equalsIgnoreCase).isPresent());
  }

  private static long minutes(RunningClock clock, LocalDateTime stop) {
    return Duration.between(clock.start(), minute(stop)).toMinutes();
  }

  private static LocalDateTime minute(LocalDateTime time) {
    return time.truncatedTo(ChronoUnit.MINUTES);
  }

  /**
   * Completes the line of a clock. The hours are not turned into days (oracle {@code
   * clock-out-over-midnight}), and blanks at the end of the line go away (oracle {@code
   * clock-out-by-hand-trailing-blanks}).
   *
   * @param stop not before the start
   */
  static void close(PlanBuilder plan, RunningClock clock, LocalDateTime stop, Stamps stamps) {
    SourceText source = plan.document().source();
    long minutes = minutes(clock, stop);
    int end = clock.stamp().end();
    plan.withinLine(
        clock.index(),
        new Span(end, Lines.contentEnd(source, end)),
        "--"
            + stamps.inactive(stop).format()
            + String.format(Locale.ROOT, " => %2d:%02d", minutes / 60, minutes % 60));
  }
}
