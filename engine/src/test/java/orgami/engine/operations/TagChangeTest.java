package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.preferences.Preferences;

/** {@link RenameTag} and {@link RemoveTag}: what no command of Emacs does. */
class TagChangeTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Operation RENAME = new RenameTag("a", "b");
  private static final Operation REMOVE = new RemoveTag("a");

  private static String after(Operation operation, String text) {
    Preferences read = Files.preferences("tags.column = 0");
    return Replay.after(operation, Harness.file(read, text), 0, read, NOW).text();
  }

  private static Outcome outcome(Operation operation, String text) {
    Preferences read = Preferences.DEFAULTS;
    return operation.plan(new Situation(Harness.file(read, text), OptionalInt.empty(), read, NOW));
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '"',
      ignoreLeadingAndTrailingWhitespace = true,
      delimiter = '=',
      value = {
        ":a: = :b: = ''",
        ":a:c: = :b:c: = :c:",
        ":c:a: = :c:b: = :c:",
        ":c:a:d: = :c:b:d: = :c:d:",
        ":a:c:b: = :c:b: = :c:b:",
        ":a:a: = :b: = ''",
        "a = b = ''",
        "c a d = c b d = c d",
        ":a: :c: = :b: :c: = :c:",
        ":c:  :a: = :c:  :b: = :c:",
        ":aa:a-a: = :aa:a-a: = :aa:a-a:",
      })
  void theTagsOfTheFile(String value, String renamed, String removed) {
    line("#+FILETAGS:", value, renamed, removed);
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '"',
      ignoreLeadingAndTrailingWhitespace = true,
      delimiter = '=',
      value = {
        "a = b = ''",
        "a(x)  c(y) = b(x)  c(y) = c(y)",
        "c(y)  a(x) = c(y)  b(x) = c(y)",
        "a(x) b(y) = b(y) = b(y)",
        "a a(x) = b = ''",
        "{ a(x) c } d = { b(x) c } d = { c } d",
        "{ a(x) b(y) } = { b(y) } = { b(y) }",
        "{ a c } { b d } = { b c } { b d } = { c } { b d }",
        "{ a } c = { b } c = c",
        "{ a c } a = { b c } = { c }",
        "[ a : c d ] = [ b : c d ] = [ c d ]",
        "[ a(x) : c b ] = [ b(x) : c ] = [ c b ]",
        "[ b : a c ] = [ b : c ] = [ b : c ]",
        "{ c : a } = { c : b } = { c : }",
        "aa {a} = aa {a} = aa {a}",
      })
  void theTagsThatAreOffered(String value, String renamed, String removed) {
    line("#+TAGS:", value, renamed, removed);
  }

  private static void line(String key, String value, String renamed, String removed) {
    assertEquals(line(key, renamed) + "* z\n", after(RENAME, key + " " + value + "\n* z\n"));
    assertEquals(line(key, removed) + "* z\n", after(REMOVE, key + " " + value + "\n* z\n"));
    // Wherever Org reads one, and whatever the case of the key.
    String under = "* c\ntext\n  " + key.toLowerCase(Locale.ROOT) + " " + value + "\n* d\n";
    assertEquals(
        "* c\ntext\n  " + line(key.toLowerCase(Locale.ROOT), renamed) + "* d\n",
        after(RENAME, under));
  }

  private static String line(String key, String value) {
    return key + (value.isEmpty() || value.equals("''") ? "" : " " + value) + "\n";
  }

  @Test
  void aTagIsThereOnceInSeveralLines() {
    assertEquals(
        "#+FILETAGS: :c:\n#+FILETAGS: :b:\n#+TAGS: c\n#+TAGS: b(y)\n* e :b:\n",
        after(
            RENAME,
            "#+FILETAGS: :a:c:\n#+FILETAGS: :b:\n#+TAGS: a(x) c\n#+TAGS: b(y)\n* e :a:b:\n"));
  }

  @Test
  void whatIsNotTheTagStaysAsItIs() {
    String text =
        """
        #+TITLE: a
        #+FILETAGS: :f:
        * a [[a][a]] :aa:
        :PROPERTIES:
        :a: a
        :END:
        # #+TAGS: a
        #+begin_example
        #+TAGS: a
        #+end_example
        :a:
        :END:
        """;
    assertEquals(new Outcome.NoChange(), outcome(RENAME, text));
    assertEquals(new Outcome.NoChange(), outcome(REMOVE, text));
    assertEquals(new Outcome.NoChange(), outcome(new RenameTag("a", "a"), "* c :a:\n"));
    assertEquals(Set.of("aa", "f"), TagUses.of(Harness.file(Preferences.DEFAULTS, text)).keySet());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "a-b", "a:b", "a b", "a\n* b", ":a:"})
  void refusesANameThatIsNoTag(String name) {
    assertEquals(
        new Outcome.Refused(Refusal.INVALID_TAG, 0),
        outcome(new RenameTag("a", name), "* c :a:\n"));
  }

  @Test
  void countsWhereEachTagIsWritten() {
    String text =
        "#+FILETAGS: :a:b:\n#+TAGS: { a(x) c } {d.*}\n#+TAGS: c\n"
            + "* 1 :a:a:\n** 2\n** 3 :c:a:\n* 4 :c:\n";
    assertEquals(
        Map.of("a", new TagUses(2, 2), "b", new TagUses(0, 1), "c", new TagUses(2, 2)),
        TagUses.of(Harness.file(Preferences.DEFAULTS, text)));
  }

  @Test
  void aFileWithOtherLineEndingsKeepsThem() {
    assertEquals(
        "#+FILETAGS: :b:\r\n* c :b:\r\ntext\r\n",
        after(RENAME, "#+FILETAGS: :a:\r\n* c :a:\r\ntext"));
    assertEquals("\uFEFF#+FILETAGS:\n* c\n", after(REMOVE, "\uFEFF#+FILETAGS: :a:\n* c :a:\n"));
  }
}
