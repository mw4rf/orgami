package orgami.orgcore.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.Trees;

/** The benchmark measures what it says; no time is checked, as the machine may be busy. */
class ParserBenchmarkTest {
  @Test
  void theSyntheticFileHasTheShapeOfAnAgenda() {
    String text = SyntheticAgenda.ofLines(20_000);
    Document document = OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS);

    assertEquals(20_000, document.source().lineCount());
    assertEquals(text, SyntheticAgenda.ofLines(20_000));
    int entries = count(document, Entry.class);
    assertBetween(1_600, 2_400, entries);
    assertBetween(entries - 1, entries, count(document, PropertyDrawer.class));
    assertBetween(entries * 7 / 10, entries * 8 / 10, count(document, PlanningLine.class));
    assertBetween(entries / 8, entries / 4, count(document, Drawer.class));
    assertBetween(entries / 8, entries / 4, count(document, Clock.class));
    assertBetween(entries / 2, 2 * entries, count(document, ListItem.class));
    assertBetween(entries / 2, 3 * entries, count(document, Paragraph.class));
    assertBetween(entries / 20, entries / 5, count(document, Table.class));
    assertBetween(entries / 20, entries / 5, count(document, Block.class));
  }

  @Test
  void theFilesOfTheWorkspaceDiffer(@TempDir Path directory) throws IOException {
    SyntheticWorkspace.write(directory, 3, 100);

    Set<String> texts = new HashSet<>();
    for (String name : List.of("bench1.org", "bench2.org", "bench3.org")) {
      String text = Files.readString(directory.resolve(name));
      assertEquals(100, text.lines().count());
      texts.add(text);
    }
    assertEquals(3, texts.size());
    try (Stream<Path> files = Files.list(directory)) {
      assertEquals(3, files.count());
    }
  }

  private static int count(Document document, Class<? extends Node> kind) {
    return Trees.all(document, kind).size();
  }

  private static void assertBetween(int least, int most, int actual) {
    assertTrue(least <= actual && actual <= most, actual + " not in " + least + ".." + most);
  }

  @Test
  void theCommandReportsEverySize() {
    ByteArrayOutputStream printed = new ByteArrayOutputStream();
    PrintStream out = new PrintStream(printed, true, StandardCharsets.UTF_8);

    new ParserBenchmark(out, 3, 2, 1, 1).run(List.of(100, 200, 400));

    String report = printed.toString(StandardCharsets.UTF_8);
    for (String expected : List.of("\n      100 ", "\n      200 ", "\n      400 ", "size^")) {
      assertTrue(report.contains(expected), report);
    }
  }

  @Test
  void theExponentTellsLinearFromQuadratic() {
    List<double[]> linear = List.of(new double[] {1, 3}, new double[] {10, 30});
    List<double[]> quadratic =
        List.of(new double[] {1, 3}, new double[] {10, 300}, new double[] {100, 30_000});

    assertEquals(1, ParserBenchmark.exponent(linear), 1e-9);
    assertEquals(2, ParserBenchmark.exponent(quadratic), 1e-9);
  }

  @Test
  void theMedianIsBetweenTheTwoValuesInTheMiddle() {
    assertEquals(2, Series.of(new double[] {9, 1, 2}).median());
    assertEquals(2.5, Series.of(new double[] {9, 1, 3, 2}).median());
    assertEquals(1, Series.of(new double[] {9, 1, 2}).min());
    assertEquals(9, Series.of(new double[] {9, 1, 2}).max());
  }
}
