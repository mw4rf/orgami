package orgami.engine.operations;

import static java.util.Map.entry;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.clock.RunningClock;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.OperationCase.Step;

/**
 * F16: {@link ClockIn}, {@link ClockOut}, {@link ClockCancel}, and the clock in {@link SetState}.
 */
final class F16Cases implements FeatureCases {
  /** With it Emacs goes on with the clock that it finds in the entry. */
  private static final String RESUME = "org-clock-in-resume";

  /** The answer that ends an unfinished clock some minutes after its start. */
  private static final Pattern KEEP = Pattern.compile("K (\\d+) RET");

  /** A clock that runs, in one of the files of the case. */
  private record Found(String file, RunningClock clock) {}

  @Override
  public String feature() {
    return "F16";
  }

  @Override
  public Map<String, FilesTranslation> fileCommands() {
    return Map.of(
        "org-clock-in",
        F16Cases::clockIn,
        "org-clock-out",
        (step, files) -> List.of(onRunning(files, step, new ClockOut(step.note()))),
        "org-clock-cancel",
        (step, files) -> List.of(onRunning(files, step, new ClockCancel())));
  }

  /** Emacs remembers the clock that it started; here it is found in the files. */
  private static Optional<Found> running(CaseFiles files) {
    List<Found> found = new ArrayList<>();
    for (String name : files.names()) {
      RunningClocks.of(FileOutline.of(files.file(name)))
          .forEach(clock -> found.add(new Found(name, clock)));
    }
    if (found.size() > 1) {
      throw new AssertionError(files.one() + ": several clocks run");
    }
    return found.stream().findFirst();
  }

  private static FileChange onRunning(CaseFiles files, Step step, Operation operation) {
    return running(files)
        .map(found -> FileChange.onEntry(found.file(), found.clock().index(), operation))
        .orElseGet(() -> FileChange.onEntry(step.file(), files.entry(), operation));
  }

  private static List<FileChange> clockIn(Step step, CaseFiles files) {
    ClockIn.Answer none = new ClockIn.Answer.Unasked();
    Optional<Found> running = running(files);
    if (running.isEmpty()) {
      return List.of(
          FileChange.onEntry(step.file(), files.entry(), new ClockIn(none, step.note())));
    }
    Found found = running.get();
    ClockIn.Answer answer = answer(step, files, found.clock().start());
    if (found.file().equals(step.file())) {
      return List.of(FileChange.onEntry(step.file(), files.entry(), new ClockIn(answer)));
    }
    return List.of(
        FileChange.onEntry(found.file(), found.clock().index(), answer.operation().orElseThrow()),
        FileChange.onEntry(step.file(), files.entry(), new ClockIn(none)));
  }

  /** Without keys, it is the clock that Emacs started: it stops now. */
  private static ClockIn.Answer answer(Step step, CaseFiles files, LocalDateTime start) {
    ClockOut now = new ClockOut(step.note());
    String keys = step.input().orElse("");
    Matcher keep = KEEP.matcher(keys);
    if (keep.matches()) {
      LocalDateTime end = start.plusMinutes(Long.parseLong(keep.group(1)));
      return new ClockIn.Answer.Close(new ClockOut(Optional.of(end), step.note()));
    }
    return switch (keys) {
      case "" -> new ClockIn.Answer.Close(now);
      case "C" -> new ClockIn.Answer.Cancel();
      case "i" ->
          files.one().variables().containsKey(RESUME)
              ? new ClockIn.Answer.Close(now)
              : new ClockIn.Answer.Unasked();
      default -> throw new IllegalArgumentException("keys " + keys);
    };
  }

  @Override
  public Set<String> variables() {
    return Set.of(RESUME);
  }

  @Override
  public List<Sample> samples() {
    return List.of(
        (random, _, _) -> new ClockIn(anyAnswer(random)),
        (random, _, _) -> anyStop(random),
        (_, _, _) -> new ClockCancel());
  }

  private static ClockIn.Answer anyAnswer(Random random) {
    return switch (random.nextInt(5)) {
      case 0, 1 -> new ClockIn.Answer.Unasked();
      case 2 -> new ClockIn.Answer.Cancel();
      default -> new ClockIn.Answer.Close(anyStop(random));
    };
  }

  private static ClockOut anyStop(Random random) {
    Optional<LocalDateTime> end =
        random.nextInt(3) == 0
            ? Optional.of(LocalDateTime.of(2024, 1, 1, 0, 0).plusHours(random.nextInt(1500)))
            : Optional.empty();
    return new ClockOut(end, F01Cases.anyNote(random));
  }

  @Override
  public boolean varies(OperationCase one, String file, Variant variant) {
    return switch (variant) {
      // The first step makes the change that the second undoes: the final newline then is there.
      case NO_FINAL_NEWLINE ->
          one.steps().stream().noneMatch(step -> step.command().equals("org-clock-cancel"))
                  && !one.unchanged()
              || one.steps().size() == 1;
      // With a carriage return at its end, a line is not one of a clock.
      case MIXED_CARRIAGE_RETURNS ->
          one.files().get(file).lines().noneMatch(line -> line.matches("(?i)[ \t]*clock:.*"))
              // The drawer takes the place of the line that goes, whose ending the gate keeps.
              && !one.name().equals("clock-in-switch-state-reopen");
      default -> true;
    };
  }

  @Override
  public Map<String, Deviation> deviations() {
    return Map.ofEntries(
        // Two clocks would run.
        entry("clock-in-dangling-ignored", Deviation.asks(Outcome.Question.RUNNING_CLOCK)),
        entry("clock-in-dangling-same-entry", Deviation.asks(Outcome.Question.RUNNING_CLOCK)),
        entry(
            "clock-out-before-start",
            new Deviation(
                inBoth("* Walk\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]\n:END:\n").texts(),
                Optional.of(Refusal.CLOCK_ENDS_BEFORE_START),
                true)),
        // The clock lines that are there stay where they are.
        entry(
            "clock-in-existing-lines",
            inBoth(
                """
                * Walk
                :LOGBOOK:
                CLOCK: [2024-02-29 Thu 14:05]
                :END:
                CLOCK: [2024-02-28 Wed 10:00]--[2024-02-28 Wed 11:00] =>  1:00
                CLOCK: [2024-02-27 Tue 10:00]--[2024-02-27 Tue 11:00] =>  1:00
                Text.
                """)),
        entry(
            "clock-in-existing-lines-scattered",
            inBoth(
                """
                * Walk
                :LOGBOOK:
                CLOCK: [2024-02-29 Thu 14:05]
                :END:
                Text.
                CLOCK: [2024-02-28 Wed 10:00]--[2024-02-28 Wed 11:00] =>  1:00
                More.

                CLOCK: [2024-02-27 Tue 10:00]--[2024-02-27 Tue 11:00] =>  1:00
                End.
                """)),
        entry(
            "clock-in-existing-logbook-drawer-named",
            inBoth(
                """
                * Walk
                :CLOCKS:
                CLOCK: [2024-02-29 Thu 14:05]
                :END:
                :LOGBOOK:
                - Note taken on [2024-02-28 Wed 10:00] \\\\
                  text
                CLOCK: [2024-02-27 Tue 10:00]--[2024-02-27 Tue 11:00] =>  1:00
                :END:
                Text.
                """)),
        entry(
            "clock-in-drawer-number-reached",
            inBoth(
                """
                * Walk
                :PROPERTIES:
                :CLOCK_INTO_DRAWER: 2
                :END:
                :LOGBOOK:
                CLOCK: [2024-02-29 Thu 14:05]
                :END:
                CLOCK: [2024-02-28 Wed 10:00]--[2024-02-28 Wed 11:00] =>  1:00
                Text.
                """)),
        entry(
            "clock-in-drawer-from-two-reached",
            inBoth(
                """
                * Walk
                :LOGBOOK:
                CLOCK: [2024-02-29 Thu 14:05]
                :END:
                CLOCK: [2024-02-28 Wed 10:00]--[2024-02-28 Wed 11:00] =>  1:00
                Text.
                """)),
        entry(
            "clock-cancel-existing-lines",
            inBoth(
                """
                * Walk
                CLOCK: [2024-02-28 Wed 10:00]--[2024-02-28 Wed 11:00] =>  1:00
                CLOCK: [2024-02-27 Tue 10:00]--[2024-02-27 Tue 11:00] =>  1:00
                Text.
                """)),
        // An empty drawer that is not the one of the clock stays.
        entry(
            "clock-cancel-below-empty-drawer",
            inBoth(
                """
                * Walk
                :NOTES:
                :END:
                CLOCK: [2024-02-28 Wed 10:00]--[2024-02-28 Wed 11:00] =>  1:00
                """)),
        entry(
            "clock-out-empty-logbook-in-child",
            inBoth(closed("* Walk", "** Child\n:LOGBOOK:\n:END:\n"))),
        entry(
            "clock-out-empty-logbook-below", inBoth(closed("* Walk", "Text.\n:LOGBOOK:\n:END:\n"))),
        // Emacs says that it does not know the state, once the clock has stopped.
        entry(
            "clock-out-switch-state-unknown",
            inBoth("#+TODO: OPEN | SHUT\n" + closed("* OPEN Walk", ""))),
        // A word of the title is not the state of the entry.
        entry(
            "clock-in-switch-state-title",
            inBoth("* DOING Doing Walk\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]\n:END:\n")),
        // Emacs notes one thing in a command, and forgets the record of the state before it.
        entry("clock-out-switch-state-clock-note-log-note", noted()),
        entry("clock-out-switch-state-clock-note-log-time", noted()),
        entry(
            "clock-switch-entry-states-log-time",
            DateSteps.writes(
                """
                * WAIT Walk
                - State "WAIT"       from "DOING"      [2024-02-29 Thu 15:12]
                - State "DOING"      from "TODO"       [2024-02-29 Thu 14:05]
                :LOGBOOK:
                CLOCK: [2024-02-29 Thu 14:05]--[2024-02-29 Thu 15:12] =>  1:07
                :END:
                * DOING Run
                - State "DOING"      from "TODO"       [2024-02-29 Thu 15:12]
                :LOGBOOK:
                CLOCK: [2024-02-29 Thu 15:12]
                :END:
                """,
                """
                * WAIT Walk
                :LOGBOOK:
                - State "WAIT"       from "DOING"      [2024-02-29 Thu 15:12]
                - State "DOING"      from "TODO"       [2024-02-29 Thu 14:05]
                CLOCK: [2024-02-29 Thu 14:05]--[2024-02-29 Thu 15:12] =>  1:07
                :END:
                * DOING Run
                :LOGBOOK:
                - State "DOING"      from "TODO"       [2024-02-29 Thu 15:12]
                CLOCK: [2024-02-29 Thu 15:12]
                :END:
                """)));
  }

  /**
   * The record of the state is there, without a note: the one that is typed is that of the clock.
   */
  private static Deviation noted() {
    String record = "- State \"WAIT\"       from \"TODO\"       [2024-02-29 Thu 15:12]\n";
    String clock = "CLOCK: [2024-02-29 Thu 14:05]--[2024-02-29 Thu 15:12] =>  1:07\n- Rainy.\n";
    return DateSteps.writes(
        "* WAIT Walk\n" + record + ":LOGBOOK:\n" + clock + ":END:\n",
        "* WAIT Walk\n:LOGBOOK:\n" + record + clock + ":END:\n");
  }

  private static String closed(String above, String below) {
    return above
        + "\n:LOGBOOK:\nCLOCK: [2024-02-29 Thu 14:05]--[2024-02-29 Thu 15:12] =>  1:07\n:END:\n"
        + below;
  }

  private static Deviation inBoth(String text) {
    return DateSteps.writes(text, text);
  }
}
