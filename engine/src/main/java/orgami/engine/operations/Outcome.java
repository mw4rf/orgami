package orgami.engine.operations;

import java.util.Objects;
import orgami.orgcore.edit.EditPlan;

/** What an {@link Operation} answers. */
public sealed interface Outcome {
  /**
   * The change, for the text of the situation and no other. It has at least one edit.
   *
   * @param plan a claim, which the gate of the store checks
   */
  record Planned(EditPlan plan) implements Outcome {
    public Planned {
      Objects.requireNonNull(plan);
    }

    /** Describes the size only: a plan holds file content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Planned[edits=" + plan.edits().size() + "]";
    }
  }

  /** The file already is as asked. Nothing is to be written, not even a missing final newline. */
  record NoChange() implements Outcome {}

  /** The change cannot be computed before the user has answered; then the operation runs again. */
  record NeedsInput(Question question) implements Outcome {
    public NeedsInput {
      Objects.requireNonNull(question);
    }
  }

  /**
   * The change is not possible, and nothing is to be written.
   *
   * @param reason why
   * @param offset where in the text of the situation, in UTF-16 units
   */
  record Refused(Refusal reason, int offset) implements Outcome {
    public Refused {
      Objects.requireNonNull(reason);
      if (offset < 0) {
        throw new IllegalArgumentException("not an offset: " + offset);
      }
    }
  }

  /** What an operation can ask. */
  enum Question {
    /** The note that the user adds by itself. */
    NOTE,
    /** The note of a state change, as the mark {@code @} of a keyword wants it. */
    STATE_NOTE,
    /** The note of a completion, as {@code log.done = "note"} wants it. */
    CLOSING_NOTE,
    /** The note of a new or removed scheduled date, as {@code log.reschedule = "note"} wants it. */
    SCHEDULE_NOTE,
    /** The note of a new or removed deadline, as {@code log.redeadline = "note"} wants it. */
    DEADLINE_NOTE,
    /** The note of a refiled entry, as {@code #+STARTUP: lognoterefile} wants it. */
    REFILE_NOTE,
    /** The note of a clock that stops, as {@code #+STARTUP: lognoteclock-out} wants it. */
    CLOCK_NOTE,
    /** What to do with the clock that already runs in the file: see {@link ClockIn.Answer}. */
    RUNNING_CLOCK,
    /**
     * Whether an entry that repeats is to go on although a date is ten steps or more behind: yes is
     * {@link Repetition#CONTINUE_FAR}, no is to leave the entry as it is.
     */
    MANY_REPETITIONS
  }
}
