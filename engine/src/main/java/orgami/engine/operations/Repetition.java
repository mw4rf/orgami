package orgami.engine.operations;

/** What becomes of the repeaters of an entry when its state is set (plan/FIDELITY.md, F02). */
public enum Repetition {
  /**
   * An entry that repeats and is completed goes on: its dates move and its state goes back. Asks
   * {@link Outcome.Question#MANY_REPETITIONS} if a date is ten steps or more behind.
   */
  CONTINUE,

  /** The same, however many steps it takes: the user has said yes to the question. */
  CONTINUE_FAR,

  /**
   * The entry does not repeat any more: each of its repeaters becomes one of zero, whatever the new
   * state, as {@code org-todo} does with the prefix argument -1.
   */
  END
}
