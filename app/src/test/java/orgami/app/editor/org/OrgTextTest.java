package orgami.app.editor.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/**
 * The styles kept up to date edit by edit are those of the whole text read at once by the parser.
 */
class OrgTextTest {
  private static final Path FIXTURES = Path.of("../fixtures/synthetic");
  private static final SettingsReader READER = new SettingsReader(Preferences.DEFAULTS);

  /** What changes the meaning of other lines, beside plain text. */
  private static final List<String> FRAGMENTS =
      List.of(
          "word",
          " ",
          "\n",
          "\r\n",
          "\r",
          "\n\n\n",
          "* ",
          "*",
          "\n* TODO new\n",
          "\n** A :tag:\n",
          ":END:\n",
          ":NOTES:\n",
          "\n:PROPERTIES:\n:A: b\n:END:\n",
          "#+begin_src java\n",
          "#+end_src\n",
          "#+begin_quote\n",
          "#+end_quote\n",
          "/* \"",
          "*/",
          "- [ ] item\n",
          "  ",
          "| a | b |\n",
          "#+TODO: DONE | TODO\n",
          "#+TODO: NEXT PAUSE\n",
          "NEXT ",
          "[[x][",
          "]]",
          "*b",
          "=",
          "SCHEDULED: <2027-01-04 Mon>\n",
          "\uFEFF",
          "[#B] ",
          "COMMENT ",
          ": ",
          "# ");

  private TextDocument document;
  private OrgText text;

  private void load(String content) {
    document = new TextDocument();
    document.load(content);
    text = new OrgText(document, OrgSample.SETTINGS);
    document.addListener(change -> text.follow(change));
  }

  private void replace(int line, int column, int endLine, int endColumn, String replacement) {
    document.replace(
        new TextPoint(line, column),
        new TextPoint(endLine, endColumn),
        replacement,
        Selection.START);
  }

  private List<LineStyle> styles() {
    return IntStream.range(0, document.lineCount())
        .mapToObj(line -> text.style(document, line))
        .toList();
  }

  /** The whole text, parsed at once: nothing here is cut into parts. */
  private static List<LineStyle> stylesAtOnce(TextDocument document) {
    OrgFile file = READER.read(Path.of("any.org"), SourceText.of(document.text()));
    LinePainter painter =
        new LinePainter(
            file.document(), file.settings().keywords()::isDone, EditorPreferences.DEFAULTS);
    return IntStream.range(0, document.lineCount())
        .mapToObj(line -> painter.style(line, document.line(line).length()))
        .toList();
  }

  /** Numbers only: the text of a fixture goes in no message. */
  private void compare(String where) {
    List<LineStyle> kept = styles();
    List<LineStyle> atOnce = stylesAtOnce(document);
    List<Integer> different =
        IntStream.range(0, kept.size())
            .filter(line -> !kept.get(line).equals(atOnce.get(line)))
            .boxed()
            .toList();
    assertEquals(List.of(), different, "lines, " + where);
  }

  private static List<Path> fixtures() throws IOException {
    try (Stream<Path> files = Files.list(FIXTURES)) {
      List<Path> found =
          files
              .filter(file -> file.toString().endsWith(".org"))
              .sorted(Comparator.comparing(Path::toString))
              .toList();
      assertTrue(found.size() >= 14, "fixtures found: " + found.size());
      return found;
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Test
  void anyEditGivesTheStylesOfTheWholeText() throws IOException {
    List<Path> files = fixtures();
    List<String> texts = new ArrayList<>(files.stream().map(OrgTextTest::read).toList());
    texts.add(String.join("\n", texts));
    texts.add(OrgSample.TEXT);
    for (int file = 0; file < texts.size(); file++) {
      for (int seed = 0; seed < 6; seed++) {
        Random random = new Random(1_000L * file + seed);
        load(texts.get(file));
        compare("text " + file);
        for (int step = 0; step < 50; step++) {
          edit(random);
          // Not after each edit, or a part would never be void twice.
          if (random.nextInt(4) > 0) {
            compare("text " + file + ", seed " + seed + ", step " + step);
          }
        }
      }
    }
  }

  private void edit(Random random) {
    switch (random.nextInt(10)) {
      case 0 -> document.undo();
      case 1 -> document.redo();
      default -> {
        int line = random.nextInt(document.lineCount());
        int endLine = Math.min(document.lineCount() - 1, line + Math.max(0, random.nextInt(8) - 4));
        // Often at the start of a line, where the marks of Org are.
        TextPoint a = new TextPoint(line, random.nextBoolean() ? 0 : column(random, line));
        TextPoint b = new TextPoint(endLine, random.nextBoolean() ? 0 : column(random, endLine));
        TextPoint end = random.nextInt(3) == 0 && a.compareTo(b) < 0 ? b : a;
        String inserted =
            random.nextInt(4) == 0 ? "" : FRAGMENTS.get(random.nextInt(FRAGMENTS.size()));
        document.replace(a, end, inserted, Selection.START);
      }
    }
  }

  private int column(Random random, int line) {
    return random.nextInt(document.line(line).length() + 1);
  }

  /** The mark is no part of the first line: a headline there is one, with its lines below it. */
  @Test
  void aByteOrderMarkHidesNoHeadline() {
    for (String first : List.of("* A", "#+TITLE: t", "- a", "| a | b |")) {
      load(first + "\nmore\n** B\nmore\n* C\n");
      List<String> classes = styles().stream().map(LineStyle::classes).map(List::toString).toList();
      List<OptionalInt> folds = folds();
      load("\uFEFF" + first + "\nmore\n** B\nmore\n* C\n");
      assertEquals(classes, styles().stream().map(LineStyle::classes).map(List::toString).toList());
      assertEquals(folds, folds(), "folds below " + first);
      assertEquals(
          first.startsWith("*") ? OptionalInt.of(3) : OptionalInt.empty(), folds.getFirst());
      replace(1, 0, 1, 0, "x");
      compare("after a mark");
    }
  }

  private List<OptionalInt> folds() {
    return IntStream.range(0, document.lineCount()).mapToObj(text::lastOfFold).toList();
  }

  @Test
  void aBlockThatOpensChangesTheLinesBelow() {
    load("* A\nsome *bold* text\n#+end_src\n* B\nmore\n");
    List<LineStyle> before = styles();

    replace(1, 0, 1, 0, "#+begin_src sh\n");

    assertEquals(List.of(OrgStyles.BLOCK_LINE), text.style(document, 2).classes());
    assertEquals(List.of(OrgStyles.BLOCK_LINE), text.style(document, 3).classes());
    compare("opened");
    document.undo();
    assertEquals(before, styles());
  }

  @Test
  void aDeclarationOfKeywordsChangesEveryHeadline() {
    load("* TODO one\n* NEXT two\n* DONE three\n\n");
    assertEquals(OrgStyles.TODO, keywordOf(0));

    replace(3, 0, 3, 0, "#+TODO: NEXT | TODO");

    assertEquals(OrgStyles.DONE, keywordOf(0));
    assertEquals(OrgStyles.TODO, keywordOf(1));
    assertEquals(List.of("org-headline", "org-level-1"), text.style(document, 2).classes());
    assertEquals(1, text.style(document, 2).ranges().size(), "DONE is no keyword of the file");
    compare("declared");
    replace(3, 0, 3, 1, "");
    assertEquals(OrgStyles.TODO, keywordOf(0));
    compare("no longer declared");
  }

  private String keywordOf(int line) {
    return text.style(document, line).ranges().get(1).classes().getFirst();
  }

  /** A part of a file has the keywords of the file, whose lines it does not hold. */
  @Test
  void theSettingsMayComeFromElsewhere() {
    load("* NEXT one\n");
    assertEquals(1, text.style(document, 0).ranges().size());

    var ofFile = READER.read(Path.of("any.org"), SourceText.of("#+TODO: OPEN | NEXT\n")).settings();
    text.setSettings(_ -> ofFile);

    assertEquals(OrgStyles.DONE, keywordOf(0));
  }

  @Test
  void aKeyParsesTheEntryItIsInAndKeepsTheOtherStyles() {
    load("text\n* A\nbody\n** B\nbody\n* C\nbody\n");
    List<LineStyle> before = styles();
    int parses = text.parses;

    replace(4, 4, 4, 4, "x");
    List<LineStyle> after = styles();

    assertEquals(1, text.parses - parses);
    for (int line : new int[] {0, 1, 2, 5, 6}) {
      assertSame(before.get(line), after.get(line), "line " + line);
    }
    replace(2, 4, 2, 4, "\nnew");
    assertEquals(after.get(6), text.style(document, 7));
    assertEquals(1, text.parses - parses, "the parts below only moved");
    compare("moved");
  }

  @Test
  void onlyWhatIsAskedForIsParsed() {
    load("* A\nbody\n".repeat(1_000));
    int parses = text.parses;
    text.style(document, 1_000);
    text.style(document, 1_001);
    assertEquals(1, text.parses - parses);
  }
}
