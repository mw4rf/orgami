package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;

/**
 * What the tests know of the operations. Whoever writes one adds it here, one line in each list,
 * and every test of this package then runs on it.
 */
final class OperationRegistry {
  private OperationRegistry() {}

  /** Makes the operation that does what a command of Emacs does, called as in a step. */
  interface Translation {
    /**
     * @param entry the place of the target in {@code allEntries}; -1 for the file
     */
    Operation of(Step step, OrgFile file, int entry);
  }

  /** Makes an operation with any arguments, for the property tests. */
  interface Sample {
    Operation of(Random random, OrgFile file, int entry);
  }

  /** The operations of plan/FIDELITY.md of which every case is replayed. */
  static final Set<String> IMPLEMENTED =
      Set.of(
          "F01", // SetState
          "F17"); // UpdateCookies, and SetState on the entries above

  /** The commands of Emacs that the cases call. */
  static final Map<String, Translation> COMMANDS =
      Map.ofEntries(
          entry("org-todo", (step, _, _) -> new SetState(word(step.text(0)), step.note())),
          entry("org-update-statistics-cookies", (step, _, _) -> new UpdateCookies(step.has(0))));

  static final List<Sample> SAMPLES =
      List.of(
          (random, file, _) -> new SetState(anyState(random, file), anyNote(random)),
          (random, _, _) -> new UpdateCookies(random.nextInt(4) == 0));

  /** Cases of an implemented operation that are not replayed, with the reason. */
  static final Map<String, String> NOT_REPLAYED = Map.of();

  /**
   * Cases in which Emacs writes, then fails, and which are not a deviation: the operation that
   * replays one has to settle what orgami does.
   */
  static final List<String> WRITTEN_BEFORE_FAILURE = List.of();

  /**
   * The cases in which orgami does not do what Emacs does (plan/FIDELITY.md, "Where orgami does not
   * follow Emacs"), with its own result instead of {@code expected.org}.
   */
  static final Map<String, Deviation> DEVIATIONS =
      Map.ofEntries(
          entry("schedule-remove-body", Deviation.later()),
          entry("deadline-remove-body", Deviation.later()),
          entry("schedule-change-text-between", Deviation.later()),
          entry(
              "todo-hostile-logbook-in-block",
              Deviation.writes(
                  "sample-preferences",
                  """
                  #+TODO: TODO(t) WAIT(w@/!) HOLD(h!) | DONE(d!) DROP(c@)
                  * HOLD Walk
                  :LOGBOOK:
                  - State "HOLD"       from "TODO"       [2024-02-29 Thu 14:05]
                  :END:
                  #+begin_example
                  :LOGBOOK:
                  :END:
                  #+end_example
                  """)),
          entry(
              "todo-hostile-logbook-unclosed",
              Deviation.writes(
                  "sample-preferences",
                  """
                  #+TODO: TODO(t) WAIT(w@/!) HOLD(h!) | DONE(d!) DROP(c@)
                  * HOLD Walk
                  :LOGBOOK:
                  - State "HOLD"       from "TODO"       [2024-02-29 Thu 14:05]
                  :END:
                  :LOGBOOK:
                  - old
                  """)),
          entry("note-drawer-like-line", Deviation.later()),
          entry("repeat-hour-without-time", Deviation.later()),
          entry("repeat-many-steps-refused", Deviation.later()),
          entry("todo-done-lower-case-planning", Deviation.refuses(Refusal.UNUSUAL_PLANNING_LINE)),
          entry("todo-reopen-lower-case-closed", Deviation.refuses(Refusal.UNUSUAL_PLANNING_LINE)),
          entry("demote-subtree-empty-headline", Deviation.later()));

  /**
   * What orgami does instead.
   *
   * @param texts the result by profile; a profile that is absent has that of Emacs
   * @param refusal the reason, if it refuses
   * @param written whether the operation of the case exists
   */
  record Deviation(Map<String, String> texts, Optional<Refusal> refusal, boolean written) {
    static Deviation later() {
      return new Deviation(Map.of(), Optional.empty(), false);
    }

    static Deviation writes(String profile, String text) {
      return new Deviation(Map.of(profile, text), Optional.empty(), true);
    }

    static Deviation refuses(Refusal reason) {
      return new Deviation(Map.of(), Optional.of(reason), true);
    }
  }

  /** A keyword; the empty text is for none. */
  private static Optional<String> word(String text) {
    return Optional.of(text).filter(one -> !one.isEmpty());
  }

  private static Optional<String> anyState(Random random, OrgFile file) {
    List<String> words = file.settings().keywords().words();
    return random.nextInt(5) == 0 || words.isEmpty()
        ? Optional.empty()
        : Optional.of(random.nextInt(20) == 0 ? "NONE" : words.get(random.nextInt(words.size())));
  }

  static NoteInput anyNote(Random random) {
    String[] notes = {
      "", "one", "\n# one\n\n  two \n", ":END:", "#+begin_src x\n* a\n#+end_src", "é\n#+x: y"
    };
    return switch (random.nextInt(4)) {
      case 0 -> new NoteInput.Text(notes[random.nextInt(notes.length)]);
      case 1 -> new NoteInput.Cancelled();
      default -> new NoteInput.Unasked();
    };
  }
}
