package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/**
 * Any operation on any text answers, and what it plans passes the gate and leaves the text outside
 * its regions alone. Failures show the seed.
 */
class GeneratedFilesTest {
  private static final int SEEDS = 6_000;
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  /** Whole constructs, halves of them and look-alikes, drawn line by line. */
  private static final String[] LINES = {
    "* TODO a",
    "* a",
    "** TODO [#B] b [0/1] :x:y:",
    "** DONE a [%]\t:é:",
    "*** WAIT COMMENT c :x:",
    "*** HOLD a",
    "* Plan [[id:x][see [0/1]]] =[/]= [/] :a:",
    "* ",
    "*** TODO",
    "** \tTODO b",
    "* TODO \t漢字 \uD83D\uDE00 :漢:",
    "SCHEDULED: <2026-01-05 Mon>",
    "  DEADLINE: <2026-01-05 Mon +1w>  CLOSED: [2026-01-05 Mon 10:00] ",
    "CLOSED: [2026-01-05 Mon 10:00] text",
    "closed: [2026-01-05 Mon]",
    ":PROPERTIES:\n:COOKIE_DATA: todo recursive\n:END:",
    ":PROPERTIES:\n:LOGGING: DONE(@) logdone\n:LOG_INTO_DRAWER: nil\n:END:",
    "  :PROPERTIES:\n  :LOG_INTO_DRAWER: a b\n  :END:",
    ":LOGBOOK:\n- State \"WAIT\"       from \"TODO\"       [2026-01-05 Mon 10:00]\n:END:",
    "  :logbook:\n  CLOCK: [2026-01-05 Mon 10:00]\n\n  :END:",
    ":LOGBOOK:\n:END:",
    ":LOGBOOK:",
    ":END:",
    "#+begin_src org\n:LOGBOOK:\n:END:\n#+end_src",
    "#+begin_example",
    "#+end_example",
    "#+TODO: TODO WAIT(w@/!) HOLD(h!) | DONE(d!) DROP(@)",
    "#+STARTUP: lognotedone",
    "- State \"WAIT\"       from \"TODO\"       [2026-01-05 Mon 10:00] \\\\\n  note",
    "- [X] item [0/1]\n  - [ ] text",
    "- [ ] item",
    "\t+ item",
    "text",
    "\u00E9 \uD83D\uDE00",
    " \t",
    ""
  };

  static final String[] PREFERENCES = {
    "",
    "log.done = \"time\"\ntags.column = 0",
    "log.done = \"note\"\nlog.into_drawer = \"LOGBOOK\"",
    "log.done = \"time\"\nlog.into_drawer = \"LOGBOOK\"\nlog.states_order_reversed = false",
    "log.states_order_reversed = false\nformat.adapt_indentation = true\ntags.column = 20",
    """
    log = { done = "time", done_with_time = false, keep_closed = true, clock_into_drawer = 2 }
    todo.repeat_to_state = "previous"
    checkboxes.hierarchical = false
    clock = { remove_zero = true, rounding_minutes = 5 }
    archive = { newest_first = true, mark_done = true, inherited_tags = "always", context = ["ltags"] }
    """,
    "log.clock_out_note = true\nlog.into_drawer = \"LOGBOOK\"\nclock.remove_zero = true"
  };

  static String text(Random random) {
    StringBuilder text = new StringBuilder(random.nextInt(8) == 0 ? "\uFEFF" : "");
    for (int i = 1 + random.nextInt(14); i > 0; i--) {
      String ending = random.nextInt(60) == 0 ? "\r\n" : "\n";
      text.append(LINES[random.nextInt(LINES.length)]).append(ending);
    }
    if (random.nextInt(4) == 0) {
      text.setLength(text.length() - 1);
    }
    return random.nextInt(4) == 0
        ? text.toString().replace("\r", "").replace("\n", "\r\n")
        : text.toString();
  }

  @Test
  void plansPassTheGate() {
    TreeMap<String, Integer> outcomes = new TreeMap<>();
    int written = 0;
    int runs = 0;
    int ambiguous = 0;
    for (int seed = 0; seed < SEEDS; seed++) {
      Random random = new Random(seed);
      Preferences preferences =
          orgami.engine.Files.preferences(PREFERENCES[random.nextInt(PREFERENCES.length)]);
      OrgFile file = Harness.file(preferences, text(random));
      int entries = file.document().allEntries().size();
      if (entries == 0) {
        continue;
      }
      int entry = random.nextInt(entries);
      if (Harness.isAmbiguous(file.document(), entry)) {
        ambiguous++;
        continue;
      }
      for (FeatureCases.Sample sample : samples()) {
        runs++;
        Operation operation = sample.of(random, file, entry);
        Harness.Result result;
        try {
          result = Harness.run(operation, file, entry, preferences, NOW);
        } catch (RuntimeException | AssertionError e) {
          throw new AssertionError("seed " + seed + ", " + operation, e);
        }
        String key =
            switch (result) {
              case Harness.Result.Written(var after, var plan) -> {
                assertTrue(
                    Harness.keepsTheRest(file.document().source(), after, plan), "seed " + seed);
                written++;
                yield "Planned";
              }
              case Harness.Result.Unwritten(Outcome.Refused(Refusal reason, int offset)) -> {
                assertTrue(offset <= file.document().source().length(), "seed " + seed);
                yield reason.toString();
              }
              case Harness.Result.Unwritten(Outcome outcome) -> outcome.getClass().getSimpleName();
              case Harness.Result.Stopped(var failures) ->
                  throw new AssertionError(
                      "seed " + seed + ", " + operation + ": the gate refuses " + failures);
            };
        outcomes.merge(key, 1, Integer::sum);
      }
    }
    System.out.println("generated files: " + outcomes + ", ambiguous targets: " + ambiguous);
    // An operation that refuses everything would pass the rest.
    assertTrue(written > runs / 4, written + " plans of " + runs);
  }

  private static List<FeatureCases.Sample> samples() {
    return java.util.stream.Stream.concat(
            OperationRegistry.SAMPLES.stream(),
            java.util.stream.Stream.of(
                (_, _, _) -> new SampleOperations.Tick(), (_, _, _) -> new SampleOperations.Date()))
        .toList();
  }
}
