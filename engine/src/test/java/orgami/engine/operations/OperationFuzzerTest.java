package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** The fuzzer finds wrong operations, and says so without quoting a file. */
class OperationFuzzerTest {
  private static final int FILES = 150;

  @TempDir private Path directory;

  private final ByteArrayOutputStream printed = new ByteArrayOutputStream();

  private record Computed(Function<Situation, Outcome> how) implements Operation {
    @Override
    public String name() {
      return "compute-something";
    }

    @Override
    public Outcome plan(Situation situation) {
      return how.apply(situation);
    }
  }

  private record One(Operation operation) implements FeatureCases {
    @Override
    public String feature() {
      return "F99";
    }

    @Override
    public List<Sample> samples() {
      return List.of((_, _, _) -> operation);
    }
  }

  private List<OperationFuzzer.Finding> findings(List<FeatureCases> features) {
    return findings(features, List.of());
  }

  private List<OperationFuzzer.Finding> findings(
      List<FeatureCases> features, List<FileChecks.Named> checks) {
    OperationFuzzer fuzzer = new OperationFuzzer(features, checks, Optional.of(directory), out());
    for (int seed = 0; seed < FILES; seed++) {
      fuzzer.runFile(seed);
    }
    return fuzzer.findings();
  }

  private PrintStream out() {
    return new PrintStream(printed, true, StandardCharsets.UTF_8);
  }

  private String printed() {
    return printed.toString(StandardCharsets.UTF_8);
  }

  @Test
  void registeredFeaturesHold() {
    assertEquals(List.of(), findings(OperationRegistry.FEATURES));
  }

  @Test
  void theChecksOfWholeFilesHold() {
    assertEquals(List.of(), findings(List.of(), FileChecks.ALL));
  }

  @Test
  void aCheckOfAFileThatFailsIsAFinding() {
    FileChecks.Named wrong =
        new FileChecks.Named(
            "Wrong",
            List.of(
                (_, _, _) -> FileChecks.Verdict.holds("Held"),
                (_, _, _) -> FileChecks.Verdict.broken("never")));
    assertEquals(
        List.of(new OperationFuzzer.Finding("Wrong", 1, "never", 0, -1)),
        findings(List.of(), List.of(wrong)));
    assertTrue(printed().contains("FINDING Wrong, sample 1: never"), printed());
  }

  /** An operation that removes its entry: there may be nothing left to run it on again. */
  @Test
  void theHalfOfAMoveThatRemovesHolds() {
    FeatureCases removal =
        new FeatureCases() {
          @Override
          public String feature() {
            return "F98";
          }

          @Override
          public List<Sample> samples() {
            return List.of(
                (_, file, entry) -> new SampleMove.Remove(SampleMove.subtree(file, entry)));
          }
        };
    assertEquals(List.of(), findings(List.of(removal)));
  }

  /** There is no line before it that could end the file. */
  @Test
  void anEntryThatIsTheWholeFileCanGo() {
    Preferences preferences = orgami.engine.Files.preferences("");
    OrgFile file = Harness.file(preferences, "* a");
    Harness.Result result =
        Harness.run(
            new SampleMove.Remove("* a"),
            file,
            0,
            preferences,
            LocalDateTime.of(2024, 2, 29, 14, 5));
    assertEquals("", assertInstanceOf(Harness.Result.Written.class, result).after().text());
  }

  /** The changes of several files are not samples: the fuzzer leaves them to the replay. */
  @Test
  void featuresOfSeveralFilesAreNoFinding() {
    assertEquals(List.of(), findings(List.of(new SampleMove())));
  }

  @Test
  void aWrongPlanIsFoundOnceAndCanBeMadeAgain() throws IOException {
    List<OperationFuzzer.Finding> findings =
        findings(List.of(new One(new SampleOperations.Wrong(SampleOperations.Fault.DELTA))));

    OperationFuzzer.Finding first = findings.getFirst();
    assertTrue(first.property().startsWith("the gate refuses [HEADLINE_DIFFERS"), first.property());
    assertEquals(
        findings.size(),
        findings.stream().map(OperationFuzzer.Finding::property).distinct().count());
    assertTrue(printed().contains("--target operations --minutes 0 --seed " + first.seed()));
    assertEquals(
        FuzzedFiles.input(first.seed()).text(),
        Files.readString(directory.resolve("operations-" + first.seed() + ".org")));
  }

  @Test
  void anExceptionIsNamedWithoutItsMessage() {
    List<OperationFuzzer.Finding> findings =
        findings(
            List.of(
                new One(
                    new Computed(situation -> {
                      throw new IllegalStateException(
                          situation.file().document().text() + "secret");
                    }))));

    assertEquals(1, findings.size());
    assertTrue(
        findings
            .getFirst()
            .property()
            .startsWith("java.lang.IllegalStateException at orgami.engine.operations."));
    assertFalse(printed().contains("secret"));
  }

  @Test
  void aSecondRunIsMadeOnTheResult() {
    // Adds a line, then stops at it.
    Function<Situation, Outcome> once =
        situation -> {
          if (situation.file().document().text().contains("\ntext\n")) {
            throw new IllegalStateException();
          }
          return new SampleOperations.Wrong(SampleOperations.Fault.NONE).plan(situation);
        };
    assertTrue(
        findings(List.of(new One(new Computed(once)))).stream()
            .anyMatch(finding -> finding.property().startsWith("again: ")));
  }

  @Test
  void theCommandSaysHowItEnded() throws InterruptedException {
    assertEquals(0, run("--target", "operations", "--minutes", "0", "--seed", "7"));
    String lines = printed().replace(System.lineSeparator(), "\n");
    assertTrue(lines.startsWith("seed 7\n1 files"), lines);
    assertTrue(lines.endsWith("no finding\n"), lines);
    assertEquals(0, run("0"));

    assertEquals(2, run("--target", "parser"));
    assertEquals(2, run("--minutes", "-1"));
    assertEquals(2, run("--seed"));
    assertEquals(2, run("--seed", "x"));
    assertEquals(2, run("--other", "1"));
  }

  private int run(String... arguments) throws InterruptedException {
    return OperationFuzz.run(List.of(arguments), 1, Optional.empty(), out(), out());
  }
}
