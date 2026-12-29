package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.operations.ReplaceBody.Problem;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** What the note editor saves, and what it is told when it cannot. */
class ReplaceBodyTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Preferences PREFERENCES = orgami.engine.Files.preferences("");

  private static final String FILE =
      """
      #+TITLE: t
      zeroth
      * One
      SCHEDULED: <2024-02-29 Thu>
      :PROPERTIES:
      :ID: x
      :END:
      :LOGBOOK:
      - note
      :END:
      first
      second

      ** Child
      child
      *** Deep
      deep
      * Two
      * Three
      last
      """;

  private static final int ONE = 0;
  private static final int TWO = 3;
  private static final int THREE = 4;

  private static OrgFile file(String text) {
    return Harness.file(PREFERENCES, text);
  }

  private static ReplaceBody edit(String text, int entry, Extent extent, String after) {
    return new ReplaceBody(extent, ReplaceBody.body(file(text), entry, extent), after);
  }

  private static Situation situation(String text, int entry) {
    return new Situation(
        file(text), entry < 0 ? OptionalInt.empty() : OptionalInt.of(entry), PREFERENCES, NOW);
  }

  private static String after(String text, int entry, Extent extent, String after) {
    return Replay.after(edit(text, entry, extent, after), file(text), entry, PREFERENCES, NOW)
        .text();
  }

  private static String section(String text, int entry, String after) {
    return after(text, entry, Extent.SECTION, after);
  }

  /** The reason and where it is; the plan of the same edit is refused at the text in the file. */
  private static Problem problem(String text, int entry, Extent extent, String after) {
    ReplaceBody edit = edit(text, entry, extent, after);
    Problem problem = edit.problem(situation(text, entry)).orElseThrow();
    Outcome.Refused refused =
        assertInstanceOf(Outcome.Refused.class, edit.plan(situation(text, entry)));
    assertEquals(problem.reason(), refused.reason());
    assertTrue(refused.offset() <= text.length());
    return problem;
  }

  private static EditPlan plan(String text, int entry, Extent extent, String after) {
    return assertInstanceOf(
            Outcome.Planned.class, edit(text, entry, extent, after).plan(situation(text, entry)))
        .plan();
  }

  @Test
  void theTextStartsAfterTheMetadata() {
    assertEquals("first\nsecond\n\n", ReplaceBody.body(file(FILE), ONE, Extent.SECTION));
    assertEquals(
        "first\nsecond\n\n** Child\nchild\n*** Deep\ndeep\n",
        ReplaceBody.body(file(FILE), ONE, Extent.SUBTREE));
    assertEquals("", ReplaceBody.body(file(FILE), TWO, Extent.SECTION));
    assertEquals("last\n", ReplaceBody.body(file(FILE), THREE, Extent.SUBTREE));
    assertEquals(
        "#+TITLE: t\nzeroth\n", ReplaceBody.body(file(FILE), -1, Extent.BEFORE_FIRST_HEADLINE));
  }

  /** Only the log goes with the metadata, and only directly after it. */
  @Test
  void otherDrawersAreText() {
    String text = "* a\n:NOTES:\n:END:\n:LOGBOOK:\n:END:\n";
    assertEquals(text.substring(4), ReplaceBody.body(file(text), 0, Extent.SECTION));
    String later = "* a\n\n:LOGBOOK:\n:END:\n";
    assertEquals(later.substring(4), ReplaceBody.body(file(later), 0, Extent.SECTION));
    String named = "* a\n:PROPERTIES:\n:LOG_INTO_DRAWER: NOTES\n:END:\n:NOTES:\n:END:\nb\n";
    assertEquals("b\n", ReplaceBody.body(file(named), 0, Extent.SECTION));
  }

  @Test
  void replacesASection() {
    assertEquals(
        FILE.replace("second\n", "new\nlines\n"), section(FILE, ONE, "first\nnew\nlines\n\n"));
    assertEquals(FILE.replace("* Two\n", "* Two\ntext\n"), section(FILE, TWO, "text"));
    assertEquals(FILE.replace("last\n", "last\nmore\n"), section(FILE, THREE, "last\nmore\n"));
  }

  @Test
  void replacesASubtree() {
    assertEquals(
        FILE.replace("child\n*** Deep\ndeep\n", "child\n** Other\n*** Deep\ndeep\n** New :t:\n"),
        after(
            FILE,
            ONE,
            Extent.SUBTREE,
            "first\nsecond\n\n** Child\nchild\n** Other\n*** Deep\ndeep\n** New :t:\n"));
    assertEquals(
        FILE.replace("** Child\nchild\n*** Deep\ndeep\n", ""),
        after(FILE, ONE, Extent.SUBTREE, "first\nsecond\n\n"));
    // The entry has no text of its own before.
    assertEquals("* a\nx\n** b\n", after("* a\n** b\n", 0, Extent.SUBTREE, "x\n** b\n"));
    assertEquals("* a\n** c\n", after("* a\n** b\n", 0, Extent.SUBTREE, "** c\n"));
  }

  @Test
  void replacesTheTextBeforeTheFirstHeadline() {
    Extent start = Extent.BEFORE_FIRST_HEADLINE;
    assertEquals(
        FILE.replace("zeroth\n", "#+STARTUP: x\n"),
        after(FILE, -1, start, "#+TITLE: t\n#+STARTUP: x\n"));
    assertEquals("x\n* a\n", after("* a\n", -1, start, "x"));
    assertEquals("\uFEFFx\n* a\n", after("\uFEFF* a\n", -1, start, "x"));
    assertEquals("\uFEFFy\n", after("\uFEFFx", -1, start, "y"));
    assertEquals("x\n", after("", -1, start, "x"));
    assertEquals("", after("x\n", -1, start, ""));
  }

  @Test
  void replacesAWholeFile() {
    Extent whole = Extent.WHOLE_FILE;
    assertEquals(FILE, ReplaceBody.body(file(FILE), -1, whole));
    String edited =
        FILE.replace("zeroth\n", "zeroth\nmore\n")
            .replace("* Two\n", "* TODO Two :x:\nSCHEDULED: <2024-03-01 Fri>\n* New\n** Sub\n")
            .replace("*** Deep\ndeep\n", "");
    assertEquals(edited, after(FILE, -1, whole, edited));
    assertEquals("x\n", after(FILE, -1, whole, "x"));
    assertEquals("* a\n", after("", -1, whole, "* a"));
    assertEquals("", after("* a\n", -1, whole, ""));
    assertEquals("\uFEFF* b\n", after("\uFEFF* a\n", -1, whole, "* b\n"));
    assertEquals("\uFEFFx\n* a\n", after("\uFEFF* a\n", -1, whole, "x\n* a\n"));
    assertEquals("* a\r\nb\r\n* c\r\n", after("* a\r\n* c", -1, whole, "* a\nb\n* c"));
    assertEquals("x\n* a\ny\n", after("x\n* a", -1, whole, "x\n* a\ny\n"));
  }

  @Test
  void refusesInAWholeFileWhatNoEditorShouldWrite() {
    Extent whole = Extent.WHOLE_FILE;
    assertEquals(
        new Problem(Refusal.BODY_UNBALANCED, 4), problem("* a\n", -1, whole, "* a\n:END:\n"));
    assertEquals(
        new Problem(Refusal.INVALID_CHARACTER, 0), problem("* a\n", -1, whole, "\uFEFF* a\n"));
    assertEquals(
        Refusal.BODY_CHANGES_KEYWORDS,
        problem("* NEXT b\n", -1, whole, "#+TODO: NEXT | GONE\n* NEXT b\n").reason());
  }

  /** The text on the disk is at the span, whatever its line endings and the end of its log. */
  @Test
  void theSpanHoldsTheTextAsItIsInTheFile() {
    String text = "\uFEFFtop\r\n* a\r\n:LOGBOOK:\r\n:END:\r\nx\r\n** b\r\ny";
    List<String> found = new ArrayList<>();
    for (Extent extent : Extent.values()) {
      Span span = ReplaceBody.span(file(text), 0, extent);
      found.add(text.substring(span.start(), span.end()));
    }
    assertEquals(List.of("x\r\n", "x\r\n** b\r\ny", "top\r\n", text.substring(1)), found);
  }

  @Test
  void theSameTextChangesNothing() {
    for (Extent extent : Extent.values()) {
      String body = ReplaceBody.body(file(FILE), ONE, extent);
      assertEquals(
          new Outcome.NoChange(), edit(FILE, ONE, extent, body).plan(situation(FILE, ONE)));
      assertEquals(Optional.empty(), edit(FILE, ONE, extent, body).problem(situation(FILE, ONE)));
    }
    // Not even the missing newline is added, whether or not the editor adds it.
    for (String same : List.of("b", "b\n")) {
      assertEquals(
          new Outcome.NoChange(),
          edit("* a\nb", 0, Extent.SECTION, same).plan(situation("* a\nb", 0)));
    }
  }

  @Test
  void onlyTheLinesThatDifferAreReplaced() {
    String text = "* a\none\ntwo\nthree\n";
    assertEquals(
        List.of(new TextEdit(8, 12, "2\n")),
        plan(text, 0, Extent.SECTION, "one\n2\nthree\n").edits());
    assertEquals(
        List.of(TextEdit.insert(8, "x\n")),
        plan(text, 0, Extent.SECTION, "one\nx\ntwo\nthree\n").edits());
    assertEquals(
        List.of(TextEdit.insert(8, "one\n")),
        plan(text, 0, Extent.SECTION, "one\none\ntwo\nthree\n").edits());
  }

  @Test
  void theRegionIsTheTextAndNothingElse() {
    int start = FILE.indexOf("first");
    int child = FILE.indexOf("** Child");
    int deep = FILE.indexOf("*** Deep");
    int two = FILE.indexOf("* Two");
    assertEquals(
        List.of(Region.lines(ONE, new Span(start, child))),
        plan(FILE, ONE, Extent.SECTION, "x").regions());
    assertEquals(
        List.of(
            Region.lines(ONE, new Span(start, child)),
            Region.lines(1, new Span(child, deep)),
            Region.lines(2, new Span(deep, two))),
        plan(FILE, ONE, Extent.SUBTREE, "x").regions());
  }

  @Test
  void anEmptyTextLeavesTheBlankLinesOfTheEnd() {
    assertEquals(FILE.replace("first\nsecond\n", ""), section(FILE, ONE, ""));
    assertEquals("* a\n* b\n", section("* a\nx\n* b\n", 0, ""));
    assertEquals("* a\n\n \n* b\n", section("* a\n\nx\n\n \n* b\n", 0, ""));
    assertEquals("* a\n* b\n", section("* a\n\n\n* b\n", 0, ""));
    // Blank lines that are typed are kept.
    assertEquals("* a\n\n* b\n", section("* a\nx\n* b\n", 0, "\n"));
  }

  @Test
  void lineEndingsAreThoseOfTheFile() {
    String text = "* a\r\none\r\ntwo\r\n* b\r\n";
    assertEquals("one\ntwo\n", ReplaceBody.body(file(text), 0, Extent.SECTION));
    assertEquals("* a\r\none\r\nx\r\n* b\r\n", section(text, 0, "one\nx\n"));
    assertEquals("* a\r\none\r\nx\r\n* b\r\n", section(text, 0, "one\r\nx\r\n"));
    assertEquals("* a\nx\ny\n", section("* a\n", 0, "x\r\ny\r\n"));
    assertEquals("* a\r\n* b\r\nx\r\n", section("* a\r\n* b", 1, "x"));
  }

  @Test
  void mixedLineEndingsStayAsTheyAre() {
    String text = "* a\none\r\ntwo\n* b\r\n";
    assertEquals("one\r\ntwo\n", ReplaceBody.body(file(text), 0, Extent.SECTION));
    assertEquals("* a\none\r\nnew\ntwo\n* b\r\n", section(text, 0, "one\r\nnew\ntwo\n"));
    assertEquals(Refusal.CARRIAGE_RETURN, problem(text, 0, Extent.SECTION, "one\ntwo\n").reason());
  }

  /** No edit can make a line ending of a carriage return and the newline that is added. */
  @Test
  void theFinalNewlineAddedToMixedLineEndingsIsPlain() {
    String text = "* a\r\none\n* b\nx";
    assertEquals(text + "\n#+x: y\n", section(text, 1, "x\n#+x: y\r\n"));
    assertEquals("* a\r\none\n* b\n#+x: y\n", section(text, 1, "#+x: y\r\n"));
  }

  @Test
  void theFinalNewlineIsAdded() {
    assertEquals("* a\nx\n", section("* a", 0, "x"));
    assertEquals("* a\ny\n", section("* a\nx", 0, "y"));
    assertEquals("* a\nx\ny\n", section("* a\nx", 0, "x\ny\n"));
    assertEquals("* a\nx\n* b\n", section("* a\n* b", 0, "x"));
    assertEquals("* a\n", section("* a\nx", 0, ""));
    assertEquals("* a\nx\n", section("* a\nx\ny", 0, "x\n"));
    assertEquals("* a\nx\n** b\n", after("* a\n** b", 0, Extent.SUBTREE, "x\n** b"));
  }

  @Test
  void refusesAnotherTextThanTheOneOpened() {
    Outcome outcome = new ReplaceBody(Extent.SECTION, "first\n", "x").plan(situation(FILE, ONE));
    assertEquals(new Outcome.Refused(Refusal.BODY_CHANGED, FILE.indexOf("first")), outcome);
  }

  @Test
  void refusesHeadlinesThatLeaveTheText() {
    assertEquals(
        new Problem(Refusal.BODY_HAS_HEADLINE, 2), problem(FILE, ONE, Extent.SECTION, "x\n** a\n"));
    assertEquals(
        new Problem(Refusal.BODY_HAS_HEADLINE, 7),
        problem(FILE, ONE, Extent.SUBTREE, "x\n** a\n* b\n"));
    assertEquals(
        new Problem(Refusal.BODY_HAS_HEADLINE, 3),
        problem("* a\r\nb\r\n", 0, Extent.SECTION, "x\r\n* b"));
    assertEquals(
        new Problem(Refusal.BODY_HAS_HEADLINE, 0),
        problem(FILE, -1, Extent.BEFORE_FIRST_HEADLINE, "* b\n"));
    // Also in a block, where Org ends the block. A bold word is no headline.
    assertEquals(
        new Problem(Refusal.BODY_HAS_HEADLINE, 14),
        problem(FILE, ONE, Extent.SECTION, "#+begin_src x\n* b\n#+end_src\n"));
    assertEquals("* a\n*b* c\n *\n", section("* a\n", 0, "*b* c\n *\n"));
  }

  @Test
  void refusesTextThatBecomesMetadata() {
    Problem expected = new Problem(Refusal.BODY_READ_AS_METADATA, 0);
    String planning = "SCHEDULED: <2024-02-29 Thu>\nx\n";
    String drawer = ":PROPERTIES:\n:a: b\n:END:\n";
    assertEquals(expected, problem("* a\n", 0, Extent.SECTION, planning));
    assertEquals(expected, problem("* a\n", 0, Extent.SECTION, drawer));
    assertEquals(expected, problem("* a\n", 0, Extent.SUBTREE, ":LOGBOOK:\n- x\n:END:\n"));
    // Below a planning line there is no other one, but still a drawer.
    String planned = "* a\nDEADLINE: <2024-02-29 Thu>\n";
    assertEquals(planned + planning, section(planned, 0, planning));
    assertEquals(expected, problem(planned, 0, Extent.SECTION, drawer));
    // Removing the line above has the same effect.
    assertEquals(expected, problem("* a\nx\n" + planning, 0, Extent.SECTION, planning));
    assertEquals("* a\n\n" + planning, section("* a\n", 0, "\n" + planning));
  }

  @Test
  void refusesHalvesOfDrawersAndBlocks() {
    for (String half : List.of(":END:", "#+end_src", "#+begin_quote", ":NOTES:", " #+END_x")) {
      assertEquals(
          new Problem(Refusal.BODY_UNBALANCED, 2),
          problem("* a\n", 0, Extent.SECTION, "x\n" + half + "\ny\n"),
          half);
    }
    assertEquals(
        new Problem(Refusal.BODY_UNBALANCED, 6),
        problem("* a\n", 0, Extent.SUBTREE, "** b\n\n:END:\n"));
    // Those that were there may stay, not become more.
    assertEquals("* a\n:END:\ny\n", section("* a\n:END:\nx\n", 0, ":END:\ny\n"));
    assertEquals(
        Refusal.BODY_UNBALANCED,
        problem("* a\nx\n:END:\n", 0, Extent.SECTION, "x\n:END:\n:END:\n").reason());
    String whole = ":NOTES:\nx\n:END:\n#+begin_src x\n:END:\n#+end_src\n";
    assertEquals("* a\n" + whole, section("* a\n", 0, whole));
  }

  @Test
  void refusesCharactersThatNoFileHas() {
    assertEquals(
        new Problem(Refusal.INVALID_CHARACTER, 1), problem("* a\n", 0, Extent.SECTION, "x\u0000"));
    assertEquals(
        new Problem(Refusal.INVALID_CHARACTER, 2),
        problem("* a\n", 0, Extent.SECTION, "x\n\uD83Dy"));
    assertEquals(
        new Problem(Refusal.INVALID_CHARACTER, 3),
        problem("* a\r\n", 0, Extent.SECTION, "x\ny\rz\n"));
    assertEquals(
        new Problem(Refusal.INVALID_CHARACTER, 1), problem("* a\n", 0, Extent.SECTION, "x\r"));
    assertEquals(
        new Problem(Refusal.INVALID_CHARACTER, 0),
        problem("* a\n", 0, Extent.BEFORE_FIRST_HEADLINE, "\uFEFFx"));
    // A line that had one keeps it.
    assertEquals("* a\nx\ry\nz\n", section("* a\nx\ry\n", 0, "x\ry\nz\n"));
  }

  /** New keywords are welcome as long as no headline is read otherwise for it. */
  @Test
  void refusesKeywordsThatChangeHeadlines() {
    String text = "* a\nx\n* NEXT b\n";
    assertEquals(
        new Problem(Refusal.BODY_CHANGES_KEYWORDS, 2),
        problem(text, 0, Extent.SECTION, "x\n#+TODO: NEXT | GONE\n"));
    assertEquals(
        Refusal.BODY_CHANGES_KEYWORDS,
        problem(text, 0, Extent.BEFORE_FIRST_HEADLINE, "#+TODO: NEXT | GONE\n").reason());
    String declared = "#+TODO: NEXT | GONE\n" + text;
    assertEquals(
        new Problem(Refusal.BODY_CHANGES_KEYWORDS, 0),
        problem(declared, 0, Extent.BEFORE_FIRST_HEADLINE, ""));
    assertEquals(
        "#+TODO: WAIT | GONE\n" + text,
        after(text, 0, Extent.BEFORE_FIRST_HEADLINE, "#+TODO: WAIT | GONE\n"));
  }

  @Test
  void refusesAFileThatEndsInACarriageReturn() {
    assertEquals(
        Refusal.CARRIAGE_RETURN, problem("* a\nx\n* b\r", 0, Extent.SECTION, "y").reason());
  }

  @Test
  void printsNoContent() {
    assertFalse(edit(FILE, ONE, Extent.SECTION, "secret").toString().contains("secret"));
    assertFalse(edit(FILE, ONE, Extent.SECTION, "secret").toString().contains("first"));
  }

  /**
   * On any file: the editor finds what it saved, saving it again changes nothing, the rest of the
   * file is as it was, and the parser reads the entry as if it were alone.
   */
  @Test
  void whatIsSavedIsWhatIsRead() {
    TreeMap<String, Integer> outcomes = new TreeMap<>();
    int written = 0;
    for (int seed = 0; seed < 6_000; seed++) {
      Random random = new Random(seed);
      String text = GeneratedFilesTest.text(random);
      OrgFile file = file(text);
      int entries = file.document().allEntries().size();
      if (entries == 0) {
        continue;
      }
      int entry = random.nextInt(entries);
      ReplaceBody edit = F19Cases.any(random, file, entry);
      Situation situation = new Situation(file, OptionalInt.of(entry), PREFERENCES, NOW);
      Outcome outcome = edit.plan(situation);
      Optional<Problem> problem = edit.problem(situation);
      assertEquals(outcome instanceof Outcome.Refused, problem.isPresent(), "seed " + seed);
      problem.ifPresent(one -> assertTrue(one.offset() <= edit.after().length()));
      outcomes.merge(
          problem.map(one -> one.reason().toString()).orElse(outcome.getClass().getSimpleName()),
          1,
          Integer::sum);
      if (outcome instanceof Outcome.Planned(EditPlan plan)) {
        written++;
        check("seed " + seed, file, entry, edit, plan.apply(file.document().source()).text());
      }
    }
    System.out.println("edited texts: " + outcomes);
    assertTrue(written > 2_000, "written: " + written);
  }

  private static void check(
      String seed, OrgFile file, int entry, ReplaceBody edit, SourceText saved) {
    OrgFile now = file(saved.text());
    assertEquals(
        DocumentOutline.of(OrgParser.parse(saved, file.settings().syntax())),
        DocumentOutline.of(now.document()),
        seed);
    String body = ReplaceBody.body(now, entry, edit.extent());
    if (!edit.after().isEmpty()) {
      String typed = edit.after() + (edit.after().endsWith("\n") ? "" : "\n");
      boolean asTyped = now.document().source().lineEndings().style().name().equals("MIXED");
      assertEquals(
          (asTyped ? typed : typed.replace("\r\n", "\n")).replace("\r\n", "\n"),
          body.replace("\r\n", "\n"),
          seed);
    }
    // A whole file may have lost the entry.
    boolean ofFile = edit.reach() == Operation.Reach.WHOLE_FILE;
    OptionalInt target = ofFile ? OptionalInt.empty() : OptionalInt.of(entry);
    Situation next = new Situation(now, target, PREFERENCES, NOW);
    assertEquals(
        new Outcome.NoChange(), new ReplaceBody(edit.extent(), body, body).plan(next), seed);
    if (!ofFile && !saved.lineEndings().style().name().equals("MIXED")) {
      assertReadAlone(seed, now, entry);
    }
  }

  private static void assertReadAlone(String seed, OrgFile file, int entry) {
    SourceText source = file.document().source();
    Span span = file.document().allEntries().get(entry).span();
    List<EntryOutline> alone =
        DocumentOutline.of(
                OrgParser.parse(SourceText.of(source.text(span)), file.settings().syntax()))
            .entries();
    List<EntryOutline> inFile =
        new ArrayList<>(DocumentOutline.of(file.document()).entries())
            .subList(entry, entry + alone.size());
    assertEquals(alone, inFile, seed);
  }
}
