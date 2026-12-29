package orgami.engine.operations;

/**
 * A change that the user asks for. Its arguments are the components of the class.
 *
 * <p>Pure and total: the same situation gives the same outcome, nothing is read from the clock, the
 * disk or the system settings, and what a user can ask by mistake is an {@link Outcome}, never an
 * exception. Immutable.
 */
public interface Operation {
  /** Which entries a change may touch, besides the statistics cookies of the ancestors. */
  enum Reach {
    /** The own text of the entry of the situation. */
    ENTRY,
    /** That entry and those it contains. */
    SUBTREE,
    /** Any part of the file: no entry is designated. */
    WHOLE_FILE
  }

  /**
   * Returns the name of this kind of change in the journal and the log: a verb and its object, such
   * as {@code set-state}, in lower-case letters and hyphens.
   *
   * <p>It is a constant. It never depends on the arguments, which hold text of the user, and never
   * changes once released, since old journals have it. A record must therefore have no component
   * called {@code name}: its value would become the name of the operation.
   */
  String name();

  /** Returns what the gate may let this operation change. */
  default Reach reach() {
    return Reach.ENTRY;
  }

  /**
   * Returns whether this is an operation that adds to archive files, which are read-only for all
   * the others (DEC-029). It then reaches the {@link Reach#WHOLE_FILE}, and may write the other
   * files too: the user archives where they want.
   */
  default boolean writesArchives() {
    return false;
  }

  /**
   * Computes the change.
   *
   * @throws IllegalArgumentException if the operation needs an entry and the situation has none
   */
  Outcome plan(Situation situation);
}
