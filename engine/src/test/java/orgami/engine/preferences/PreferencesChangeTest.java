package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.preferences.PreferencesChange.Exchange;
import orgami.engine.preferences.PreferencesChange.Insert;
import orgami.engine.preferences.PreferencesChange.Remove;
import orgami.engine.preferences.PreferencesChange.Set;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlNode;

/** Changes that add, remove and move, and several changes at once. */
class PreferencesChangeTest {
  private static final PreferencePath VIEW = PreferencePath.of("view");
  private static final PreferencePath TARGETS = PreferencePath.of("refile", "targets");

  private static final String VIEWS =
      """
      # mine
      [ui]
      theme = "dark" # night

      # --- Views ---

      # the first
      [[view]]
      name = "A" # a
        # its list
        [[view.block]]
        query = "todo:X"
      # tail of A

      [[view]]
      name = "B"
      odd = 1

        [[view.block]]
        query = '''
      # no comment
      '''

        [[view.block]]
        query = "todo:Z"
      # tail of B

      # --- Capture ---
      [capture]
      position = "ask"
      """;

  private static final String A = piece("# the first\n", "# tail of A\n");
  private static final String B = piece("[[view]]\nname = \"B\"", "# tail of B\n");

  private static String piece(String first, String last) {
    return VIEWS.substring(VIEWS.indexOf(first), VIEWS.indexOf(last) + last.length());
  }

  /**
   * Half a surrogate pair has no UTF-8 form: the file would hold another text. The library that
   * writes TOML refuses it in a value and in a key, and its parser anywhere in a text, so the
   * editor needs no check of its own as long as this holds.
   */
  @Test
  void whatAFileCannotHoldIsRefused() {
    String half = "Private\ud83d";
    PreferencePath tags = PreferencePath.of("tags");
    for (PreferencesChange change :
        List.of(
            new Set(VIEW.item(0).key("name"), half),
            new Set(tags.key("persistent"), List.of("a", half)),
            new Set(tags.key("color").key(half), "red"),
            new Insert(VIEW, 2, Map.of("name", half, "block", List.of(Map.of("query", "done")))),
            new Insert(VIEW, 2, Map.of("name", "C", "block", List.of(Map.of("query", half)))),
            new Insert(TARGETS, 0, Map.of("scope", "workspace", "max_level", 1L, half, 1L)))) {
      refused(VIEWS, change);
    }
    for (String text :
        List.of("# \ud83d\n", "[strange]\nkey = '\ud83d'\n", "[strange]\n\"\ud83d\" = 1\n")) {
      refused(text, new Set(PreferencePath.of("ui", "theme"), "light"));
    }
    assertFalse(
        refused(VIEWS, new Set(VIEW.item(0).key("name"), half))
            .reason()
            .english()
            .contains("Priv"));
    assertTrue(
        applied(VIEWS, new Set(VIEW.item(0).key("name"), "\ud83d\ude00")).contains("\ud83d\ude00"));
  }

  @Test
  void neighboursExchangeTheirLinesWithTheirComments() {
    String expected = VIEWS.replace(A + "\n" + B, B + "\n" + A);

    assertFalse(expected.equals(VIEWS));
    assertEquals(expected, applied(VIEWS, new Exchange(VIEW, 0)));
    assertEquals(VIEWS, applied(expected, new Exchange(VIEW, 0)));
    assertEquals(
        VIEWS
            .replace("todo:Z", "?")
            .replace("'''\n# no comment\n'''", "\"todo:Z\"")
            .replace("\"?\"", "'''\n# no comment\n'''")
            .replace("\n# tail of B\n", "\n")
            .replace("query = \"todo:Z\"\n", "query = \"todo:Z\"\n# tail of B\n"),
        applied(VIEWS, new Exchange(VIEW.item(1).key("block"), 0)));
  }

  @Test
  void theLastLineMayLackItsEnd() {
    for (String line : List.of("\n", "\r\n")) {
      String text = "[[view]]\nname='A'\n[[view.block]]\nquery='a'\n\n[[view]]\nname='B'";
      text = (text + "\n[[view.block]]\nquery='b'").replace("\n", line);
      String expected =
          "[[view]]\nname='B'\n[[view.block]]\nquery='b'\n\n[[view]]\nname='A'\n[[view.block]]";
      expected = (expected + "\nquery='a'").replace("\n", line);
      assertEquals(expected, applied(text, new Exchange(VIEW, 0)));
    }
  }

  @Test
  void anItemGoesWithItsCommentsAndNothingElse() {
    assertEquals(VIEWS.replace(A + "\n", ""), applied(VIEWS, new Remove(VIEW.item(0))));
    assertEquals(VIEWS.replace(B + "\n", ""), applied(VIEWS, new Remove(VIEW.item(1))));
    // The array goes with its last item: an empty one would not mean the default.
    String none = applied(VIEWS, new Remove(VIEW.item(1)), new Remove(VIEW.item(0)));
    assertEquals(VIEWS.replace(A + "\n", "").replace(B + "\n", ""), none);
  }

  @Test
  void anItemIsAddedInItsPlace() {
    Map<String, Object> block = Map.of("query", "todo:N");
    Map<String, Object> view = new LinkedHashMap<>();
    view.put("name", "N");
    view.put("block", List.of(block));
    String written = "[[view]]\nname = \"N\"\n\n[[view.block]]\nquery = \"todo:N\"\n";

    assertEquals(VIEWS.replace(B, written + "\n" + B), applied(VIEWS, new Insert(VIEW, 1, view)));
    assertEquals(VIEWS.replace(B, B + "\n" + written), applied(VIEWS, new Insert(VIEW, 2, view)));
    assertEquals(written, applied("", new Insert(VIEW, 0, view)));
    refused("", new Insert(VIEW, 1, view));
  }

  @Test
  void anArrayThatIsNotThereYetIsMade() {
    Map<String, Object> template = new LinkedHashMap<>();
    template.put("name", "N");
    template.put("target", Map.of("ask", true));

    assertEquals(
        VIEWS + "\n[[capture.template]]\nname = \"N\"\ntarget = { ask = true }\n",
        applied(VIEWS, new Insert(PreferencePath.of("capture", "template"), 0, template)));
    assertEquals(
        "[[todo.sequence]]\ndone = [\"X\"]\n",
        applied(
            "",
            new Insert(PreferencePath.of("todo", "sequence"), 0, Map.of("done", List.of("X")))));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          move   | targets = [{ scope = "workspace", max_level = 2 }, { scope = "workspace", max_level = 1 }] # c
          remove | targets = [{ scope = "workspace", max_level = 2 }] # c
          insert | targets = [{ max_level = 3, scope = "workspace" }, { scope = "workspace", max_level = 1 }, { scope = "workspace", max_level = 2 }] # c
          """)
  void anArrayOnOneLineKeepsItsNotation(String change, String expected) {
    String text =
        """
        [refile]
        targets = [{ scope = "workspace", max_level = 1 }, { scope = "workspace", max_level = 2 }] # c
        """;
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("max_level", 3L);
    item.put("scope", "workspace");

    assertEquals(
        "[refile]\n" + expected + "\n",
        applied(
            text,
            switch (change) {
              case "move" -> new Exchange(TARGETS, 0);
              case "remove" -> new Remove(TARGETS.item(0));
              default -> new Insert(TARGETS, 0, item);
            }));
  }

  @Test
  void aKeyGoesWithItsLine() {
    assertEquals(
        VIEWS.replace("theme = \"dark\" # night\n", ""),
        applied(VIEWS, new Remove(PreferencePath.of("ui", "theme"))));
    assertEquals(
        VIEWS.replace("odd = 1\n", ""), applied(VIEWS, new Remove(VIEW.item(1).key("odd"))));
    refused(VIEWS, new Remove(PreferencePath.of("ui", "density")));
  }

  @Test
  void theLastSettingOfAKeywordLeavesNothingBehind() {
    String sequence = "[[todo.sequence]]\ndone = [\"X\"]\n";
    PreferencePath keyword = PreferencePath.of("todo", "keyword", "X");
    String ui = "\n[ui]\ntheme = \"dark\"\n";

    for (String header : List.of("", "[todo.keyword]\n")) {
      assertEquals(
          sequence + ui,
          applied(
              sequence + "\n" + header + "[todo.keyword.X]\nkey = \"x\"\n" + ui,
              new Remove(keyword)));
    }
    String written = applied(sequence + ui, new Set(keyword.key("key"), "x"));
    assertEquals(
        Optional.of("x"),
        new PreferencesReader().read(written).preferences().todo().keyword("X").key());
  }

  /** Neither change is valid without the other. */
  @Test
  void onlyTheResultOfAllChangesMustBeValid() {
    PreferencePath highest = PreferencePath.of("priorities", "highest");
    PreferencePath lowest = PreferencePath.of("priorities", "lowest");
    PreferencePath standard = PreferencePath.of("priorities", "default");

    refused("", new Set(highest, "1"));
    assertEquals(
        "[priorities]\nhighest = \"1\"\nlowest = \"5\"\ndefault = \"3\"\n",
        applied("", new Set(highest, "1"), new Set(lowest, "5"), new Set(standard, "3")));

    PreferencesEdit.Refused refused = refused("", new Set(highest, "1"), new Set(lowest, "5"));
    assertEquals("priorities", refused.problems().getFirst().path());
  }

  @Test
  void aTableOnOneLineChangesItsKeys() {
    String text = "[[capture.template]]\nname = \"N\"\ntarget = { file = \"a\" } # to a\n";
    PreferencePath target = PreferencePath.of("capture", "template").item(0).key("target");

    assertEquals(
        text.replace("file = \"a\"", "selected = true"),
        applied(text, new Set(target.key("selected"), true), new Remove(target.key("file"))));
  }

  @Test
  void aFileWithAnErrorIsLeftAlone() {
    assertEquals(
        "the file has errors", refused("[ui]\ntheme = 1\n", new Remove(VIEW)).reason().english());
  }

  @Test
  void theCheckSeesWhatAnEditorWithADefectWouldDo() {
    PreferencesChange remove = new Remove(VIEW.item(0));
    String removed = VIEWS.replace(A + "\n", "");
    assertTrue(PreferencesEditor.isExactly(VIEWS, removed, remove));
    assertFalse(PreferencesEditor.isExactly(VIEWS, removed.replace(" # night", ""), remove));
    assertFalse(PreferencesEditor.isExactly(VIEWS, VIEWS, remove));

    // One piece of the text goes and the values are right, but two comments have become one.
    String two = "[strange]\nkept = 2 # two\ngone = 1 # one\n";
    Remove gone = new Remove(PreferencePath.of("strange", "gone"));
    assertTrue(PreferencesEditor.isExactly(two, "[strange]\nkept = 2 # two\n", gone));
    assertFalse(PreferencesEditor.isExactly(two, "[strange]\nkept = 2 # tne\n", gone));

    PreferencesChange exchange = new Exchange(VIEW, 0);
    String exchanged = applied(VIEWS, exchange);
    assertFalse(
        PreferencesEditor.isExactly(VIEWS, exchanged.replace("# tail of A\n", ""), exchange));
    assertFalse(
        PreferencesEditor.isExactly(VIEWS, exchanged.replace("  # its", "# its"), exchange));

    PreferencesChange insert = new Insert(VIEW, 2, Map.of("name", "N"));
    String inserted = VIEWS.replace(B, B + "[[view]]\nname = 'N'\n");
    assertTrue(PreferencesEditor.isExactly(VIEWS, inserted, insert));
    assertFalse(PreferencesEditor.isExactly(VIEWS, inserted + "\n", insert));
  }

  @Test
  void aDocumentTellsWhatTheFileGives() {
    PreferencesDocument document = PreferencesDocument.of(VIEWS.getBytes(StandardCharsets.UTF_8));

    assertEquals(VIEWS, document.text());
    assertEquals(Optional.of("dark"), document.value(PreferencePath.of("ui", "theme")));
    assertEquals(Optional.empty(), document.value(PreferencePath.of("ui", "density")));
    assertEquals(Optional.of("B"), document.value(VIEW.item(1).key("name")));
    assertEquals(Optional.empty(), document.value(VIEW.item(2).key("name")));
    assertFalse(document.toString().contains("dark"));
    assertEquals(PreferencesResult.class, PreferencesDocument.EMPTY.result().getClass());
  }

  // --- Any value of any file -------------------------------------------------

  private record Leaf(PreferencePath path, TomlNode node) {}

  /**
   * Gives each value of a file another one that the reader accepts. What is around the value is
   * compared with positions that the editor does not know of: those of a mark put in the text.
   */
  @ParameterizedTest
  @ValueSource(strings = {Texts.SAMPLE, Texts.CONFIG_DOCUMENT, Texts.EVERY_KEY})
  void anyValueChangesAlone(String resource) {
    long seed = 20261229;
    Random random = new Random(seed);
    String text = Texts.text(resource);
    int changed = 0;
    for (int round = 0; round < 3; round++) {
      String disturbed = round == 0 ? text : disturbed(text, random);
      if (round == 2) {
        disturbed = disturbed.replace("\n", "\r\n");
      }
      TomlDocument document = PreferencesReader.SYNTAX.parse(disturbed);
      assertEquals(List.of(), document.errors());
      Map<PreferencePath, Object> before = values(document.root());
      for (Leaf leaf : leaves(document.root())) {
        Object value = another(leaf.node().plain(), random);
        if (!(new PreferencesEditor().apply(disturbed, List.of(new Set(leaf.path(), value)))
            instanceof PreferencesEdit.Done done)) {
          continue; // Not a value for this key.
        }
        changed++;
        String place = resource + ", round " + round + ", " + leaf.path();
        Map<PreferencePath, Object> expected = new LinkedHashMap<>(before);
        expected.put(leaf.path(), value);
        assertEquals(expected, values(PreferencesReader.SYNTAX.parse(done.text()).root()), place);

        int start = leaf.node().position().offsetIn(disturbed);
        String head = disturbed.substring(0, start);
        assertTrue(done.text().startsWith(head), place);
        String tail = tail(disturbed, start);
        assertTrue(done.text().endsWith(tail), place);
      }
    }
    assertTrue(changed > 60, "changed " + changed);
  }

  /** What follows the line on which a value ends, which is found by reading the value alone. */
  private static String tail(String text, int start) {
    int end = text.indexOf('\n', start);
    while (end >= 0
        && !PreferencesReader.SYNTAX
            .parse("x = " + text.substring(start, end + 1))
            .errors()
            .isEmpty()) {
      int next = text.indexOf('\n', end + 1);
      // A value inside a table on one line is not read alone.
      if (next < 0 || text.substring(start, end).contains("}")) {
        break;
      }
      end = next;
    }
    return end < 0 ? "" : text.substring(end + 1);
  }

  /** Adds comments, empty lines and keys that nobody knows between the lines of a file. */
  private static String disturbed(String text, Random random) {
    StringBuilder result = new StringBuilder();
    boolean inside = false;
    int unknown = 0;
    for (String line : text.split("(?<=\n)")) {
      boolean plain = !inside && line.matches("\\s*(\"[^\"]*\"|[a-z_@]+) = .*\n");
      if (plain && random.nextInt(3) == 0) {
        result.append(
            switch (random.nextInt(4)) {
              case 0 -> "# note " + unknown++ + "\n";
              case 1 -> "\n";
              case 2 -> "   # indented = \"no value\"\n";
              default -> "x-" + unknown++ + " = [ 1, 2 ] # own\n";
            });
      }
      int marks = line.split("\"\"\"", -1).length - 1;
      boolean opens = line.matches(".*[\\[]\\s*\n");
      if (marks % 2 == 1) {
        inside = !inside;
      } else if (opens && !inside) {
        inside = true;
      } else if (inside && line.startsWith("]")) {
        inside = false;
      }
      result.append(line);
    }
    // In an open table each key means something: a number there is an error.
    return Pattern.compile("(?m)^(\\[(?:tags\\.(?:key|color)|shortcuts)\\]\n(?:(?!\\[).*\n?)*)")
        .matcher(result)
        .replaceAll(
            match -> Matcher.quoteReplacement(match.group().replaceAll("(?m)^x-\\d+ = .*\n", "")));
  }

  private static Object another(Object value, Random random) {
    List<String> words =
        List.of(
            "none",
            "time",
            "note",
            "never",
            "always",
            "dark",
            "day",
            "month",
            "ask",
            "today",
            "last-child",
            "file",
            "upper",
            "content",
            "sunday",
            "Z",
            "z",
            "x y",
            "4d",
            "::",
            "fr",
            "text",
            "integer",
            "compact",
            "warn",
            "refuse",
            "emacs",
            "off",
            "closed",
            "12:30",
            "é\"\\\n#");
    return switch (value) {
      case Boolean flag -> !flag;
      case Long number -> number + 1 + random.nextInt(2);
      case Double number -> number + 0.25;
      case List<?> list -> {
        List<Object> copy = new ArrayList<>(list);
        if (!copy.isEmpty() && random.nextBoolean()) {
          copy.remove(random.nextInt(copy.size()));
        } else {
          copy.add(random.nextInt(copy.size() + 1), "w" + random.nextInt(9));
        }
        yield copy;
      }
      default -> words.get(random.nextInt(words.size()));
    };
  }

  private static List<Leaf> leaves(TomlNode root) {
    List<Leaf> leaves = new ArrayList<>();
    collect(PreferencePath.ROOT, root, leaves);
    return leaves;
  }

  private static void collect(PreferencePath path, TomlNode node, List<Leaf> into) {
    switch (node) {
      case TomlNode.Table table ->
          table.entries().forEach((key, entry) -> collect(path.key(key), entry.value(), into));
      case TomlNode.Sequence array
          when array.items().stream().anyMatch(TomlNode.Table.class::isInstance) -> {
        for (int i = 0; i < array.items().size(); i++) {
          collect(path.item(i), array.items().get(i), into);
        }
      }
      default -> into.add(new Leaf(path, node));
    }
  }

  private static Map<PreferencePath, Object> values(TomlNode root) {
    Map<PreferencePath, Object> values = new LinkedHashMap<>();
    leaves(root).forEach(leaf -> values.put(leaf.path(), leaf.node().plain()));
    return values;
  }

  private static String applied(String text, PreferencesChange... changes) {
    PreferencesEdit edit = new PreferencesEditor().apply(text, List.of(changes));
    return assertInstanceOf(PreferencesEdit.Done.class, edit, edit::toString).text();
  }

  private static PreferencesEdit.Refused refused(String text, PreferencesChange... changes) {
    return assertInstanceOf(
        PreferencesEdit.Refused.class, new PreferencesEditor().apply(text, List.of(changes)));
  }
}
