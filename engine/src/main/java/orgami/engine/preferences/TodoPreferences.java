package orgami.engine.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Section {@code todo}: the task keywords.
 *
 * @param sequences at least one; no word appears twice in all of them
 * @param keywords the settings of the words that have some, in the order of the file
 * @param enforceDependencies as {@code org-enforce-todo-dependencies}: whether an entry has to wait
 *     for those below it, and for those before it under a parent with {@code ORDERED}
 * @param enforceCheckboxDependencies as {@code org-enforce-todo-checkbox-dependencies}: whether it
 *     has to wait for its checkboxes
 * @param repeatToState as {@code org-todo-repeat-to-state}: the state of a repeating entry once it
 *     has been completed, if a property of the entry does not say it
 */
public record TodoPreferences(
    List<Sequence> sequences,
    Map<String, Keyword> keywords,
    boolean enforceDependencies,
    boolean enforceCheckboxDependencies,
    RepeatToState repeatToState) {
  public static final TodoPreferences DEFAULTS =
      new TodoPreferences(
          List.of(new Sequence(SequenceType.SEQUENCE, List.of("TODO"), List.of("DONE"))),
          Map.of(),
          false,
          false,
          new RepeatToState.First());

  public TodoPreferences {
    sequences = List.copyOf(sequences);
    keywords = Copies.ordered(keywords);
  }

  /** Returns the settings of a word; Org's defaults when it has none. */
  public Keyword keyword(String word) {
    return keywords.getOrDefault(word, Keyword.DEFAULTS);
  }

  /** The state in which a repeating entry starts again. */
  public sealed interface RepeatToState {
    /** The first one of its sequence; of a set of types, the one it had. */
    record First() implements RepeatToState {}

    /** The one it had. */
    record Previous() implements RepeatToState {
      /** What the file says for it; no keyword of that name can be given. */
      public static final String WORD = "previous";
    }

    /** Always the same one, in the files that have it; elsewhere as {@link First}. */
    record Named(String keyword) implements RepeatToState {}
  }

  /** How Org moves through a list of keywords. */
  public enum SequenceType implements PreferenceWord {
    /** Steps of one task. */
    SEQUENCE("sequence"),
    /** Kinds of tasks: from any of them, the next state is done. */
    TYPE("type");

    private final String word;

    SequenceType(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /**
   * One ordered list of keywords.
   *
   * @param active the states of an open task; may be empty
   * @param done never empty: without a done state, Org takes the last active one for it
   */
  public record Sequence(SequenceType type, List<String> active, List<String> done) {
    public Sequence {
      active = List.copyOf(active);
      done = List.copyOf(done);
    }
  }

  /**
   * The settings of one keyword.
   *
   * @param key fast selection key, one character
   * @param color a colour, not checked here
   * @param logEnter what is recorded on entering the state
   * @param logLeave what is recorded on leaving it, if the state entered records nothing
   * @param requires properties asked for on entering the state
   */
  public record Keyword(
      Optional<String> key,
      Optional<String> color,
      LogMode logEnter,
      LogMode logLeave,
      List<String> requires) {
    public static final Keyword DEFAULTS =
        new Keyword(Optional.empty(), Optional.empty(), LogMode.NONE, LogMode.NONE, List.of());

    public Keyword {
      requires = List.copyOf(requires);
    }
  }
}
