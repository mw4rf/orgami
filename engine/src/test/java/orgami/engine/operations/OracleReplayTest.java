package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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

  /** A case under one profile, with the files that orgami must give. */
  private record Run(
      OperationCase one, String profile, Map<String, String> before, Map<String, String> after) {
    Variant.Texts texts(String file) {
      return new Variant.Texts(before.get(file), after.get(file));
    }

    Run with(String file, Variant.Texts texts) {
      Map<String, String> before = new TreeMap<>(this.before);
      Map<String, String> after = new TreeMap<>(this.after);
      before.put(file, texts.before());
      after.put(file, texts.after());
      return new Run(one, profile, before, after);
    }

    Replay.End replay(int shift) {
      return Replay.run(one, profile, before, shift, OperationRegistry.COMMANDS);
    }

    @Override
    public String toString() {
      return one + ", " + profile;
    }
  }

  private static List<Run> runs() {
    List<Run> runs = new ArrayList<>();
    for (OperationCase one : CASES.values()) {
      if (isReplayed(one)) {
        for (String profile : one.profiles()) {
          runs.add(new Run(one, profile, one.files(), expected(one, profile)));
        }
      }
    }
    return runs;
  }

  static boolean isReplayed(OperationCase one) {
    return OperationRegistry.IMPLEMENTED.contains(one.feature())
        && !OperationRegistry.NOT_REPLAYED.containsKey(one.name());
  }

  /** Returns every file as orgami must leave it: as Emacs did, but for the deviations. */
  static Map<String, String> expected(OperationCase one, String profile) {
    Deviation own = OperationRegistry.DEVIATIONS.get(one.name());
    if (own != null && own.writesNothing()) {
      return one.files();
    }
    Map<String, String> files = one.expectedFiles(profile);
    if (own != null) {
      files.putAll(own.texts().getOrDefault(profile, Map.of()));
    }
    return files;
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

  /** A variable that nothing here reads would make another case of it. */
  @Test
  void variablesAreRead() {
    Set<String> read =
        OperationRegistry.FEATURES.stream()
            .flatMap(feature -> feature.variables().stream())
            .collect(Collectors.toSet());
    for (OperationCase one : CASES.values()) {
      if (isReplayed(one)) {
        assertTrue(read.containsAll(one.variables().keySet()), one + ": " + one.variables());
      }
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
    Replay.End end = run.replay(0);
    assertEquals(run.after(), end.files());
    Deviation own = OperationRegistry.DEVIATIONS.get(run.one().name());
    if (own != null && own.refusal().isPresent()) {
      assertEquals(
          own.refusal().get(),
          assertInstanceOf(Outcome.Refused.class, end.last().orElseThrow()).reason());
    } else if (own != null && own.question().isPresent()) {
      assertEquals(new Outcome.NeedsInput(own.question().get()), end.last().orElseThrow());
    } else if (run.one().steps().getLast().fails().isPresent()) {
      assertInstanceOf(Outcome.Refused.class, end.last().orElseThrow());
    } else {
      // Emacs says nothing when nothing changes; it does not fail either.
      assertTrue(end.last().stream().allMatch(Outcome.NoChange.class::isInstance), "refused");
    }
  }

  /** The files of a run that a variant can write otherwise: the first, and those that change. */
  private static List<String> files(Run run, Variant variant) {
    FeatureCases feature = OperationRegistry.feature(run.one().feature());
    return run.before().keySet().stream()
        .filter(run.after()::containsKey)
        .filter(file -> file.equals(OperationCase.INPUT) || run.texts(file).changes())
        .filter(file -> variant.applies(run.texts(file)))
        .filter(file -> feature.varies(run.one(), file, variant))
        .toList();
  }

  @TestFactory
  Stream<DynamicTest> variants() {
    Map<Variant, Long> counts = new TreeMap<>();
    List<DynamicTest> tests = new ArrayList<>();
    for (Variant variant : Variant.values()) {
      for (Run run : runs()) {
        for (String file : files(run, variant)) {
          counts.merge(variant, 1L, Long::sum);
          String name = file.equals(OperationCase.INPUT) ? run.toString() : run + ", " + file;
          tests.add(
              DynamicTest.dynamicTest(variant + ", " + name, () -> varies(run, file, variant)));
        }
      }
    }
    System.out.println("variants: " + counts);
    return tests.stream();
  }

  private static void varies(Run run, String file, Variant variant) {
    Variant.Texts texts = variant.of(run.texts(file));
    Map<String, String> files = new TreeMap<>(run.with(file, texts).replay(0).files());
    variant.check(texts, files.get(file));
    files.put(file, run.after().get(file));
    assertEquals(run.after(), files, "the other files");
  }

  @TestFactory
  Stream<DynamicTest> hostileNeighbours() {
    Map<HostileNeighbours, Long> counts = new TreeMap<>();
    List<DynamicTest> tests = new ArrayList<>();
    for (HostileNeighbours hostile : HostileNeighbours.values()) {
      for (Run run : runs()) {
        if (!OperationRegistry.feature(run.one().feature()).surrounds(run.one(), hostile)) {
          continue;
        }
        Variant.Texts texts = run.texts(OperationCase.INPUT);
        hostile
            .around(run.one(), texts.before(), texts.after())
            .ifPresent(text -> {
              counts.merge(hostile, 1L, Long::sum);
              Run among =
                  run.with(OperationCase.INPUT, new Variant.Texts(text.input(), text.expected()));
              tests.add(
                  DynamicTest.dynamicTest(
                      hostile + ", " + run,
                      () -> assertEquals(among.after(), among.replay(text.shift()).files())));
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
                    .flatMap(variant ->
                        files(run, variant).stream()
                            .map(file -> {
                              Variant.Texts texts = run.texts(file);
                              return () ->
                                  assertNotEquals(texts.before(), variant.of(texts).before());
                            }))));
  }
}
