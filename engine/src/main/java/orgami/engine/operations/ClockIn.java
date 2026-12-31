package orgami.engine.operations;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.clock.RunningClock;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.text.SourceText;

/**
 * Starts a clock on an entry (plan/FIDELITY.md, F16), as {@code org-clock-in} does: a line {@code
 * CLOCK:} with the time, in the logbook or in the body.
 *
 * <p>One clock runs at a time. If there is one in the file already, the user says what becomes of
 * it. One in another file is stopped there by {@link ClockOut} or {@link ClockCancel}, in the first
 * of two requests that go together; this operation does not see it.
 *
 * @param answer what becomes of the clock that runs in the file
 */
public record ClockIn(Answer answer) implements Operation {
  public ClockIn {
    Objects.requireNonNull(answer);
  }

  /** What the user has said of a clock that runs. */
  public sealed interface Answer {
    /** Nothing yet: the operation asks if there is one. */
    record Unasked() implements Answer {}

    /**
     * It stops, as Emacs does with the clock that it started ({@code clock-switch-*}) and after the
     * answer {@code K} ({@code clock-in-dangling-kept}). If it is the one of the entry itself, and
     * no other end is given, it goes on (oracle {@code clock-same-entry-again}).
     */
    record Close(ClockOut stop) implements Answer {
      public Close {
        Objects.requireNonNull(stop);
      }

      /** It stops when the other one starts. */
      public Close() {
        this(new ClockOut(new NoteInput.Unasked()));
      }
    }

    /** Its line goes away (oracle {@code clock-in-dangling-cancelled}). */
    record Cancel() implements Answer {}

    /** Returns what is done to the clock that runs. */
    default Optional<Operation> operation() {
      return switch (this) {
        case Unasked _ -> Optional.empty();
        case Close(ClockOut stop) -> Optional.of(stop);
        case Cancel _ -> Optional.of(new ClockCancel());
      };
    }
  }

  @Override
  public String name() {
    return "clock-in";
  }

  /** The clock that runs may be anywhere. */
  @Override
  public Reach reach() {
    return answer instanceof Answer.Unasked ? Reach.ENTRY : Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    List<RunningClock> running = RunningClocks.of(FileOutline.of(situation.file()));
    if (running.isEmpty()) {
      return start(situation);
    }
    if (running.size() > 1) {
      return new Outcome.Refused(Refusal.SEVERAL_RUNNING_CLOCKS, running.get(1).stamp().start());
    }
    RunningClock old = running.getFirst();
    Optional<Operation> stop = answer.operation();
    if (stop.isEmpty()) {
      return new Outcome.NeedsInput(Outcome.Question.RUNNING_CLOCK);
    }
    if (old.index() == target
        && stop.get() instanceof ClockOut(Optional<LocalDateTime> end, _)
        && end.isEmpty()) {
      return new Outcome.NoChange();
    }
    PlanSequence sequence = new PlanSequence(situation);
    Outcome stopped = stop.get().plan(sequence.at(old.index()));
    if (stopped instanceof Outcome.NeedsInput) {
      return stopped;
    }
    sequence.add(stopped, old.stamp().start());
    if (!sequence.isRefused()) {
      int place = situation.file().document().allEntries().get(target).span().start();
      sequence.add(start(sequence.at(target)), place);
    }
    SourceText before = situation.file().document().source();
    // A line that goes away and comes back is no change.
    return sequence.document().source().text().equals(before.text()) && !sequence.isRefused()
        ? new Outcome.NoChange()
        : sequence.build();
  }

  private static Outcome start(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(target);
    FormatPreferences format = situation.preferences().format();
    Stamps stamps = new Stamps(format);
    if (!stamps.canWriteDayNames()) {
      plan.refuse(Refusal.DAY_NAMES_MISSING, entry.entry().span().start());
      return plan.build();
    }
    LocalDateTime start =
        ClockTimes.start(situation.now(), situation.preferences().clock().roundingMinutes());
    new Logbook(plan, target, new Metadata(plan, target, format.adaptIndentation()))
        .addClock("CLOCK: " + stamps.inactive(start).format(), ClockRules.of(entry));
    return plan.build();
  }
}
