package orgami.engine.operations;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;
import orgami.engine.settings.OrgFile;

/** F01: {@link SetState} and {@link RenameKeyword}. */
final class F01Cases implements FeatureCases {
  @Override
  public String feature() {
    return "F01";
  }

  @Override
  public Map<String, Translation> commands() {
    return Map.of(
        "org-todo",
        F02Cases::completed,
        "orgami-oracle-rename-keyword-everywhere",
        (step, _, _) -> new RenameKeyword(step.text(0), step.text(1), false));
  }

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, file, _) ->
            new RenameKeyword(
                anyState(random, file).orElse("TODO"),
                anyState(random, file).filter(_ -> random.nextInt(8) == 0).orElse("SUSPENDED"),
                random.nextBoolean()),
        (random, file, _) -> new SetState(anyState(random, file), anyNote(random)),
        (random, file, _) ->
            new SetStateWithProperties(
                IntStream.range(0, random.nextInt(3))
                    .mapToObj(_ -> F09Cases.anyOfAnEntry(random))
                    .toList(),
                new SetState(anyState(random, file), anyNote(random))));
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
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
        // Emacs writes nothing either.
        entry("todo-blocked-by-child", Deviation.refuses(Refusal.BLOCKED_BY_CHILD)),
        entry("todo-blocked-by-earlier", Deviation.refuses(Refusal.BLOCKED_BY_EARLIER)),
        entry("todo-blocked-by-checkbox", Deviation.refuses(Refusal.BLOCKED_BY_CHECKBOX)),
        entry("todo-done-lower-case-planning", Deviation.refuses(Refusal.UNUSUAL_PLANNING_LINE)),
        entry("todo-hostile-planning-text-reopen", Deviation.refuses(Refusal.PLANNING_TEXT_LOST)));
  }

  static Optional<String> anyState(Random random, OrgFile file) {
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
