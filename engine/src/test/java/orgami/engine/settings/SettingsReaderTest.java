package orgami.engine.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.diagnostics.FileDiagnostics;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TagPreferences.Group;
import orgami.engine.preferences.TodoPreferences.Keyword;
import orgami.engine.settings.TagSettings.Family;
import orgami.engine.settings.TagSettings.Offered;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

class SettingsReaderTest {
  private static final Path FILE = Path.of("notes.org");
  private static final String PREFERENCES =
      """
      [[todo.sequence]]
      active = ["OPEN", "HELD"]
      done = ["SHUT"]
      [todo.keyword.HELD]
      key = "h"
      color = "red"
      log_enter = "note"
      log_leave = "time"
      requires = ["Reason"]
      [tags]
      persistent = ["always"]
      [tags.key]
      always = "a"
      [[tags.group]]
      tags = ["one", "two"]
      [priorities]
      highest = "1"
      lowest = "9"
      default = "5"
      [startup]
      folded = "content"
      """;

  @Test
  void aFileWithoutKeywordLinesHasThePreferences() {
    Settings settings = read(PREFERENCES, "* OPEN Task\n").settings();

    assertEquals(List.of("OPEN", "HELD"), settings.keywords().active());
    assertEquals(List.of("SHUT"), settings.keywords().done());
    assertEquals(
        new Keyword(
            Optional.of("h"), Optional.of("red"), LogMode.NOTE, LogMode.TIME, List.of("Reason")),
        settings.keywords().settings("HELD"));
    assertEquals(new PriorityRange(1, 9, 5), settings.priorities());
    assertEquals("content", settings.folded().word());
    assertEquals(
        List.of(
            new Offered("always", Optional.of("a")),
            new Offered("one", Optional.empty()),
            new Offered("two", Optional.empty())),
        settings.tags().offered());
    assertEquals(Optional.empty(), settings.title());
    assertEquals(Optional.empty(), settings.category());
  }

  /** The colour and the required properties are not in the line, so they still apply. */
  @Test
  void keywordLinesReplaceTheKeysAndMarksOfThePreferences() {
    TodoKeywords keywords = read(PREFERENCES, "#+TODO: HELD(x!) | OVER\n").settings().keywords();

    assertEquals(List.of("HELD", "OVER"), keywords.words());
    assertEquals(
        new Keyword(
            Optional.of("x"), Optional.of("red"), LogMode.TIME, LogMode.NONE, List.of("Reason")),
        keywords.settings("HELD"));
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "-",
      value = {
        "WAIT,       WAIT,  -, NONE, NONE",
        "WAIT(w),    WAIT,  w, NONE, NONE",
        "WAIT(é@/!), WAIT,  é, NOTE, TIME",
        "WAIT(!),    WAIT,  -, TIME, NONE",
        "WAIT(/@),   WAIT,  -, NONE, NOTE",
        "WAIT(),     WAIT,  -, NONE, NONE",
        "WAIT(ab!),  WAIT,  a, NONE, NONE",
        "WAIT(a)(!), WAIT,  a, NONE, NONE",
        "WAIT(a)b,   WAIT(a)b, -, NONE, NONE",
        "WAIT(,      WAIT(, -, NONE, NONE",
      })
  void keywordSuffixes(String text, String word, String key, LogMode enter, LogMode leave) {
    assertEquals(
        new KeywordSpelling(word, Optional.ofNullable(key), enter, leave),
        KeywordSpelling.read(text));
  }

  @Test
  void theFirstPassGivesTheKeywordsForTheSecond() {
    SettingsReader reader = new SettingsReader(preferences(PREFERENCES));

    assertEquals(
        new SyntaxSettings(Set.of("OPEN", "HELD", "SHUT")),
        reader.syntax(FILE, SourceText.of("* OPEN Task\n#+title: x\n")));
    assertEquals(
        new SyntaxSettings(Set.of("A", "B")),
        reader.syntax(FILE, SourceText.of("* OPEN Task\n  #+seq_todo: A(a) | B\n")));
    assertEquals(
        new SyntaxSettings(Set.of("OPEN", "HELD", "SHUT")),
        reader.syntax(FILE, SourceText.of("# #+TODO: A | B\n")),
        "a comment");
    assertEquals(
        new SyntaxSettings(Set.of()), reader.syntax(FILE, SourceText.of("#+TODO:\n* OPEN Task")));

    OrgFile file = read(PREFERENCES, "* OPEN One\n* A Two\n#+TODO: A | B\n");
    assertFalse(file.document().entries().get(0).headline().keyword().isPresent());
    assertTrue(file.document().entries().get(1).headline().keyword().isPresent());
  }

  @Test
  void keywordsThatNoHeadlineCanHaveAreNotForTheParser() {
    OrgFile file = read("", "#+TODO: (x) A\u2003B C | D\n* C Task\n");

    assertEquals(List.of("A\u2003B", "C", "D"), file.settings().keywords().words());
    assertEquals(new SyntaxSettings(Set.of("C", "D")), file.settings().syntax());
  }

  /** The first line is read even when it says nothing, as Emacs stops looking for others. */
  @ParameterizedTest
  @CsvSource({
    "#+PRIORITIES: A E C, 65, 69, 67",
    "#+PRIORITIES: 1 20 10 rest, 1, 20, 10",
    "#+PRIORITIES: a z m, 97, 122, 109",
    "#+PRIORITIES: 1 99999999999 007, 1, 999999999, 7",
    "#+PRIORITIES: A E, 65, 67, 66",
    "#+PRIORITIES:, 65, 67, 66",
  })
  void priorities(String line, int highest, int lowest, int standard) {
    Settings settings = read("", line + "\n#+PRIORITIES: X Z Y\n").settings();

    assertEquals(new PriorityRange(highest, lowest, standard), settings.priorities());
  }

  @Test
  void tagsAreOfferedByThePreferencesAndTheFile() {
    TagSettings tags =
        read(PREFERENCES, "#+TAGS: { one(1) x } always [ g : y z ]\n#+TAGS: last a-b\n")
            .settings()
            .tags();

    assertEquals(
        List.of("always", "one", "two", "x", "g", "y", "z", "last"),
        tags.offered().stream().map(Offered::tag).toList());
    assertEquals(
        List.of(
            new Group(true, List.of("one", "two")),
            new Group(true, List.of("one", "x")),
            new Group(false, List.of("g", "y", "z"))),
        tags.groups());
    assertEquals(
        List.of("x"),
        read(PREFERENCES, "#+STARTUP: noptag\n#+TAGS: x\n").settings().tags().offered().stream()
            .map(Offered::tag)
            .toList());
  }

  /** Oracle {@code groups/odd.org}, but for the group over two lines. */
  @Test
  void aGroupMayHaveATagOfItsOwn() {
    String preferences =
        "[[tags.group]]\nparent = \"p\"\ntags = [\"q\"]\n[[tags.group]]\ntags = [\"r\", \"s\"]\n";
    TagSettings tags =
        read(
                preferences,
                "#+TAGS: { g(k) : y {re.+} z(l) } [ out : [ in : x ] v ] [ no : end\n"
                    + "#+TAGS: two ] [ a b : c ] [ : d ] { e f } [ o : ]\n")
            .settings()
            .tags();

    assertEquals(
        List.of(
            new Family("p", List.of("q")),
            new Family("g", List.of("y", "z")),
            new Family("in", List.of("x")),
            new Family("no", List.of("end", "two")),
            new Family("b", List.of("c")),
            new Family("o", List.of())),
        tags.families());
    assertEquals(
        List.of(new Group(true, List.of("p", "q")), new Group(true, List.of("r", "s"))),
        tags.groups().subList(0, 2));
    // The parent is one of the tags of an exclusive group.
    assertEquals(List.of("g"), tags.added(List.of("y"), List.of("g")));
  }

  @Test
  void theKeyOfATagIsThatOfTheFileElseThatOfThePreferences() {
    String preferences = "tags.key = { always = \"a\", more = \"m\", last = \"l\" }\n";
    TagSettings tags =
        read(preferences, "#+TAGS: always(b) x(m) y\n#+TAGS: always(c) y(z)\n").settings().tags();
    assertEquals(
        List.of(
            // The first key of the file counts.
            new Offered("always", Optional.of("b")),
            // Another tag of the file has its letter.
            new Offered("more", Optional.empty()),
            new Offered("last", Optional.of("l")),
            new Offered("x", Optional.of("m")),
            new Offered("y", Optional.of("z"))),
        tags.offered());
  }

  @ParameterizedTest
  @CsvSource({
    // own, added, after
    "'', one, one",
    "one x, two, x two",
    "x one, one, x one",
    "one y, x, y x",
    "g y, z, g y z",
    "far, one two, far two",
    "one far one, x, far x",
    "ONE, two, ONE two",
  })
  void aTagOfAnExclusiveGroupTakesTheOthersOff(String own, String added, String after) {
    // The preferences have the exclusive group of one and two.
    TagSettings tags = read(PREFERENCES, "#+TAGS: { one(1) x } [ g : y z ]\n").settings().tags();
    assertEquals(words(after), tags.added(words(own), words(added)));
  }

  private static List<String> words(String text) {
    return text.isEmpty() ? List.of() : List.of(text.split(" "));
  }

  @Test
  void otherLines() {
    Settings settings =
        read(
                "",
                """
                #+title: One
                #+TITLE:
                #+Title: Two
                #+LINK: bug https://example.org/%s
                #+LINK: "two words" https://example.org/
                #+LINK: bug https://example.net/
                #+LINK: alone
                #+PROPERTY: Key one two
                #+PROPERTY: alone
                #+PROPERTY: key+ three
                #+PROPERTY: Other+ first
                #+PROPERTY: Again a
                #+PROPERTY: AGAIN b
                #+ARCHIVE:
                #+ARCHIVE: later::
                #+CATEGORY: x
                #+CATEGORY:
                """)
            .settings();

    assertEquals(Optional.of("One Two"), settings.title());
    assertEquals(
        Map.of("bug", "https://example.net/", "two words", "https://example.org/"),
        settings.linkAbbreviations());
    assertEquals(
        Map.of("KEY", "one two three", "OTHER", "first", "AGAIN", "b"),
        settings.propertyDefaults());
    assertEquals("", settings.archiveLocation());
    assertEquals(Optional.of(""), settings.category());
  }

  @Test
  void mixedLineEndingsLeaveNoCarriageReturnInAValue() {
    Settings settings = read("", "#+CATEGORY: x \r\n#+TODO: A | B\r\nText\n").settings();

    assertEquals(Optional.of("x"), settings.category());
    assertEquals(List.of("A", "B"), settings.keywords().words());
  }

  @Test
  void aSetupFileIsReportedAndNotFollowed() {
    String text = "* TODO Task\n  #+setupfile: ~/common.org\n#+SETUPFILE:\n";
    OrgFile file = read("", text);

    int start = text.indexOf('~');
    assertEquals(
        List.of(
            Diagnostic.at(
                Kind.SETUP_FILE_IGNORED, file, new Span(start, text.indexOf("\n#+SETUP")))),
        FileDiagnostics.of(FileOutline.of(file), Preferences.DEFAULTS));
    assertEquals(List.of("TODO", "DONE"), file.settings().keywords().words());
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3})
  void anyTextHasSettings(long seed) {
    Random random = new Random(seed);
    List<String> pieces =
        List.of(
            "#+",
            "TODO:",
            "SEQ_TODO:",
            "TYP_TODO:",
            "TAGS:",
            "FILETAGS:",
            "PRIORITIES:",
            "PROPERTY:",
            "LINK:",
            "STARTUP:",
            "ARCHIVE:",
            " ",
            " ",
            "\n",
            "\n",
            "\t",
            "\r",
            "|",
            "(",
            ")",
            "/",
            "!",
            "@",
            "{",
            "}",
            "[",
            "]",
            ":",
            "\"",
            "+",
            "a",
            "B",
            "0",
            "99",
            "\u2003",
            "\u00A0",
            "\u2028",
            "\u0085",
            "\uD800",
            "* ",
            "# ");
    for (int i = 0; i < 2000; i++) {
      StringBuilder text = new StringBuilder();
      for (int n = random.nextInt(60); n > 0; n--) {
        text.append(pieces.get(random.nextInt(pieces.size())));
      }
      OrgFile file = read("", text.toString());
      assertEquals(
          file.settings().syntax(),
          new SettingsReader(Preferences.DEFAULTS).syntax(FILE, SourceText.of(text.toString())));
    }
  }

  static OrgFile read(String preferences, String text) {
    return new SettingsReader(preferences(preferences)).read(FILE, SourceText.of(text));
  }

  private static Preferences preferences(String text) {
    return Files.preferences(text);
  }
}
