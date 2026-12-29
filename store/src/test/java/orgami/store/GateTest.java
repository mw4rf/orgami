package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static orgami.store.Change.failure;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.EntryChange.Removed;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.Scope.Place;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.ZerothSection;
import orgami.store.GateFailure.Check;
import orgami.store.GateFailure.Reason;
import orgami.store.GateFailure.Side;
import orgami.store.GateTarget.Extent;
import orgami.store.GateTarget.Located;
import orgami.store.GateTarget.Reference.ByContent;
import orgami.store.GateTarget.Reference.ById;

/**
 * Plans that are wrong in one way, one test for each reason of each check of plan/SAFETY.md §4. The
 * whole list of failures is compared: a check that sees nothing wrong must say nothing.
 */
class GateTest {
  /** Offsets: a 4, body 8, b 13, body 17, c 22, body 27. */
  private static final String TEXT = "top\n* a\naaaa\n* b\nbbbb\n** c\ncccc\n";

  /** Changes the title of {@code b}. */
  private static Change title() {
    Change change = new Change(TEXT);
    return change
        .edit(new TextEdit(15, 16, "z"))
        .region(Region.withinLine(1, new Span(15, 16)))
        .delta(new Modified(1, change.entry(1).withTitle("z")))
        .target(1, Extent.ENTRY);
  }

  /** Changes text of {@code b} that has no structure. */
  private static Change body(String text) {
    Change change = new Change(TEXT);
    return change
        .edit(new TextEdit(17, 22, text))
        .regionOf(1)
        .delta(new Modified(1, change.entry(1)))
        .target(1, Extent.ENTRY);
  }

  private static EntryOutline outline(String text) {
    return Change.outline(text).entries().getFirst();
  }

  // --- What passes

  @Test
  void passesARightPlanWithTheBytesToWrite() {
    GateVerdict.Passed passed = (GateVerdict.Passed) title().check();

    String expected = TEXT.replace("* b", "* z");
    assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), passed.content());
    assertEquals(expected, passed.after().text());
    passed.content()[0] = 0;
    assertEquals('t', passed.content()[0]);
    assertFalse(passed.toString().contains("top"));
    body("b\nb\n").assertPasses();
  }

  @Test
  void passesInsertionsAtBothEndsOfARegion() {
    Change change = new Change("* a\n* b\n");
    change
        .edit(TextEdit.insert(4, "x\n"))
        .edit(TextEdit.insert(8, "y\n"))
        .region(Region.lines(0, new Span(4, 4)))
        .region(Region.lines(1, new Span(8, 8)))
        .delta(new Modified(0, change.entry(0)), new Modified(1, change.entry(1)))
        .assertPasses();
  }

  /**
   * The inserted lines resemble what is around: no difference found in the texts tells the place.
   */
  @Test
  void passesAnInsertionThatResemblesItsSurroundings() {
    Change change = new Change("* a\n* a\n* a\n");
    change
        .edit(TextEdit.insert(4, "* a\n"))
        .region(Region.lines(0, new Span(4, 4)))
        .delta(new Added(1, change.entry(0)))
        .assertPasses();
  }

  @Test
  void refusalNeedsAReason() {
    assertThrows(IllegalArgumentException.class, () -> new GateVerdict.Refused(List.of()));
    assertThrows(IllegalArgumentException.class, () -> failure(Reason.TOO_LARGE, -1));
    assertEquals(Check.G6_SIZE, failure(Reason.TOO_LARGE, 0).check());
  }

  /** The identifier of the check is what a refusal is reported and counted by. */
  @Test
  void everyReasonIsOfItsCheck() {
    Map<Check, Integer> reasons = new EnumMap<>(Check.class);
    for (Reason reason : Reason.values()) {
      reasons.merge(reason.check(), 1, Integer::sum);
    }
    assertEquals(List.of(3, 4, 2, 7, 6, 4, 4, 6), List.copyOf(reasons.values()));
    assertEquals(
        List.of(
            Check.G1_CONTAINMENT,
            Check.G2_REPARSE,
            Check.G3_OUTSIDE_IDENTITY,
            Check.G4_STRUCTURAL_DELTA,
            Check.G5_ENCODING,
            Check.G6_SIZE,
            Check.G7_TARGET,
            Check.G8_SYNTAX),
        List.of(
            Reason.CHANGE_OUTSIDE_REGIONS.check(),
            Reason.NOT_TILED.check(),
            Reason.UNDECLARED_CHANGE.check(),
            Reason.ENTRY_COUNT.check(),
            Reason.NEWLINE_IN_FIELD.check(),
            Reason.TEXT_DIFFERS.check(),
            Reason.TARGET_NOT_AFFECTED.check(),
            Reason.UNBALANCED_DELIMITER.check()));
    assertEquals(Side.BEFORE, Reason.UNDECLARED_LOSS.side());
    assertEquals(Side.AFTER, Reason.ENTRY_COUNT.side());
  }

  // --- G1

  @Test
  void g1RefusesAnEditOutsideTheRegions() {
    Change change = title();
    change.regions.clear();
    change
        .region(Region.withinLine(1, new Span(13, 14)))
        .assertRefused(
            failure(Reason.EDIT_OUTSIDE_REGIONS, 15), failure(Reason.CHANGE_OUTSIDE_REGIONS, 14));
  }

  @Test
  void g1RefusesAPlanWithoutRegion() {
    Change change = title();
    change.regions.clear();
    change.assertRefused(
        failure(Reason.EDIT_OUTSIDE_REGIONS, 15), failure(Reason.CHANGE_OUTSIDE_REGIONS, 15));
  }

  /** The texts agree with the regions: only the edits do not. */
  @Test
  void g1RefusesAnEditWithoutEffectOutsideTheRegions() {
    Change change = title();
    change.edits.addFirst(new TextEdit(8, 9, "a"));
    change.assertRefused(failure(Reason.EDIT_OUTSIDE_REGIONS, 8));
  }

  @Test
  void g1RefusesAnEditLongerThanTheRegions() {
    Change change = body("b\n");
    change.regions.clear();
    change
        .region(Region.lines(1, new Span(17, 21)))
        .assertRefused(failure(Reason.EDIT_OUTSIDE_REGIONS, 17));
    change.regions.clear();
    change
        .region(Region.lines(1, new Span(18, 22)))
        .assertRefused(failure(Reason.EDIT_OUTSIDE_REGIONS, 17));
  }

  @Test
  void g1RefusesARegionBeyondItsScope() {
    int length = TEXT.length();
    for (Region wrong :
        List.of(
            Region.lines(1, new Span(12, 22)),
            Region.lines(1, new Span(13, 23)),
            Region.lines(3, new Span(27, 27)),
            new Region(new Span(0, 5), Place.ZEROTH_SECTION, Region.Extent.LINES),
            // The final newline is neither added nor removed.
            Region.endOfFile(length),
            new Region(new Span(length - 1, length), Place.END_OF_FILE, Region.Extent.LINES))) {
      title()
          .region(wrong)
          .assertRefused(failure(Reason.REGION_NOT_IN_SCOPE, wrong.span().start()));
    }
    title().region(Region.lines(1, new Span(13, 22))).assertPasses();
    title()
        .region(new Region(new Span(0, 4), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .assertPasses();
  }

  @Test
  void g1RefusesARegionBeyondTheText() {
    title()
        .region(Region.lines(2, new Span(22, TEXT.length() + 1)))
        .assertRefused(failure(Reason.REGION_NOT_IN_SCOPE, 22));
  }

  /** The new text is not what the plan gives, so other checks see it as well. */
  @Test
  void g1FindsAChangeOutsideTheRegionsInTheTextsAlone() {
    // Before the regions, after them, and between two of them.
    title()
        .damage("aaaa", "aaxa")
        .assertRefused(
            failure(Reason.CHANGE_OUTSIDE_REGIONS, 10),
            failure(Reason.UNDECLARED_CHANGE, 4),
            failure(Reason.TEXT_DIFFERS, 10));
    title()
        .damage("cccc", "ccxc")
        .assertRefused(
            failure(Reason.CHANGE_OUTSIDE_REGIONS, 16),
            failure(Reason.UNDECLARED_CHANGE, 22),
            failure(Reason.TEXT_DIFFERS, 29));
    title()
        .region(Region.lines(0, new Span(4, 4)))
        .damage("aaaa", "aaxa")
        .assertRefused(
            failure(Reason.CHANGE_OUTSIDE_REGIONS, 4),
            failure(Reason.UNDECLARED_CHANGE, 4),
            failure(Reason.TEXT_DIFFERS, 10));
  }

  /** The pieces outside the regions must not overlap in the new text. */
  @Test
  void g1NeedsEachPieceForItself() {
    Change change = new Change("aXa\n");
    change
        .edit(new TextEdit(0, 3, "a"))
        .region(new Region(new Span(1, 2), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("a\n")
        .assertRefused(
            failure(Reason.EDIT_OUTSIDE_REGIONS, 0), failure(Reason.CHANGE_OUTSIDE_REGIONS, 2));

    // The middle piece is there, but only within the last one.
    Change three = new Change("1b2bc\n");
    three
        .edit(new TextEdit(0, 1, "x"))
        .edit(new TextEdit(1, 3, ""))
        .region(new Region(new Span(0, 1), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .region(new Region(new Span(2, 3), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("a\n")
        .assertRefused(
            failure(Reason.EDIT_OUTSIDE_REGIONS, 1), failure(Reason.CHANGE_OUTSIDE_REGIONS, 1));
  }

  @Test
  void g1LooksForEachPieceAfterTheOneBefore() {
    // The first b is that of the start.
    Change start = new Change("b1b2c\n");
    start
        .edit(new TextEdit(1, 3, "x"))
        .region(new Region(new Span(1, 2), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .region(new Region(new Span(3, 4), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("a\n")
        .assertRefused(
            failure(Reason.EDIT_OUTSIDE_REGIONS, 1), failure(Reason.CHANGE_OUTSIDE_REGIONS, 2));
    // One b is left for two.
    Change twice = new Change("1b2b3c\n");
    twice
        .edit(new TextEdit(1, 2, ""))
        .region(new Region(new Span(0, 1), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .region(new Region(new Span(2, 3), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .region(new Region(new Span(4, 5), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("a\n")
        .assertRefused(
            failure(Reason.EDIT_OUTSIDE_REGIONS, 1), failure(Reason.CHANGE_OUTSIDE_REGIONS, 3));
  }

  @Test
  void g1ComparesTheTextsAlsoWhenARegionIsAtTheEnd() {
    title()
        .region(Region.lines(2, new Span(32, 32)))
        .damage("aaaa", "aaxa")
        .assertRefused(
            failure(Reason.CHANGE_OUTSIDE_REGIONS, 10),
            failure(Reason.UNDECLARED_CHANGE, 4),
            failure(Reason.TEXT_DIFFERS, 10));
  }

  // --- G2

  private static GateVerdict checkWith(Change change, Document read) {
    SourceText after = change.input().after();
    return new Gate(
            (source, settings) -> source.equals(after) ? read : OrgParser.parse(source, settings),
            Utf8::encode,
            Change.LIMIT)
        .check(change.input());
  }

  @Test
  void g2RefusesATreeThatDoesNotTile() {
    Change change = title();
    SourceText after = change.input().after();
    Document right = Change.parse(after.text());
    Document hole = new Document(after, Optional.empty(), Optional.empty(), right.entries());

    assertEquals(List.of(failure(Reason.NOT_TILED, 0)), Change.failures(checkWith(change, hole)));
  }

  @Test
  void g2RefusesATreeOfAnotherText() {
    assertEquals(
        List.of(failure(Reason.PARSED_TEXT_DIFFERS, 15)),
        Change.failures(checkWith(title(), Change.parse(TEXT))));
  }

  @Test
  void g2RefusesWhenTheParserFails() {
    Gate gate =
        new Gate(
            (_, _) -> {
              throw new IllegalStateException();
            },
            Utf8::encode,
            Change.LIMIT);

    assertEquals(
        List.of(failure(Reason.PARSER_FAILED, 0)), Change.failures(gate.check(title().input())));
  }

  @Test
  void g2RefusesAnOldDocumentReadWithOtherSettings() {
    Change change = new Change("* NEXT a\nx\n");
    change.replace("x", "y").regionOf(0).delta(new Modified(0, change.entry(0))).settings =
        new SyntaxSettings(Set.of("NEXT"));
    change.assertRefused(failure(Reason.BASE_READ_DIFFERENTLY, 0));
  }

  /** Its digest is the right one, and the block in it is said to be a paragraph. */
  @Test
  void g2DoesNotRelyOnTheOldDocumentForWhatTheDigestLacks() {
    String text = "#+begin_src\n#+end_src\n* a\n";
    Document right = Change.parse(text);
    Span top = right.zerothSection().orElseThrow().span();
    Document wrong =
        new Document(
            right.source(),
            Optional.empty(),
            Optional.of(new ZerothSection(top, List.of(new Paragraph(top)))),
            right.entries());
    Change change = new Change(text);
    GateInput input =
        change
            .replace("* a", "* b")
            .regionOf(0)
            .delta(new Modified(0, change.entry(0).withTitle("b")))
            .input();
    GateInput misread =
        new GateInput(wrong, input.settings(), input.plan(), input.after(), input.target());

    assertEquals(List.of(), Change.failures(new Gate(Change.LIMIT).check(misread)));
  }

  // --- G3

  @Test
  void g3RefusesAnUndeclaredChangeInADeclaredRegion() {
    Change change = title();
    change.regionOf(0).edits.addFirst(new TextEdit(8, 9, "x"));
    change.assertRefused(failure(Reason.UNDECLARED_CHANGE, 4));
  }

  @Test
  void g3RefusesAnUndeclaredChangeBeforeTheFirstHeadline() {
    Change change = title();
    change.region(new Region(new Span(0, 4), Place.ZEROTH_SECTION, Region.Extent.LINES));
    change.edits.addFirst(new TextEdit(0, 1, "x"));
    change.assertRefused(failure(Reason.UNDECLARED_CHANGE, 0));
  }

  /** The number of entries is wrong as well, which G4 sees. */
  @Test
  void g3RefusesTheLossOfAnEntry() {
    Change change = title();
    change.regionOf(0).edits.addFirst(new TextEdit(4, 13, ""));
    change.assertRefused(failure(Reason.UNDECLARED_LOSS, 4), failure(Reason.ENTRY_COUNT, 4));

    Change last = title();
    last.regionOf(2).edits.add(new TextEdit(22, 32, ""));
    last.assertRefused(failure(Reason.UNDECLARED_LOSS, 22), failure(Reason.ENTRY_COUNT, 22));
  }

  /** The entries are all there, and one text was exchanged for another. */
  @Test
  void g3RefusesEntriesInAnotherOrder() {
    Change change = new Change("* a\n* b\n* c\n");
    change
        .edit(new TextEdit(0, 8, "* b\n* a\n* n\n"))
        .regionOf(0)
        .regionOf(1)
        .assertRefused(
            failure(Reason.UNDECLARED_LOSS, 4),
            failure(Reason.ENTRY_COUNT, 0),
            failure(Reason.UNDECLARED_HEADLINE, 0));
  }

  @Test
  void g3NeedsEachEntryForItself() {
    Change change = new Change("* a\n* a\n* b\n");
    change
        .edit(new TextEdit(0, 4, ""))
        .regionOf(0)
        .assertRefused(failure(Reason.UNDECLARED_LOSS, 4), failure(Reason.ENTRY_COUNT, 4));
  }

  // --- The final newline

  @Test
  void theFinalNewlineIsAddedToTheLastEntryWhoeverChanges() {
    for (String newline : List.of("\n", "\r\n")) {
      Change change = new Change("* a" + newline + "* b" + newline + "x");
      int length = change.before.source().length();
      change
          .edit(new TextEdit(2, 3, "z"))
          .edit(TextEdit.insert(length, newline))
          .region(Region.withinLine(0, new Span(2, 3)))
          .region(Region.endOfFile(length))
          .delta(new Modified(0, change.entry(0).withTitle("z")))
          .newline(FinalNewline.ADDED)
          .assertPasses();
    }
  }

  @Test
  void theFinalNewlineCompletesATextWithoutEntry() {
    Change change = new Change("top");
    change
        .edit(TextEdit.insert(3, "\n* n\n"))
        .region(Region.endOfFile(3))
        .region(new Region(new Span(3, 3), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .delta(new Added(0, outline("* n\n")))
        .newline(FinalNewline.ADDED)
        .assertPasses();
  }

  /** The way back: the text before the added entry keeps its newline, and the end has none. */
  @Test
  void theFinalNewlineIsRemovedFromTheLastTextOnly() {
    Change entry = new Change("* a\n");
    entry
        .edit(TextEdit.insert(4, "* b"))
        .region(Region.lines(0, new Span(4, 4)))
        .delta(new Added(1, outline("* b\n")))
        .newline(FinalNewline.REMOVED)
        .assertPasses();

    Change newline = new Change("* a\r\nx\r\n");
    newline
        .edit(new TextEdit(6, 8, ""))
        .region(new Region(new Span(6, 8), Place.END_OF_FILE, Region.Extent.LINES))
        .newline(FinalNewline.REMOVED)
        .assertPasses();
  }

  @Test
  void g1RefusesAnotherPlaceForTheFinalNewline() {
    Change added = new Change("* a\nx");
    added
        .edit(TextEdit.insert(5, "\n"))
        .region(Region.endOfFile(5))
        .region(Region.endOfFile(4))
        .newline(FinalNewline.ADDED)
        .assertRefused(failure(Reason.REGION_NOT_IN_SCOPE, 4));

    Change removed = new Change("* a\nx\n");
    removed
        .edit(new TextEdit(5, 6, ""))
        .region(new Region(new Span(4, 6), Place.END_OF_FILE, Region.Extent.LINES))
        .newline(FinalNewline.REMOVED)
        .assertRefused(failure(Reason.REGION_NOT_IN_SCOPE, 4));
  }

  @Test
  void g5RefusesAChangeThatLeavesTheEndIncomplete() {
    Change forgotten = new Change("* a\nx");
    forgotten
        .replace("a", "z")
        .regionOf(0)
        .delta(new Modified(0, forgotten.entry(0).withTitle("z")))
        .newline(FinalNewline.ABSENT)
        .assertRefused(failure(Reason.FINAL_NEWLINE, 5));

    Change lost = new Change("* a\nx\n");
    lost.edit(new TextEdit(4, 6, "y"))
        .regionOf(0)
        .delta(new Modified(0, lost.entry(0)))
        .assertRefused(failure(Reason.FINAL_NEWLINE, 5));
  }

  // --- G4

  @Test
  void g4RefusesAnotherHeadlineThanDeclared() {
    EntryOutline right = title().entry(1).withTitle("z");
    for (EntryOutline wrong :
        List.of(
            right.withTitle("y"),
            right.withLevel(2),
            right.withKeyword(Optional.of("TODO")),
            right.withPriority(Optional.of("[#A]")),
            right.withCommented(true),
            right.withTags(List.of("x")))) {
      Change change = title();
      change.changes.clear();
      change.delta(new Modified(1, wrong)).assertRefused(failure(Reason.HEADLINE_DIFFERS, 13));
    }
  }

  @Test
  void g4RefusesAnotherPlanningLineThanDeclared() {
    Change change = body("SCHEDULED: <2026-01-05 Mon>\n");
    change.assertRefused(failure(Reason.PLANNING_DIFFERS, 13));
    change.changes.clear();
    change
        .delta(
            new Modified(
                1,
                change
                    .entry(1)
                    .withPlanning(outline("* b\nSCHEDULED: <2026-01-05 Mon>\n").planning())))
        .assertPasses();
  }

  @Test
  void g4RefusesOtherPropertiesOrDrawersThanDeclared() {
    body(":PROPERTIES:\n:A: 1\n:END:\n").assertRefused(failure(Reason.PROPERTIES_DIFFER, 13));
    body(":LOG:\n:END:\n").assertRefused(failure(Reason.DRAWERS_DIFFER, 13));
  }

  @Test
  void g4LooksBeforeTheFirstHeadlineToo() {
    Change change = new Change(TEXT);
    change
        .edit(new TextEdit(0, 4, ":PROPERTIES:\n:A: 1\n:END:\n:LOG:\n:END:\n"))
        .region(new Region(new Span(0, 4), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("top\n")
        .assertRefused(failure(Reason.PROPERTIES_DIFFER, 0), failure(Reason.DRAWERS_DIFFER, 0));
    change.zeroth(":PROPERTIES:\n:A: 1\n:END:\n:LOG:\n:END:\n").assertPasses();
  }

  @Test
  void g4RefusesADeltaThatDoesNotFit() {
    title()
        .delta(new Removed(3))
        .target(new GateTarget.WholeFile())
        .assertRefused(failure(Reason.DELTA_DOES_NOT_FIT, TEXT.length()));
  }

  @Test
  void g4RefusesTheLackOfADeclaredEntry() {
    Change change = title();
    change
        .delta(new Added(3, outline("* n\n")))
        .assertRefused(failure(Reason.ENTRY_COUNT, TEXT.length()));
  }

  @Test
  void g4RefusesADeclaredChangeThatDoesNotHappen() {
    Change entry = title();
    entry.changes.addFirst(new Modified(0, entry.entry(0)));
    entry.target(new GateTarget.WholeFile()).assertRefused(failure(Reason.NO_EFFECT, 4));

    Change top = title();
    top.zeroth("top\n")
        .target(new GateTarget.WholeFile())
        .assertRefused(failure(Reason.NO_EFFECT, 0));
  }

  // --- G5

  @Test
  void g5RefusesWhatCannotBeEncoded() {
    body("b\uD83Db\n").assertRefused(failure(Reason.NOT_ENCODABLE, 18));
  }

  @Test
  void g5RefusesBytesThatAreNotThoseOfTheText() {
    for (String wrong : List.of("x", "")) {
      Gate gate = new Gate(OrgParser::parse, _ -> Utf8.encode(wrong), Change.LIMIT);
      assertEquals(
          List.of(failure(Reason.NOT_ENCODABLE, 0)), Change.failures(gate.check(title().input())));
    }
    Gate invalid = new Gate(OrgParser::parse, _ -> new byte[] {(byte) 0xFF}, Change.LIMIT);
    assertEquals(
        List.of(failure(Reason.NOT_ENCODABLE, 0)), Change.failures(invalid.check(title().input())));
  }

  @Test
  void g5RefusesAByteOrderMarkThatComesOrGoes() {
    Region top = new Region(new Span(0, 1), Place.ZEROTH_SECTION, Region.Extent.LINES);
    Change goes = new Change("\uFEFFt\n");
    goes.edit(new TextEdit(0, 1, ""))
        .region(top)
        .zeroth("t\n")
        .assertRefused(failure(Reason.BYTE_ORDER_MARK, 0));
    Change comes = new Change("t\n");
    comes
        .edit(TextEdit.insert(0, "\uFEFF"))
        .region(top)
        .zeroth("t\n")
        .assertRefused(failure(Reason.BYTE_ORDER_MARK, 0));
  }

  @Test
  void g5RefusesAnotherLineEndingThanThatOfTheFile() {
    body("b\r\n").assertRefused(failure(Reason.LINE_ENDING_STYLE, 0), ending(17));
    body("bbbb\nb\r\n").assertRefused(failure(Reason.LINE_ENDING_STYLE, 0));

    // Alone, the \n makes the \r of the other lines a character of them: G4 sees it.
    Change crlf = new Change("* a\r\n* b\r\nx\r\n");
    crlf.edit(new TextEdit(10, 13, "x\r\ny\n"))
        .regionOf(1)
        .delta(new Modified(1, crlf.entry(1)))
        .assertRefused(
            failure(Reason.HEADLINE_DIFFERS, 0),
            failure(Reason.HEADLINE_DIFFERS, 5),
            failure(Reason.LINE_ENDING_STYLE, 0));

    // All lines change their ending.
    Change all = new Change("t\r\n");
    all.edit(new TextEdit(0, 3, "x\n"))
        .region(new Region(new Span(0, 3), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("x\n")
        .assertRefused(failure(Reason.LINE_ENDING_STYLE, 0), ending(0));
  }

  private static GateFailure ending(int offset) {
    return failure(Reason.LINE_ENDING_OF_LINE, offset);
  }

  @Test
  void aFileWithoutLineEndingTakesOneStyle() {
    for (String text : List.of("x\ny\n", "x\r\ny\r\n", "x\ny\r\n")) {
      Change change = new Change("t");
      change
          .edit(new TextEdit(0, 1, text))
          .region(new Region(new Span(0, 1), Place.ZEROTH_SECTION, Region.Extent.LINES))
          .zeroth("x\n")
          .newline(FinalNewline.ADDED);
      if (text.equals("x\ny\r\n")) {
        change.assertRefused(failure(Reason.LINE_ENDING_STYLE, 0));
      } else {
        change.assertPasses();
      }
    }
  }

  @Test
  void aFileMayLoseItsLastLineEnding() {
    for (String text : List.of("* a\n", "* a\r\n")) {
      Change change = new Change(text);
      change
          .edit(new TextEdit(0, text.length(), ""))
          .regionOf(0)
          .delta(new Removed(0))
          .assertPasses();
    }
  }

  @Test
  void inAFileWithMixedLineEndingsEachLineKeepsItsOwn() {
    Change swapped = new Change("a\r\nb\nc\n");
    swapped
        .edit(new TextEdit(0, 5, "x\ny\r\n"))
        .region(new Region(new Span(0, 7), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("x\n")
        .assertRefused(ending(0));
    // Added and removed lines leave the others as they were.
    for (String text : List.of("x\r\ny\n", "x\r\nn\r\ny\n", "x\r\nn\ny\n", "y\n", "x\r\n", "")) {
      Change change = new Change("a\r\nb\nc\nd\r\n");
      change
          .edit(new TextEdit(0, 5, text))
          .region(new Region(new Span(0, 5), Place.ZEROTH_SECTION, Region.Extent.LINES))
          .zeroth("x\n")
          .assertPasses();
    }
  }

  @Test
  void aFileWithMixedLineEndingsMayLoseOneOfThem() {
    Region top = new Region(new Span(0, 7), Place.ZEROTH_SECTION, Region.Extent.LINES);
    Change removed = new Change("a\r\nb\nc\n");
    removed.edit(new TextEdit(0, 3, "")).region(top).zeroth("x\n").assertPasses();
    // Two lines become one, whose ending is that of neither.
    Change replaced = new Change("a\r\nb\nc\nd\r\n");
    replaced.edit(new TextEdit(3, 7, "x\r\n")).region(top).zeroth("x\n").assertRefused(ending(3));
  }

  @Test
  void g5RefusesANewlineInAField() {
    Change change = title();
    change.edits.clear();
    change.edit(new TextEdit(15, 16, "z\nx")).assertRefused(failure(Reason.NEWLINE_IN_FIELD, 15));
  }

  /** An edit may touch a field and bring a line after it, if the plan has a region for lines. */
  @Test
  void aNewlineBesideAFieldNeedsARegionForLines() {
    Change change = title();
    change.edit(TextEdit.insert(16, "\nx")).assertRefused(failure(Reason.NEWLINE_IN_FIELD, 16));
    change.region(Region.lines(1, new Span(16, 16))).assertPasses();
  }

  @Test
  void g5RefusesAFieldOfSeveralLines() {
    Change change = title();
    change
        .region(Region.withinLine(1, new Span(16, 18)))
        .assertRefused(failure(Reason.NEWLINE_IN_FIELD, 16));
    // To the last character of the text.
    title()
        .region(Region.withinLine(2, new Span(31, 32)))
        .assertRefused(failure(Reason.NEWLINE_IN_FIELD, 31));
    title()
        .region(Region.withinLine(2, new Span(31, 33)))
        .assertRefused(failure(Reason.REGION_NOT_IN_SCOPE, 31));
  }

  // --- G6

  @Test
  void g6RefusesATextThatIsNotTheResultOfTheEdits() {
    body("b\n").damage("b\n** c", "b\nx\n** c").assertRefused(failure(Reason.SIZE_DIFFERS, 31));
    body("bb\n").damage("bb\n", "bx\n").assertRefused(failure(Reason.TEXT_DIFFERS, 18));
    body("bb\n").damage("bb\n", "b\n").assertRefused(failure(Reason.SIZE_DIFFERS, 29));
    // As many characters, more bytes.
    body("bb\n").damage("bb\n", "bé\n").assertRefused(failure(Reason.SIZE_DIFFERS, 30));
  }

  @Test
  void g6CountsBytes() {
    body("é\uD83D\uDE00\n").assertPasses();
  }

  @Test
  void g6RefusesEditsThatDoNotFit() {
    Change change = new Change("* a\r\n");
    change
        .edit(TextEdit.insert(4, "x"))
        .regionOf(0)
        .assertRefused(failure(Reason.EDITS_DO_NOT_FIT, 4));
    // The offset is that of the edit, not the place in the new text.
    Change second = new Change("* a\nx\n");
    second
        .edit(TextEdit.insert(4, "yy"))
        .edit(TextEdit.insert(5, "\r"))
        .regionOf(0)
        .assertRefused(failure(Reason.EDITS_DO_NOT_FIT, 5));
  }

  @Test
  void g6RefusesAnEditBeyondTheText() {
    Change change = title();
    change.edits.add(new TextEdit(32, 33, ""));
    // The new text is the old one here, since the plan gives none.
    change.damage("* b", "* z");
    change.assertRefused(
        failure(Reason.EDIT_OUTSIDE_REGIONS, 32), failure(Reason.EDITS_DO_NOT_FIT, 32));
  }

  @Test
  void g6RefusesAFileThatWouldBeTooLarge() {
    Change change = body("é\n");
    change.limit = 30;
    change.assertPasses();
    change.limit = 29;
    change.assertRefused(failure(Reason.TOO_LARGE, 29));
  }

  // --- G7

  private static final String TREE =
      "* a\n:PROPERTIES:\n:id: 1\n:END:\n** b\n*** c\n** d\n** b\n* a\n";

  private static Change tree(int modified) {
    Change change = new Change(TREE);
    int end = change.before.allEntries().get(modified).ownSpan().end();
    return change
        .edit(TextEdit.insert(end, "x\n"))
        .region(Region.lines(modified, new Span(end, end)))
        .delta(new Modified(modified, change.entry(modified)));
  }

  private static int start(int entry) {
    return Change.parse(TREE).allEntries().get(entry).span().start();
  }

  @Test
  void g7RefusesTheChangeOfAnotherEntry() {
    // Same title, same path, same text: only the ordinal tells them apart.
    tree(4)
        .target(1, Extent.ENTRY)
        .assertRefused(
            failure(Reason.TARGET_NOT_AFFECTED, start(1)),
            failure(Reason.OTHER_ENTRY_AFFECTED, start(1)));
    tree(1).target(1, Extent.ENTRY).assertPasses();
    tree(4).target(4, Extent.ENTRY).assertPasses();
  }

  @Test
  void g7RefusesAReferenceThatIsNotThatOfTheEntry() {
    Located right = Change.byContent(Change.parse(TREE), 4, Extent.ENTRY);
    ByContent reference = (ByContent) right.reference();
    assertEquals(new ByContent(List.of("a", "b"), 1, reference.textHash()), reference);
    for (GateTarget.Reference wrong :
        List.of(
            new ByContent(List.of("b"), 1, reference.textHash()),
            new ByContent(List.of("a", "b"), 0, reference.textHash()),
            new ByContent(List.of("a", "b"), 2, reference.textHash()),
            new ByContent(List.of("a", "b"), 1, "0"))) {
      tree(4)
          .target(new Located(4, wrong, Extent.ENTRY))
          .assertRefused(failure(Reason.REFERENCE_DIFFERS, start(4)));
    }
  }

  /** The two parents have the same title, so the path and the ordinal are those of both. */
  @Test
  void g7RefusesAReferenceOfTwoEntries() {
    Change change = new Change("* a\n** b\n* a\n** b\n");
    change
        .edit(TextEdit.insert(9, "x\n"))
        .regionOf(1)
        .delta(new Modified(1, change.entry(1)))
        .target(1, Extent.ENTRY)
        .assertRefused(failure(Reason.REFERENCE_DIFFERS, 4));
  }

  @Test
  void g7RefusesAnEntryThatIsNotThere() {
    ByContent any = new ByContent(List.of(), 0, "0");
    tree(1)
        .target(new Located(6, any, Extent.ENTRY))
        .assertRefused(failure(Reason.REFERENCE_DIFFERS, TREE.length()));
    assertThrows(IllegalArgumentException.class, () -> new Located(-1, any, Extent.ENTRY));
  }

  @Test
  void g7LetsAncestorsCountTheirChildren() {
    for (int ancestor : List.of(0, 1)) {
      Change change = tree(ancestor);
      Change target = tree(2);
      change.edits.addAll(target.edits);
      change.regions.addAll(target.regions);
      change.changes.addAll(target.changes);
      change.target(2, Extent.ENTRY).assertPasses();
    }
    // Alone, the change of an ancestor is not a change of the target.
    tree(1).target(2, Extent.ENTRY).assertRefused(failure(Reason.TARGET_NOT_AFFECTED, start(2)));
    // A sibling before the target is no ancestor, whatever its level.
    tree(2)
        .target(3, Extent.ENTRY)
        .assertRefused(
            failure(Reason.TARGET_NOT_AFFECTED, start(3)),
            failure(Reason.OTHER_ENTRY_AFFECTED, start(3)));
  }

  @Test
  void g7LetsTheContentsChangeOnlyWithTheWholeSubtree() {
    tree(2).target(1, Extent.SUBTREE).assertPasses();
    tree(2)
        .target(1, Extent.ENTRY)
        .assertRefused(
            failure(Reason.TARGET_NOT_AFFECTED, start(1)),
            failure(Reason.OTHER_ENTRY_AFFECTED, start(1)));
    tree(3)
        .target(1, Extent.SUBTREE)
        .assertRefused(
            failure(Reason.TARGET_NOT_AFFECTED, start(1)),
            failure(Reason.OTHER_ENTRY_AFFECTED, start(1)));
    // To the last entry of the text.
    tree(5).target(5, Extent.SUBTREE).assertPasses();
  }

  private static Change removed(int first, int end) {
    Change change = new Change(TREE);
    for (int entry = first; entry < end; entry++) {
      change
          .edit(TextEdit.delete(change.before.allEntries().get(entry).ownSpan()))
          .regionOf(entry)
          .delta(new Removed(entry));
    }
    return change;
  }

  @Test
  void g7LetsTheTargetBeRemovedAndNothingElse() {
    removed(1, 3).target(1, Extent.SUBTREE).assertPasses();
    removed(1, 4)
        .target(1, Extent.SUBTREE)
        .assertRefused(failure(Reason.OTHER_ENTRY_AFFECTED, start(1)));
    // An ancestor may change, not go.
    removed(1, 3)
        .target(2, Extent.SUBTREE)
        .assertRefused(failure(Reason.OTHER_ENTRY_AFFECTED, start(2)));
  }

  @Test
  void g7RefusesAChangeOfTheTopForAnEntry() {
    Change change = new Change("t\n* a\nx\n");
    change
        .replace("t", "u")
        .replace("x", "y")
        .region(new Region(new Span(0, 2), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .regionOf(0)
        .zeroth("u\n")
        .delta(new Modified(0, change.entry(0)))
        .target(0, Extent.SUBTREE)
        .assertRefused(failure(Reason.OTHER_ENTRY_AFFECTED, 2));
  }

  private static Change added(int position) {
    Change change = new Change(TREE);
    int at =
        position == 6 ? TREE.length() : change.before.allEntries().get(position).span().start();
    return change
        .edit(TextEdit.insert(at, "* n\n"))
        .region(Region.covering(OwnSpans.of(change.before), new Span(at, at)).getFirst())
        .delta(new Added(position, outline("* n\n")));
  }

  @Test
  void g7LetsEntriesBeAddedInTheTargetOrBesideIt() {
    for (int position : List.of(1, 2, 3)) {
      added(position).target(1, Extent.ENTRY).assertPasses();
    }
    for (int position : List.of(0, 4, 6)) {
      added(position)
          .target(1, Extent.ENTRY)
          .assertRefused(failure(Reason.OTHER_ENTRY_AFFECTED, start(1)));
    }
  }

  @Test
  void g7LetsTheTargetMove() {
    Change change = removed(1, 3);
    change
        .edit(TextEdit.insert(TREE.length(), "* b\n"))
        .regionOf(5)
        .delta(new Added(6, outline("* b\n")))
        .target(1, Extent.SUBTREE)
        .assertPasses();
  }

  private static final Located BY_ID = new Located(0, new ById("1"), Extent.ENTRY);

  @Test
  void g7FindsTheEntryByItsIdentifier() {
    tree(0).target(BY_ID).assertPasses();
    tree(1)
        .target(new Located(1, new ById("1"), Extent.ENTRY))
        .assertRefused(
            failure(Reason.REFERENCE_DIFFERS, start(1)),
            failure(Reason.IDENTIFIER_CHANGED, start(1)));
    // Two entries have it: the reference is refused, and the new text still has two.
    Change twice = new Change(TREE + "* f\n:PROPERTIES:\n:ID: 1\n:END:\n");
    twice
        .insertBefore("** b\n*** c", "x\n")
        .regionOf(0)
        .delta(new Modified(0, twice.entry(0)))
        .target(BY_ID)
        .assertRefused(failure(Reason.REFERENCE_DIFFERS, 0), failure(Reason.IDENTIFIER_CHANGED, 0));
  }

  @Test
  void g7LooksForTheIdentifierInItsPropertyOnly() {
    Change change =
        new Change("* a\n:PROPERTIES:\n:ID: 1\n:END:\n* b\n:PROPERTIES:\n:A: 1\n:END:\n");
    change
        .edit(new TextEdit(2, 3, "z"))
        .regionOf(0)
        .delta(new Modified(0, change.entry(0).withTitle("z")))
        .target(BY_ID)
        .assertPasses();
  }

  @Test
  void g7RefusesTheLossOrTheSharingOfTheIdentifier() {
    Change change = new Change(TREE);
    change
        .replace(":id: 1", ":id: 2")
        .regionOf(0)
        .delta(new Modified(0, outline(TREE.replace("id: 1", "id: 2"))))
        .target(BY_ID)
        .assertRefused(failure(Reason.IDENTIFIER_CHANGED, 0));
    // The other form of reference is for that.
    change.target(0, Extent.ENTRY).assertPasses();
  }

  @Test
  void g7RefusesACopyOfTheIdentifier() {
    String entry = "* n\n:PROPERTIES:\n:ID: 1\n:END:\n";
    Change copy = new Change(TREE);
    int at = start(1);
    copy.edit(TextEdit.insert(at, entry))
        .regionOf(0)
        .delta(new Added(1, outline(entry)))
        .target(BY_ID)
        .assertRefused(failure(Reason.IDENTIFIER_CHANGED, 0));

    // Moved, the entry takes it along, once.
    for (int copies : List.of(0, 1, 2)) {
      Change move = new Change("* a\n:PROPERTIES:\n:ID: 1\n:END:\n* b\n");
      move.edit(new TextEdit(0, 30, "")).regionOf(0).regionOf(1).delta(new Removed(0));
      if (copies > 0) {
        move.edit(TextEdit.insert(34, entry.repeat(copies)));
      }
      for (int i = 0; i < copies; i++) {
        move.delta(new Added(2, outline(entry)));
      }
      move.target(BY_ID);
      if (copies < 2) {
        move.assertPasses();
      } else {
        move.assertRefused(failure(Reason.IDENTIFIER_CHANGED, 0));
      }
    }
  }

  // --- G8

  /** G4 sees the additional entry, and G8 says what it is. */
  @Test
  void g8RefusesABodyLineThatIsAHeadline() {
    body("b\n* x\n")
        .assertRefused(failure(Reason.ENTRY_COUNT, 19), failure(Reason.UNDECLARED_HEADLINE, 19));
    Change last = new Change(TEXT);
    last.edit(TextEdit.insert(TEXT.length(), "* x\n"))
        .regionOf(2)
        .delta(new Modified(2, last.entry(2)))
        .assertRefused(
            failure(Reason.ENTRY_COUNT, TEXT.length()),
            failure(Reason.UNDECLARED_HEADLINE, TEXT.length()));
  }

  @Test
  void g8RefusesALineThatClosesADrawerEarly() {
    Change change = new Change("* a\n:LOG:\n- x\n:END:\n");
    change
        .replace("- x\n", "- x\n  :END:\n")
        .regionOf(0)
        .delta(new Modified(0, change.entry(0)))
        .target(0, Extent.ENTRY)
        .assertRefused(failure(Reason.UNBALANCED_DELIMITER, 0));
  }

  @Test
  void g8RefusesHalfABlockOrADrawer() {
    body("#+begin_src\n").assertRefused(failure(Reason.UNBALANCED_DELIMITER, 13));
    body(":LOG:\n").assertRefused(failure(Reason.UNBALANCED_DELIMITER, 13));

    // The new opening takes the end of the block that follows it.
    Change block = new Change("* a\nx\n#+begin_src\n#+end_src\n");
    block
        .replace("x\n", "#+begin_src\n")
        .regionOf(0)
        .delta(new Modified(0, block.entry(0)))
        .assertRefused(failure(Reason.UNBALANCED_DELIMITER, 0));
  }

  @Test
  void g8RefusesAnUndeclaredBlockOrKeywordLine() {
    body("#+begin_src\n#+end_src\n").assertRefused(failure(Reason.UNDECLARED_BLOCK, 13));
    body("#+TODO: A | B\n").assertRefused(failure(Reason.UNDECLARED_KEYWORD_LINE, 13));
    Change declared = body("#+TODO: A | B\n");
    declared.changes.clear();
    declared
        .delta(new Modified(1, declared.entry(1).withBody(outline("* b\n#+TODO: A | B\n").body())))
        .assertPasses();
  }

  @Test
  void g8LooksBeforeTheFirstHeadlineToo() {
    Change change = new Change("t\n");
    change
        .replace("t\n", ":END:\n#+K: v\n#+begin_src\n#+end_src\n")
        .region(new Region(new Span(0, 2), Place.ZEROTH_SECTION, Region.Extent.LINES))
        .zeroth("t\n")
        .assertRefused(
            failure(Reason.UNDECLARED_BLOCK, 0),
            failure(Reason.UNDECLARED_KEYWORD_LINE, 0),
            failure(Reason.UNBALANCED_DELIMITER, 0));
  }

  private static Change titleAs(String title) {
    Change change = title();
    change.edits.clear();
    change.changes.clear();
    return change
        .edit(new TextEdit(15, 16, title))
        .delta(new Modified(1, change.entry(1).withTitle(title)));
  }

  /** G4 refuses these as well, since the headline is not the declared one. */
  @Test
  void g8RefusesATitleThatIsMoreThanATitle() {
    for (String title : List.of("TODO z", "[#A] z", "z :x:", "COMMENT z")) {
      titleAs(title)
          .assertRefused(
              failure(Reason.HEADLINE_DIFFERS, 13), failure(Reason.TITLE_READ_AS_STRUCTURE, 13));
    }
    titleAs("z\ny")
        .assertRefused(
            failure(Reason.HEADLINE_DIFFERS, 13),
            failure(Reason.NEWLINE_IN_FIELD, 15),
            failure(Reason.TITLE_OF_SEVERAL_LINES, 13));
    titleAs("z: [1/2] *y*").assertPasses();
  }

  @Test
  void descriptionsHaveNoContent() {
    ByContent reference = new ByContent(List.of("secret"), 0, "0");
    assertFalse(new Located(0, reference, Extent.ENTRY).toString().contains("secret"));
    assertFalse(new ById("secret").toString().contains("secret"));
    assertFalse(title().input().toString().contains("aaaa"));
  }
}
