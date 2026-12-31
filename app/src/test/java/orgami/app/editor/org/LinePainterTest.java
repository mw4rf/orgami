package orgami.app.editor.org;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.LineStyler.StyledRange;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;

/** Which class each part of a line has. */
class LinePainterTest {
  private static LineStyle style(String text, int line) {
    var document = OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS);
    return new LinePainter(document, "DONE"::equals, EditorPreferences.DEFAULTS)
        .style(line, text.split("\r?\n", -1)[line].length());
  }

  /** The styled parts of a line, as {@code text=classes} without the prefix of the classes. */
  private static List<String> parts(String text, int line) {
    String content = text.split("\r?\n", -1)[line];
    return style(text, line).ranges().stream()
        .map(range ->
            content.substring(range.start(), range.end())
                + "="
                + range.classes().stream()
                    .map(name -> name.replaceFirst("^org-", ""))
                    .collect(Collectors.joining("+")))
        .toList();
  }

  @Test
  void styleAHeadline() {
    String line = "** TODO [#B] A /title/ [1/3]  :a:b:";
    assertEquals(
        List.of(
            "**=stars",
            "TODO=todo",
            "[#B]=priority",
            "/=markup",
            "title=italic",
            "/=markup",
            "[1/3]=cookie",
            ":a:b:=tags"),
        parts(line, 0));
    assertEquals(List.of("org-headline", "org-level-2"), style(line, 0).classes());
  }

  @Test
  void aDoneKeywordIsNotAnOpenOne() {
    assertEquals(List.of("*=stars", "DONE=done"), parts("* DONE title", 0));
    assertEquals(
        List.of("org-headline", "org-level-1", "org-headline-done"),
        style("* DONE title", 0).classes());
    // Neither a keyword of the settings nor in the right letter case.
    assertEquals(List.of("*=stars"), parts("* WAIT title", 0));
    assertEquals(List.of("*=stars"), parts("* done title", 0));
  }

  @Test
  void theLevelsBeginAgainAfterTheEighth() {
    assertEquals("org-level-8", style("*".repeat(8) + " a", 0).classes().get(1));
    assertEquals("org-level-1", style("*".repeat(9) + " a", 0).classes().get(1));
  }

  @Test
  void aPriorityAndACommentInsideTheTitle() {
    assertEquals(
        List.of("*=stars", "[#A]=priority", "COMMENT=comment-keyword"),
        parts("* some words [#A] COMMENT more", 0));
    assertEquals(
        List.of("*=stars", "*=markup", "a =bold", "[#A]=bold+priority", " b=bold", "*=markup"),
        parts("* *a [#A] b*", 0));
    assertEquals(List.of("*=stars", "COMMENT=comment-keyword"), parts("* COMMENT off", 0));
  }

  @Test
  void planningAndClocks() {
    String text =
        """
        * A
        SCHEDULED: <2027-03-02 Tue> CLOSED: [2027-03-02 Tue]
        CLOCK: [2027-02-01 Mon 10:00]--[2027-02-01 Mon 10:30] =>  0:30
        SCHEDULED: <2027-03-02 Tue>
        """;
    assertEquals(
        List.of(
            "SCHEDULED:=planning",
            "<2027-03-02 Tue>=timestamp+timestamp-active",
            "CLOSED:=planning",
            "[2027-03-02 Tue]=timestamp+timestamp-inactive"),
        parts(text, 1));
    assertEquals(
        List.of(
            "CLOCK:=clock",
            "[2027-02-01 Mon 10:00]--[2027-02-01 Mon 10:30]=timestamp+timestamp-inactive",
            "=>=clock",
            "0:30=clock"),
        parts(text, 2));
    assertEquals(
        List.of("<2027-03-02 Tue>=timestamp+timestamp-active"),
        parts(text, 3),
        "not a planning line there");
  }

  @Test
  void drawersAndProperties() {
    String text = "* A\n:PROPERTIES:\n:Key: a value\n:END:\n:NOTES:\n*b* :no:\n:END:\n:END:\n";
    assertEquals(List.of(":PROPERTIES:=drawer"), parts(text, 1));
    assertEquals(List.of(":Key:=property-key", "a value=property-value"), parts(text, 2));
    assertEquals(List.of(":END:=drawer"), parts(text, 3));
    assertEquals(List.of(":NOTES:=drawer"), parts(text, 4));
    assertEquals(List.of("*=markup", "b=bold", "*=markup"), parts(text, 5));
    assertEquals(List.of(), parts(text, 7), "it closes nothing");
  }

  @Test
  void links() {
    assertEquals(
        List.of(
            "[[id:x][=link-target",
            "the =link",
            "*=link+markup",
            "page=link+bold",
            "*=link+markup",
            "]]=link-target",
            "[[=link-target",
            "Place=link",
            "]]=link-target",
            "https://example.org=link"),
        parts("a [[id:x][the *page*]] b [[Place]] https://example.org", 0));
  }

  @Test
  void otherObjects() {
    assertEquals(
        List.of(
            "==markup",
            "a *b*=verbatim",
            "==markup",
            "<<t>>=target",
            "[fn:1]=footnote",
            "\\alpha=entity",
            "{{{m}}}=macro"),
        parts("=a *b*= <<t>> [fn:1] \\alpha {{{m}}}", 0));
  }

  @Test
  void anEmphasisGoesOnToTheNextLine() {
    String text = "a *b\nc* d\n";
    assertEquals(List.of("*=markup", "b=bold"), parts(text, 0));
    assertEquals(List.of("c=bold", "*=markup"), parts(text, 1));
  }

  @Test
  void listsAndTables() {
    String text = "- [X] a\n- [-] b\n3) [@3] c\n- t :: d\n\n| *a* | b |\n|--+--|\n#+TBLFM: @1=2\n";
    assertEquals(List.of("-=bullet", "[X]=checkbox+checkbox-checked"), parts(text, 0));
    assertEquals(List.of("-=bullet", "[-]=checkbox"), parts(text, 1));
    assertEquals(List.of("3)=bullet", "[@3]=counter"), parts(text, 2));
    assertEquals(List.of("-=bullet", "t=term", "::=markup"), parts(text, 3));
    assertEquals(
        List.of(
            "|=table+table-line",
            "*=table+markup",
            "a=table+bold",
            "*=table+markup",
            "|=table+table-line",
            "b=table",
            "|=table+table-line"),
        parts(text, 5));
    assertEquals(List.of("|--+--|=table+table-line"), parts(text, 6));
    assertEquals(List.of("#+TBLFM:=meta-key", "@1=2=meta-value"), parts(text, 7));
  }

  @Test
  void blocks() {
    String text =
        """
        #+begin_src java :x y
        int a; // *b*
        /* c
        d */ "e"

        #+end_src
        #+begin_quote
        *q*
        #+end_quote
        """;
    assertEquals(List.of("#+begin_src=block-mark", "java :x y=block-parameters"), parts(text, 0));
    assertEquals(
        List.of("int=block+code-keyword", " a; =block", "// *b*=block+code-comment"),
        parts(text, 1));
    assertEquals(List.of("/* c=block+code-comment"), parts(text, 2));
    assertEquals(
        List.of("d */=block+code-comment", " =block", "\"e\"=block+code-string"), parts(text, 3));
    assertEquals(List.of("#+end_src=block-mark"), parts(text, 5));
    assertEquals(List.of("*=markup", "q=bold", "*=markup"), parts(text, 7));
    for (int line = 0; line < 9; line++) {
      assertEquals(List.of("org-block-line"), style(text, line).classes(), "line " + line);
    }
  }

  @ParameterizedTest
  @CsvSource({
    "#+begin_src klingon,#+end_src",
    "#+begin_src,#+end_src",
    "#+begin_example,#+end_example"
  })
  void aLanguageThatIsNotKnownIsPlainText(String begin, String end) {
    String text = begin + "\nif \"a\" # b\n" + end + "\n";
    assertEquals(List.of("if \"a\" # b=block"), parts(text, 1));
  }

  @Test
  void otherLines() {
    assertEquals(List.of("# a *b*=comment"), parts("# a *b*\n", 0));
    assertEquals(List.of(": a=fixed-width"), parts(": a\n", 0));
    assertEquals(List.of("------=rule"), parts("------\n", 0));
    assertEquals(List.of("#+TITLE:=meta-key", "a=meta-value"), parts("#+TITLE: a\n", 0));
    assertEquals(List.of("[fn:1]=footnote"), parts("[fn:1] a\n", 0));
    assertEquals(List.of("a=comment"), parts("#+begin_comment\na\n#+end_comment\n", 1));
  }

  @Test
  void theLineEndIsNeverStyled() {
    for (String end : List.of("\n", "\r\n")) {
      String text = "#+begin_example" + end + "ab" + end + "#+end_example" + end + "x";
      assertEquals(List.of(StyledRange.of(0, 2, "org-block")), style(text, 1).ranges());
    }
    assertEquals(LineStyle.PLAIN, style("a\n", 1), "the empty line after the last line break");
    assertEquals(LineStyle.PLAIN, style("", 0));
  }

  /** What the images show, and what editor.css has rules for. */
  @Test
  void theSampleHasEveryClass() throws IOException {
    Set<String> found = new TreeSet<>();
    String[] lines = OrgSample.TEXT.split("\n");
    var file =
        new SettingsReader(Preferences.DEFAULTS)
            .read(Path.of("any.org"), SourceText.of(OrgSample.TEXT));
    LinePainter painter =
        new LinePainter(
            file.document(), file.settings().keywords()::isDone, EditorPreferences.DEFAULTS);
    for (int line = 0; line < lines.length; line++) {
      LineStyle style = painter.style(line, lines[line].length());
      found.addAll(style.classes());
      style.ranges().forEach(range -> found.addAll(range.classes()));
    }
    List<String> missing = new ArrayList<>();
    for (String name :
        List.of(
            OrgStyles.HEADLINE,
            OrgStyles.HEADLINE_DONE,
            OrgStyles.BLOCK_LINE,
            OrgStyles.STARS,
            OrgStyles.TODO,
            OrgStyles.DONE,
            OrgStyles.PRIORITY,
            OrgStyles.COMMENT_KEYWORD,
            OrgStyles.TAGS,
            OrgStyles.PLANNING,
            OrgStyles.TIMESTAMP,
            OrgStyles.ACTIVE,
            OrgStyles.INACTIVE,
            OrgStyles.CLOCK,
            OrgStyles.DRAWER,
            OrgStyles.PROPERTY_KEY,
            OrgStyles.PROPERTY_VALUE,
            OrgStyles.BLOCK_MARK,
            OrgStyles.BLOCK_PARAMETERS,
            OrgStyles.BLOCK,
            OrgStyles.LINK,
            OrgStyles.LINK_TARGET,
            OrgStyles.BOLD,
            OrgStyles.ITALIC,
            OrgStyles.UNDERLINE,
            OrgStyles.STRIKE_THROUGH,
            OrgStyles.VERBATIM,
            OrgStyles.CODE,
            OrgStyles.MARKUP,
            OrgStyles.BULLET,
            OrgStyles.COUNTER,
            OrgStyles.CHECKBOX,
            OrgStyles.CHECKBOX_CHECKED,
            OrgStyles.TERM,
            OrgStyles.COOKIE,
            OrgStyles.TABLE,
            OrgStyles.TABLE_LINE,
            OrgStyles.COMMENT,
            OrgStyles.FIXED_WIDTH,
            OrgStyles.RULE,
            OrgStyles.META_KEY,
            OrgStyles.META_VALUE,
            OrgStyles.FOOTNOTE,
            OrgStyles.TARGET,
            OrgStyles.ENTITY,
            OrgStyles.MACRO,
            OrgStyles.CODE_KEYWORD,
            OrgStyles.CODE_STRING,
            OrgStyles.CODE_COMMENT,
            OrgStyles.CODE_NUMBER)) {
      if (!found.contains(name)) {
        missing.add(name);
      }
    }
    assertEquals(List.of(), missing);
    String css = Files.readString(Path.of("src/main/resources/orgami/app/editor/editor.css"));
    // Level 1 looks like any headline; the others only group classes that have the rules.
    found.removeAll(Set.of("org-level-1", OrgStyles.TIMESTAMP, OrgStyles.TABLE, OrgStyles.BLOCK));
    for (String name : found) {
      assertTrue(css.matches("(?s).*\\." + name + "\\b(?!-).*"), "no rule for " + name);
    }
  }
}
