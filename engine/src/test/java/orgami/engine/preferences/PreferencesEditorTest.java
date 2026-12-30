package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Whole texts are compared, so that a byte changed anywhere else fails the test. */
class PreferencesEditorTest {
  private static final PreferencePath DONE = PreferencePath.of("log", "done");

  private final PreferencesEditor editor = new PreferencesEditor();
  private final String sample = Texts.text(Texts.SAMPLE);

  @ParameterizedTest
  @ValueSource(strings = {Texts.SAMPLE, Texts.CONFIG_DOCUMENT, Texts.EVERY_KEY})
  void settingTheSameValueKeepsEveryByte(String resource) {
    byte[] content = Texts.bytes(resource);
    String text = new String(content, StandardCharsets.UTF_8);
    PreferencesResult read = new PreferencesReader().read(text);

    String word = read.preferences().log().done().word();
    PreferencesEdit edit = editor.set(text, DONE, word);

    assertArrayEquals(content, done(edit).text().getBytes(StandardCharsets.UTF_8));
    assertEquals(read, done(edit).result());
  }

  @Test
  void oneValueChangesItsOwnBytesOnly() {
    assertSampleEdit(editor.set(sample, DONE, "note"), "\ndone = \"time\"", "\ndone = \"note\"");
    assertSampleEdit(
        editor.set(sample, PreferencePath.of("tags", "column"), -77L),
        "\ncolumn = 0\n",
        "\ncolumn = -77\n");
    assertSampleEdit(
        editor.set(sample, PreferencePath.of("safety", "dry_run"), true),
        "dry_run = false",
        "dry_run = true");
    assertSampleEdit(
        editor.set(sample, PreferencePath.of("ui", "font_scale"), 1.25),
        "font_scale = 1.0",
        "font_scale = 1.25");
  }

  @Test
  void valueInsideAnArrayOfTables() {
    PreferencePath block = PreferencePath.of("view").item(3).key("block").item(1);
    assertSampleEdit(
        editor.set(sample, block.key("group_by"), "tag"),
        "sum = \"BILL_TIME\"\n  group_by = \"category\"",
        "sum = \"BILL_TIME\"\n  group_by = \"tag\"");
    assertSampleEdit(
        editor.set(sample, block.key("sort"), List.of("priority")),
        "sum = \"BILL_TIME\"\n  group_by = \"category\"\n",
        "sum = \"BILL_TIME\"\n  group_by = \"category\"\n  sort = [\"priority\"]\n");
    assertSampleEdit(
        editor.set(
            sample,
            PreferencePath.of("capture", "template").item(3).key("target").key("file"),
            "x"),
        "file = \"agenda/todo.org\"",
        "file = \"x\"");
  }

  @Test
  void listKeepsTheLayoutOfItsOtherItems() {
    PreferencePath path = PreferencePath.of("tags", "persistent");
    List<String> tags = new PreferencesReader().read(sample).preferences().tags().persistent();

    assertSampleEdit(
        editor.set(sample, path, insert(tags, 5, "new")),
        "\"audience\", ",
        "\"new\",\n  \"audience\", ");
    assertSampleEdit(
        editor.set(sample, path, insert(tags, tags.size(), "new")),
        "\"PT\",\n]",
        "\"PT\",\n  \"new\",\n]");
    assertSampleEdit(editor.set(sample, path, without(tags, 5)), "\"audience\", ", "");
  }

  private static List<String> insert(List<String> list, int index, String item) {
    List<String> copy = new ArrayList<>(list);
    copy.add(index, item);
    return copy;
  }

  private static List<String> without(List<String> list, int index) {
    List<String> copy = new ArrayList<>(list);
    copy.remove(index);
    return copy;
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          [ 'a', # 1/  # 2/  'b' ] | a,b,c | [ 'a', # 1/  # 2/  'b',/  "c"/]
          [ 'a', # 1/  # 2/  'b' ] | x,b   | [ "x", # 1/  # 2/  'b' ]
          ['a','b','c']            | c,b,a | ["c",'b',"a"]
          ['a','b','c']            | z     | ["z"]
          ['a','b','c']            | a,c   | ['a', 'c']
          []                       | a,b   | ["a", "b"]
          ['a','a','a']            | a,a   | ['a','a']
          ['a','a']                | a,a,a | ['a','a', "a"]
          """)
  void listItems(String before, String items, String after) {
    String start = "# top/tags.persistent = ".replace('/', '\n');

    assertEquals(
        start + after.replace('/', '\n') + " # end\n",
        done(editor.set(
                start + before.replace('/', '\n') + " # end\n",
                PreferencePath.of("tags", "persistent"),
                List.of(items.split(","))))
            .text());
  }

  @Test
  void absentKeyIsAdded() {
    assertSampleEdit(
        editor.set(sample, PreferencePath.of("todo", "keyword", "ONGOING", "key"), "o"),
        "color = \"teal\"\n",
        "color = \"teal\"\nkey = \"o\"\n");
    assertSampleEdit(
        editor.set(sample, PreferencePath.of("shortcuts", "open note"), "Cmd-O"),
        "\"capture\" = \"Cmd-N\"\n",
        "\"capture\" = \"Cmd-N\"\n\"open note\" = \"Cmd-O\"\n");
  }

  @Test
  void absentTableIsAdded() {
    assertEquals("[log]\ndone = \"time\"\n", done(editor.set("", DONE, "time")).text());
    assertEquals(
        "# mine\n\n[ui]\ntheme = \"dark\" # night\n\n[log]\ndone = \"time\"\n",
        done(editor.set("# mine\n\n[ui]\ntheme = \"dark\" # night\n", DONE, "time")).text());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          [log]\\r\\ndone='none'\\r\\n     | [log]\\r\\ndone="time"\\r\\n
          [log]\\r\\ndone='none'\\n#\\r\\n   | [log]\\r\\ndone="time"\\n#\\r\\n
          [log]\\r\\nrepeat='none'\\r\\n   | [log]\\r\\nrepeat='none'\\r\\ndone = "time"\\r\\n
          [log]\\ndone="none"           | [log]\\ndone="time"
          log = { done = "none" } # é   | log = { done = "time" } # é
          log.done   =\\t"none"\\t#\\n   | log.done   =\\t"time"\\t#\\n
          # 😀\\nlog.done="none" # 😀     | # 😀\\nlog.done="time" # 😀
          <BOM>log.done = "none"       | <BOM>log.done = "time"
          x = 1\\n[y]\\n[log]\\ndone="none" # z | x = 1\\n[y]\\n[log]\\ndone="time" # z
          """)
  void unusualTextKeepsItsShape(String before, String after) {
    assertEquals(
        after.translateEscapes().replace("<BOM>", "\ufeff"),
        done(editor.set(before.translateEscapes().replace("<BOM>", "\ufeff"), DONE, "time"))
            .text());
  }

  @Test
  void specialCharactersAreEscaped() {
    String value = "a\"b\\c\nd\té😀\u0007";
    PreferencesEdit edit = editor.set("", PreferencePath.of("git", "commit_message"), value);

    assertEquals(value, done(edit).result().preferences().git().commitMessage());
  }

  @Test
  void fileWithAnErrorIsRefused() {
    for (String text : List.of("log.done = \n", "[ui]\ntheme = 1\n")) {
      PreferencesEdit.Refused refused = refused(editor.set(text, DONE, "time"));
      assertEquals("the file has errors", refused.reason().english());
      assertFalse(refused.problems().isEmpty());
    }
  }

  @Test
  void invalidValueIsRefused() {
    PreferencesEdit.Refused refused = refused(editor.set(sample, DONE, "later"));

    assertEquals("the file would become invalid", refused.reason().english());
    assertEquals("log.done", refused.problems().getFirst().path());
  }

  @Test
  void impossiblePathIsRefused() {
    for (PreferencePath path :
        List.of(
            new PreferencePath(List.of()),
            PreferencePath.of("view").item(9).key("name"),
            PreferencePath.of("view").key("name"),
            PreferencePath.of("log").item(0),
            PreferencePath.of("log", "done", "x"),
            PreferencePath.of("none").item(0))) {
      refused(editor.set(sample, path, "x"));
    }
  }

  /** What the check says of texts that an editor with a defect could return. */
  @Test
  void checkSeesAnyOtherChange() {
    String before = "# a\n[log] # b\ndone = 'none'\n\n[ui]\ntheme='dark'\n";
    List<Object> path = DONE.steps();

    assertTrue(check(before, before.replace("'none'", "'time'"), path));
    assertFalse(check(before, before, path), "not done");
    assertFalse(check(before, before.replace("'none'", "'time'").replace("dark", "light"), path));
    assertFalse(check(before, before.replace("'none'", "'time'").replace(" # b", ""), path));
    assertFalse(
        check(before, before.replace("[log] # b\ndone = 'none'", "[log]  # b\ndone='time'"), path));
    assertFalse(
        check(before, before.replace("'none'", "'time'").replace("theme='dark'\n", ""), path));
    assertFalse(check(before, before.replace("'none'", "'time"), path));

    String respaced = before.replace("'none'", "'time'").replace("theme='dark'", "theme = 'dark'");
    assertFalse(check(before, respaced, path), "layout after the value");

    List<Object> added = List.of("log", "repeat");
    String inserted = before.replace("'none'\n", "'none'\nrepeat = 'time'\n");
    assertTrue(check(before, inserted, added));
    assertFalse(check(before, inserted.replace("theme='dark'", "theme = 'dark'"), added));
  }

  @Test
  void checkSeesALostCommentWhenAnItemIsRemoved() {
    String before = "a = [ # 1\n 'x', # 2\n 'y' # 3\n]\n";
    List<Object> path = List.of("a");
    List<String> left = List.of("y");

    assertTrue(PreferencesEditor.isExactly(before, "a = [ # 1\n 'y' # 3\n]\n", path, left));
    assertFalse(PreferencesEditor.isExactly(before, "a = [ # 3\n 'y' # 1\n]\n", path, left));
  }

  private static boolean check(String before, String after, List<Object> path) {
    return PreferencesEditor.isExactly(before, after, path, "time");
  }

  private void assertSampleEdit(PreferencesEdit edit, String old, String replacement) {
    assertEquals(2, (" " + sample + " ").split(Pattern.quote(old)).length, "found once");
    assertEquals(sample.replace(old, replacement), done(edit).text());
  }

  private static PreferencesEdit.Done done(PreferencesEdit edit) {
    return assertInstanceOf(PreferencesEdit.Done.class, edit, edit::toString);
  }

  private static PreferencesEdit.Refused refused(PreferencesEdit edit) {
    return assertInstanceOf(PreferencesEdit.Refused.class, edit);
  }
}
