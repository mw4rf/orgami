package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import orgami.engine.operations.FeatureCases.Deviation;

/**
 * The operations do what Emacs did, byte for byte (plan/TESTING.md §3): on the cases themselves, on
 * the same files in other encodings of lines, and among neighbours that look like the target.
 */
class OracleReplayTest {
  private static final Map<String, OperationCase> CASES = OperationCase.all();

  /** A case under one profile, with the text that orgami must give. */
  private record Run(OperationCase one, String profile, String input, String expected) {
    boolean changes() {
      return !input.equals(expected);
    }

    @Override
    public String toString() {
      return one + ", " + profile;
    }
  }

  private static List<Run> runs() {
    List<Run> runs = new ArrayList<>();
    for (OperationCase one : CASES.values()) {
      if (OperationRegistry.IMPLEMENTED.contains(one.feature())
          && !OperationRegistry.NOT_REPLAYED.containsKey(one.name())) {
        for (String profile : one.profiles()) {
          runs.add(new Run(one, profile, one.input(), expected(one, profile)));
        }
      }
    }
    return runs;
  }

  private static String expected(OperationCase one, String profile) {
    Deviation own = OperationRegistry.DEVIATIONS.get(one.name());
    if (own == null) {
      return one.expected(profile);
    }
    return own.refusal().isPresent()
        ? one.input()
        : own.texts().getOrDefault(profile, one.expected(profile));
  }

  @Test
  void everyCaseIsRead() {
    assertEquals(OperationCase.directories(), List.copyOf(OperationCase.index().keySet()));
  }

  /** Where Emacs wrote before it failed, orgami needs a result of its own. */
  @Test
  void failuresLeaveTheFileOrAreDeviations() {
    List<String> others =
        CASES.values().stream()
            .filter(one -> one.fails() && !one.unchanged())
            .map(OperationCase::name)
            .filter(name -> !OperationRegistry.DEVIATIONS.containsKey(name))
            .toList();
    assertEquals(OperationRegistry.WRITTEN_BEFORE_FAILURE, others);
  }

  @Test
  void deviationsAreCases() {
    OperationRegistry.DEVIATIONS.forEach((name, deviation) -> {
      assertTrue(CASES.containsKey(name), name);
      assertEquals(
          OperationRegistry.IMPLEMENTED.contains(CASES.get(name).feature()),
          deviation.written(),
          name);
    });
  }

  /** A feature speaks of its own cases, so that two of them never edit one file. */
  @Test
  void featuresRegisterTheirOwnCases() {
    List<String> order = OperationRegistry.FEATURES.stream().map(FeatureCases::feature).toList();
    assertEquals(order.stream().distinct().sorted().toList(), order);
    for (FeatureCases feature : OperationRegistry.FEATURES) {
      Stream.of(
              feature.deviations().keySet(),
              feature.notReplayed().keySet(),
              feature.writtenBeforeFailure())
          .flatMap(names -> names.stream())
          .forEach(name -> {
            assertTrue(CASES.containsKey(name), name);
            assertEquals(feature.feature(), CASES.get(name).feature(), name);
          });
    }
  }

  /** An implemented operation replays all its cases; for the others the number is shown. */
  @Test
  void casesOfImplementedOperationsAreReplayed() {
    List<String> missing =
        CASES.values().stream()
            .filter(one -> OperationRegistry.IMPLEMENTED.contains(one.feature()))
            .filter(one ->
                one.steps().stream()
                    .anyMatch(step -> !OperationRegistry.COMMANDS.containsKey(step.command())))
            .map(OperationCase::name)
            .filter(name -> !OperationRegistry.NOT_REPLAYED.containsKey(name))
            .toList();
    assertEquals(List.of(), missing);

    Map<String, Long> later =
        CASES.values().stream()
            .filter(one -> !OperationRegistry.IMPLEMENTED.contains(one.feature()))
            .collect(
                Collectors.groupingBy(OperationCase::feature, TreeMap::new, Collectors.counting()));
    System.out.println("replayed: " + count(runs()));
    System.out.println("cases of operations to come: " + later);
  }

  private static Map<String, Long> count(List<Run> runs) {
    return runs.stream()
        .collect(
            Collectors.groupingBy(
                run -> run.one().feature() + " " + run.profile(),
                TreeMap::new,
                Collectors.counting()));
  }

  @TestFactory
  Stream<DynamicTest> asEmacs() {
    return runs().stream().map(run -> DynamicTest.dynamicTest(run.toString(), () -> replays(run)));
  }

  private static void replays(Run run) {
    Replay.End end = Replay.run(run.one(), run.profile(), run.input());
    assertEquals(run.expected(), end.text());
    Deviation own = OperationRegistry.DEVIATIONS.get(run.one().name());
    if (own != null && own.refusal().isPresent()) {
      assertEquals(
          own.refusal().get(),
          assertInstanceOf(Outcome.Refused.class, end.last().orElseThrow()).reason());
    } else if (run.one().steps().getLast().fails().isPresent()) {
      assertInstanceOf(Outcome.Refused.class, end.last().orElseThrow());
    } else {
      // Emacs says nothing when nothing changes; it does not fail either.
      assertTrue(end.last().stream().allMatch(Outcome.NoChange.class::isInstance), "refused");
    }
  }

  /** The same case with other line endings, mark or end of file. */
  private enum Variant {
    CRLF(run -> run.input().indexOf('\r') < 0 && run.input().indexOf('\n') >= 0) {
      @Override
      Run of(Run run) {
        return with(run, run.input().replace("\n", "\r\n"), run.expected().replace("\n", "\r\n"));
      }
    },
    /** Any change adds the newline; without one the file stays as it is. */
    NO_FINAL_NEWLINE(run -> run.input().matches("(?s).*[^\r\n]\n")) {
      @Override
      Run of(Run run) {
        String input = run.input().substring(0, run.input().length() - 1);
        return with(run, input, run.changes() ? run.expected() : input);
      }
    },
    BYTE_ORDER_MARK(run -> !run.input().startsWith("\uFEFF")) {
      @Override
      Run of(Run run) {
        return with(run, "\uFEFF" + run.input(), "\uFEFF" + run.expected());
      }
    },
    /** One line of the file ends otherwise; new lines get the ending of the others. */
    MIXED(run -> run.input().indexOf('\r') < 0 && run.input().endsWith("\n")) {
      @Override
      Run of(Run run) {
        return with(run, run.input() + "* zz\r\n", run.expected() + "* zz\r\n");
      }
    },
    /**
     * Every line of the case is of the other kind; what is not new keeps its ending. Only for a
     * text without tags, drawers, blank lines and blanks at the end of a line: the carriage return
     * is then a character of the line, and hides them from Emacs and from orgami (plan/SAFETY.md
     * §2).
     */
    MIXED_CARRIAGE_RETURNS(run ->
        MIXED.applies.test(run)
            && run.input().lines().noneMatch(line -> line.isBlank() || line.matches(".*[: \t]"))) {
      @Override
      Run of(Run run) {
        return with(run, run.input().replace("\n", "\r\n") + "* zz\n", run.expected() + "* zz\n");
      }

      @Override
      void check(Run run, String text) {
        assertEquals(run.expected(), text.replace("\r\n", "\n"));
        List<String> old = List.of(run.input().split("(?<=\n)"));
        for (String line : text.split("(?<=\n)")) {
          String other = line.endsWith("\r\n") ? line : line.replace("\n", "\r\n");
          // A line that is there before and after has its ending; a new one has a newline alone.
          assertTrue(old.contains(line) || !old.contains(other) || line.equals("* zz\n"));
        }
      }
    };

    private final Predicate<Run> applies;

    Variant(Predicate<Run> applies) {
      this.applies = applies;
    }

    abstract Run of(Run run);

    void check(Run run, String text) {
      assertEquals(run.expected(), text);
    }

    private static Run with(Run run, String input, String expected) {
      return new Run(run.one(), run.profile(), input, expected);
    }
  }

  @TestFactory
  Stream<DynamicTest> variants() {
    Map<Variant, Long> counts = new TreeMap<>();
    List<DynamicTest> tests = new ArrayList<>();
    for (Variant variant : Variant.values()) {
      for (Run run : runs()) {
        if (variant.applies.test(run)) {
          counts.merge(variant, 1L, Long::sum);
          Run other = variant.of(run);
          tests.add(
              DynamicTest.dynamicTest(
                  variant + ", " + run,
                  () ->
                      variant.check(
                          other, Replay.run(other.one(), other.profile(), other.input()).text())));
        }
      }
    }
    System.out.println("variants: " + counts);
    return tests.stream();
  }

  @TestFactory
  Stream<DynamicTest> hostileNeighbours() {
    Map<HostileNeighbours, Long> counts = new TreeMap<>();
    List<DynamicTest> tests = new ArrayList<>();
    for (HostileNeighbours hostile : HostileNeighbours.values()) {
      for (Run run : runs()) {
        hostile
            .around(run.one(), run.input(), run.expected())
            .ifPresent(text -> {
              counts.merge(hostile, 1L, Long::sum);
              tests.add(
                  DynamicTest.dynamicTest(
                      hostile + ", " + run,
                      () ->
                          assertEquals(
                              text.expected(),
                              Replay.run(run.one(), run.profile(), text.input(), text.shift())
                                  .text())));
            });
      }
    }
    System.out.println("hostile neighbours: " + counts);
    return tests.stream();
  }

  @Test
  void variantsAreNotTheCase() {
    assertAll(
        runs().stream()
            .flatMap(run ->
                Stream.of(Variant.values())
                    .filter(variant -> variant.applies.test(run))
                    .map(variant ->
                        () -> assertTrue(!variant.of(run).input().equals(run.input())))));
  }
}
