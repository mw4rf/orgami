package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.settings.OrgFile;

/** F02: {@link SetState} on an entry that repeats. The command is that of {@link F01Cases}. */
final class F02Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F02";
  }

  /** {@code org-todo}: a keyword, the empty text for none, or -1 for the next state. */
  static Operation completed(Step step, OrgFile file, int entry) {
    if (step.arguments().getFirst().equals(-1L)) {
      Optional<String> old = FileOutline.of(file).entries().get(entry).keyword();
      return new SetState(file.settings().keywords().next(old), step.note(), Repetition.END);
    }
    Optional<String> state = Optional.of(step.text(0)).filter(one -> !one.isEmpty());
    // The keys answer whether to go on after ten steps; "no" is an operation that is not made.
    boolean goesOn = step.input().filter("y"::equals).isPresent();
    return new SetState(state, step.note(), goesOn ? Repetition.CONTINUE_FAR : Repetition.CONTINUE);
  }

  /**
   * A carriage return hides the end of a block, as it hides a drawer: the text is no block then.
   */
  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return variant != Variant.MIXED_CARRIAGE_RETURNS || !one.input().contains("#+end_");
  }

  /**
   * Emacs never finishes on a date without repeater after one that has a repeater to end. The text
   * put inside would close the block that is open.
   */
  @Override
  public boolean surrounds(OperationCase one, HostileNeighbours neighbours) {
    return neighbours != HostileNeighbours.INSIDE
        || !one.steps().getFirst().arguments().getFirst().equals(-1L)
            && !one.name().equals("repeat-lone-block-line");
  }

  @Override
  public List<Sample> samples() {
    Repetition[] all = Repetition.values();
    return List.of((random, file, _) ->
        new SetState(
            F01Cases.anyState(random, file),
            F01Cases.anyNote(random),
            all[random.nextInt(all.length)]));
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        entry("repeat-hour-without-time", Deviation.refuses(Refusal.TIME_MISSING)),
        entry("repeat-long-cookies", Deviation.refuses(Refusal.UNUSUAL_TIMESTAMP)),
        entry("repeat-lower-case-planning", Deviation.refuses(Refusal.UNUSUAL_PLANNING_LINE)),
        entry("repeat-caption", Deviation.refuses(Refusal.UNUSUAL_TIMESTAMP)),
        entry("repeat-lone-block-line", Deviation.refuses(Refusal.TIMESTAMP_NOT_MOVABLE)),
        entry("repeat-cancel-in-block", Deviation.refuses(Refusal.UNUSUAL_TIMESTAMP)),
        entry("repeat-many-steps-refused", Deviation.asks(Outcome.Question.MANY_REPETITIONS)),
        // As schedule-remove-body: only the planning item goes away.
        entry(
            "repeat-remove-body-scheduled",
            DateSteps.writes(
                """
                * TODO Walk
                DEADLINE: <2024-04-03 Wed +1m>
                :PROPERTIES:
                :LAST_REPEAT: [2024-02-29 Thu 14:05]
                :END:
                - State "DONE"       from "TODO"       [2024-02-29 Thu 14:05]
                Text SCHEDULED: <2024-02-26 Mon> more
                #+begin_example
                SCHEDULED: <2024-02-26 Mon>
                #+end_example
                """,
                """
                * TODO Walk
                DEADLINE: <2024-04-03 Wed +1m>
                :PROPERTIES:
                :LAST_REPEAT: [2024-02-29 Thu 14:05]
                :END:
                :LOGBOOK:
                - State "DONE"       from "TODO"       [2024-02-29 Thu 14:05]
                :END:
                Text SCHEDULED: <2024-02-26 Mon> more
                #+begin_example
                SCHEDULED: <2024-02-26 Mon>
                #+end_example
                """)));
  }
}
