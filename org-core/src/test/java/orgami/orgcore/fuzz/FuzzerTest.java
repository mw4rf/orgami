package orgami.orgcore.fuzz;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.orgcore.inline.Emphasis;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.ZerothSection;

/** The fuzzer finds bugs that are put there for it, and says what it found without quoting it. */
class FuzzerTest {
  private static final int INPUTS = 5_000;

  @TempDir private Path directory;

  private final ByteArrayOutputStream printed = new ByteArrayOutputStream();

  @Test
  void aWrongSpanIsFoundAndMinimised() throws IOException {
    FuzzTarget target = FuzzTarget.parser(new DocumentProperties(FuzzerTest::shortenedParagraph));

    Fuzzer.Finding finding = findOnly(target, "tiling");

    String smallest = new String(Files.readAllBytes(finding.file()), StandardCharsets.UTF_16BE);
    assertEquals(finding.length(), smallest.length());
    // A bar, a line feed and a paragraph of two characters.
    assertEquals(4, smallest.length());
    assertTrue(smallest.startsWith("|\n"));
    assertArrayEquals(target.encode(smallest), Files.readAllBytes(finding.file()));
    assertEquals(Optional.of("tiling"), Fuzzer.brokenProperty(target, smallest));
  }

  /** Loses the last character of a paragraph that directly follows a table at the start. */
  private static Document shortenedParagraph(SourceText source, SyntaxSettings settings) {
    Document document = OrgParser.parse(source, settings);
    if (document.zerothSection().isEmpty()) {
      return document;
    }
    ZerothSection section = document.zerothSection().get();
    List<Element> elements = new ArrayList<>(section.elements());
    for (int i = 1; i < elements.size(); i++) {
      if (elements.get(i - 1) instanceof Table
          && elements.get(i) instanceof Paragraph(Span span)
          && span.length() > 1) {
        elements.set(i, new Paragraph(new Span(span.start(), span.end() - 1)));
      }
    }
    return new Document(
        source,
        document.byteOrderMark(),
        Optional.of(new ZerothSection(section.span(), elements)),
        document.entries());
  }

  @Test
  void anObjectThatLeavesItsHostIsFound() {
    FuzzTarget target =
        FuzzTarget.inline(
            new InlineProperties((source, host) ->
                InlineParser.parse(source, host).stream()
                    .map(object -> longer(source, object))
                    .toList()));

    findOnly(target, "inline inside host");
  }

  private static InlineObject longer(SourceText source, InlineObject object) {
    Span span = object.span();
    return object instanceof Emphasis emphasis && span.end() == source.length()
        ? new Emphasis(new Span(span.start(), span.end() + 1), emphasis.style(), emphasis.text())
        : object;
  }

  @Test
  void anExceptionIsNamedWithoutItsMessage() {
    FuzzTarget target =
        FuzzTarget.parser(
            new DocumentProperties((source, settings) -> {
              if (source.text().contains("DEADLINE")) {
                throw new IllegalStateException("cannot read " + source.text());
              }
              return OrgParser.parse(source, settings);
            }));

    Fuzzer.Finding finding = findOnly(target, "java.lang.IllegalStateException at ");

    assertEquals("DEADLINE".length(), finding.length());
    assertFalse(printed().contains("DEADLINE"));
    assertFalse(printed().contains("cannot read"));
  }

  @Test
  void anInputCanBeMadeAgainFromTheSeedPrinted() {
    FuzzTarget target = FuzzTarget.parser(new DocumentProperties(FuzzerTest::shortenedParagraph));

    Fuzzer.Finding finding = findOnly(target, "tiling");

    String input = target.input(finding.inputSeed());
    assertEquals(Optional.of("tiling"), Fuzzer.brokenProperty(target, input));
    assertTrue(printed().contains("--minutes 0 --target parser --seed " + finding.inputSeed()));
  }

  @Test
  void timeBeyondTheBudgetIsFound() {
    TimeBudget budget = new TimeBudget(1_000_000, 10);

    PropertyViolation violation =
        assertThrows(PropertyViolation.class, () -> budget.run("x", 1_000, () -> work(20)));

    assertEquals("linear time: x", violation.property());
  }

  @Test
  void oneSlowRunIsNotAFinding() {
    int[] runs = {0};

    int result = new TimeBudget(15_000_000_000L, 0).run("x", 0, () -> ++runs[0]);
    assertEquals(1, result);

    runs[0] = 0;
    new TimeBudget(15_000_000, 0).run("x", 0, () -> runs[0]++ == 0 ? work(40) : 0);
    assertTrue(runs[0] >= 2, "runs: " + runs[0]);
  }

  /** Waiting takes no time of the processor, however busy the machine is. */
  @Test
  void waitingIsNotAFinding() {
    new TimeBudget(10_000_000, 0)
        .run(
            "x",
            0,
            () -> {
              LockSupport.parkNanos(30_000_000);
              return 0;
            });
  }

  /** Keeps the processor busy. */
  private static int work(int millis) {
    ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    long end = threads.getCurrentThreadCpuTime() + millis * 1_000_000L;
    int turns = 0;
    while (threads.getCurrentThreadCpuTime() < end) {
      turns++;
    }
    return turns;
  }

  @Test
  void theSmallestFailingTextHasNothingToRemove() {
    String input = "abc\n".repeat(50) + "[x" + "def ".repeat(50) + "]";

    assertEquals(
        "[]",
        Minimiser.minimise(
            input, text -> text.indexOf('[') >= 0 && text.lastIndexOf(']') > 0, Long.MAX_VALUE));
  }

  @Test
  void theCommandSaysHowItEnded() throws InterruptedException {
    assertEquals(0, run("--minutes", "0", "--seed", "7", "--target", "timestamp"));
    assertTrue(printed().startsWith("seed 7\ntimestamp "), printed());
    assertTrue(printed().endsWith("no finding\n"), printed());

    assertEquals(2, run("--target", "nothing"));
    assertEquals(2, run("--minutes", "-1"));
    assertEquals(2, run("--seed"));
    assertEquals(2, run("--seed", "x"));
    assertEquals(2, run("--other", "1"));
  }

  @Test
  void aNumberAloneIsTheNumberOfMinutes() {
    assertEquals(3, FuzzMain.Options.parse(List.of("3"), 5).minutes());
    assertEquals(5, FuzzMain.Options.parse(List.of("--target", "all"), 5).targets().size());
    assertEquals(5, FuzzMain.Options.parse(List.of(), 5).seed());
  }

  private int run(String... arguments) throws InterruptedException {
    PrintStream out = new PrintStream(printed, true, StandardCharsets.UTF_8);
    return FuzzMain.run(List.of(arguments), 1, directory, out, out);
  }

  /** Runs a target and returns the finding, of which there must be one with this property. */
  private Fuzzer.Finding findOnly(FuzzTarget target, String property) {
    PrintStream out = new PrintStream(printed, true, StandardCharsets.UTF_8);
    List<Fuzzer.Finding> findings =
        new Fuzzer(List.of(target), 1, directory, out).runInputs(INPUTS);

    assertEquals(1, findings.size());
    assertTrue(findings.getFirst().property().startsWith(property), findings.getFirst().property());
    return findings.getFirst();
  }

  /**
   * What was printed, for a terminal and so with the line ends of the system, here as {@code \n}.
   */
  private String printed() {
    return printed.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
  }
}
