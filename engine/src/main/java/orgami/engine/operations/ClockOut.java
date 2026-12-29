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
 * the duration on its line, and a note below it if the user gives one.
 *
 * @param end when the clock stopped; empty for the time of the change. Not after that time
 * @param note asked for if the file has {@code #+STARTUP: lognoteclock-out}, written whenever it is
 *     given; an empty one writes nothing (oracle {@code clock-out-note-empty})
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
    LocalDateTime now = minute(situation.now());
    LocalDateTime stop = end.map(ClockOut::minute).orElse(now);
    if (stop.isBefore(clock.start())) {
      plan.refuse(Refusal.CLOCK_ENDS_BEFORE_START, offset);
    } else if (stop.isAfter(now)) {
      plan.refuse(Refusal.INVALID_TIME, offset);
    } else if (!stamps.canWriteDayNames()) {
      plan.refuse(Refusal.DAY_NAMES_MISSING, offset);
    }
    if (plan.isRefused()) {
      return plan.build();
    }
    if (note instanceof NoteInput.Unasked
        && StructureOptions.of(situation.file().document()).clockOutNote()) {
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

  static LocalDateTime minute(LocalDateTime time) {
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
    long minutes = Duration.between(clock.start(), minute(stop)).toMinutes();
    int end = clock.stamp().end();
    plan.withinLine(
        clock.index(),
        new Span(end, Lines.contentEnd(source, end)),
        "--"
            + stamps.inactive(stop).format()
            + String.format(Locale.ROOT, " => %2d:%02d", minutes / 60, minutes % 60));
  }
}
