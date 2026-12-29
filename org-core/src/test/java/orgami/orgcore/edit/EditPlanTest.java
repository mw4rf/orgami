package orgami.orgcore.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.EntryChange.Removed;
import orgami.orgcore.edit.Scope.EntryText;
import orgami.orgcore.edit.Scope.Place;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;

class EditPlanTest {
  private static final StructuralDelta NOTHING = StructuralDelta.of(FinalNewline.KEPT);

  @Test
  void refusesWhatIsNoEdit() {
    assertThrows(IllegalArgumentException.class, () -> new TextEdit(-1, 0, "x"));
    assertThrows(IllegalArgumentException.class, () -> new TextEdit(2, 1, "x"));
    assertThrows(IllegalArgumentException.class, () -> new TextEdit(1, 1, ""));
  }

  @Test
  void refusesEditsOutOfOrder() {
    assertThrows(
        IllegalArgumentException.class,
        () -> plan(new TextEdit(3, 4, "x"), new TextEdit(1, 2, "y")));
    assertThrows(
        IllegalArgumentException.class,
        () -> plan(new TextEdit(1, 4, "x"), new TextEdit(3, 5, "y")));
  }

  @Test
  void appliesEditsThatTouchInTheOrderOfTheList() {
    EditPlan plan = plan(new TextEdit(1, 3, "B"), TextEdit.insert(3, "x"), TextEdit.insert(3, "y"));

    assertEquals("aBxyd", plan.apply(SourceText.of("abcd")).text().text());
  }

  @Test
  void saysWhyEditsDoNotFit() {
    assertDefect(EditDefect.Kind.OUT_OF_BOUNDS, 4, "abc", new TextEdit(2, 4, ""));
    assertDefect(EditDefect.Kind.SPLITS_CHARACTER, 1, "\uD83D\uDE00", new TextEdit(0, 1, "x"));
    assertDefect(EditDefect.Kind.SPLITS_LINE_ENDING, 2, "a\r\n", TextEdit.insert(2, "x"));
    // Also where the \r is a character of the line.
    assertDefect(EditDefect.Kind.SPLITS_LINE_ENDING, 2, "a\r\nb\n", new TextEdit(0, 2, "x"));
    assertDefect(EditDefect.Kind.JOINS_LINE_ENDING, 2, "a\n", TextEdit.insert(1, "\r"));
    assertDefect(EditDefect.Kind.JOINS_LINE_ENDING, 1, "\rx\n", new TextEdit(1, 2, ""));
    assertDefect(EditDefect.Kind.JOINS_CHARACTER, 1, "\uD83Dx", TextEdit.insert(1, "\uDE00"));
  }

  @Test
  void replacesALineEndingWhole() {
    EditPlan plan = plan(new TextEdit(1, 3, "\r\nb\r\n"));

    assertEquals("a\r\nb\r\n", plan.apply(SourceText.of("a\r\n")).text().text());
  }

  @Test
  void mapsPositionsToBothSidesOfAChange() {
    PositionMap map =
        plan(new TextEdit(1, 3, "wxyz"), TextEdit.insert(5, "--"))
            .apply(SourceText.of("abcdef"))
            .positions();

    assertEquals(List.of(0, 1, 1, 5, 6, 7, 10), offsets(map::low));
    assertEquals(List.of(0, 1, 5, 5, 6, 9, 10), offsets(map::high));
    assertEquals(new Span(1, 5), map.hull(new Span(1, 3)));
  }

  private static List<Integer> offsets(IntUnaryOperator map) {
    return IntStream.rangeClosed(0, 6).map(map).boxed().toList();
  }

  /** Edits alone: the inverse leads back, and a composition does what the two plans do. */
  @Test
  void inverseAndCompositionHoldForAnyEdits() {
    int composed = 0;
    for (int seed = 0; seed < 20_000; seed++) {
      Random random = new Random(seed);
      Document before = parse(randomText(random, 12));
      EditPlan first = randomPlan(random, before.source().length());
      if (first.defectIn(before.source()).isPresent()) {
        continue;
      }
      SourceText middle = first.apply(before.source()).text();
      EditPlan second = randomPlan(random, middle.length());
      if (second.defectIn(middle).isPresent()) {
        continue;
      }
      SourceText last = second.apply(middle).text();
      EditPlan both = plan(List.of(), first).then(before, plan(List.of(), second));

      assertEquals(last, both.apply(before.source()).text(), "seed " + seed);
      Document after = parse(last.text());
      assertEquals(before.source(), both.inverse(before, after).apply(last).text(), "seed " + seed);
      composed++;
    }
    assertTrue(composed > 5_000, "compositions tried: " + composed);
  }

  @Test
  void inverseStatesTheWayBack() {
    Document before = parse("* a\nold\n* b\n");
    EditPlan plan =
        new EditPlan(
            List.of(new TextEdit(2, 3, "z"), TextEdit.insert(8, "* new\n")),
            List.of(Region.withinLine(0, new Span(2, 3)), Region.lines(0, new Span(8, 8))),
            StructuralDelta.of(
                FinalNewline.KEPT,
                new Modified(0, outline("* z\nold\n", 0)),
                new Added(1, outline("* new\n", 0))));
    Document after = parse(plan.apply(before.source()).text().text());

    EditPlan inverse = plan.inverse(before, after);

    assertEquals(List.of(new TextEdit(2, 3, "a"), new TextEdit(8, 14, "")), inverse.edits());
    assertEquals(
        List.of(Region.withinLine(0, new Span(2, 3)), Region.lines(1, new Span(8, 14))),
        inverse.regions());
    assertEquals(
        StructuralDelta.of(FinalNewline.KEPT, new Modified(0, outline("* a\n", 0)), new Removed(1)),
        inverse.expectedDelta());
    assertThrows(IllegalArgumentException.class, () -> plan.inverse(before, before));
  }

  @Test
  void inverseTakesTheAddedFinalNewlineAway() {
    for (String newline : List.of("\n", "\r\n")) {
      Document before = parse("* a" + newline + "b");
      int length = before.source().length();
      EditPlan plan =
          new EditPlan(
              List.of(TextEdit.insert(length, newline)),
              List.of(Region.endOfFile(length)),
              StructuralDelta.of(FinalNewline.ADDED));
      Document after = parse(plan.apply(before.source()).text().text());

      EditPlan inverse = plan.inverse(before, after);

      assertEquals(
          List.of(
              new Region(
                  new Span(length, length + newline.length()),
                  Place.END_OF_FILE,
                  Region.Extent.LINES)),
          inverse.regions());
      assertEquals(FinalNewline.REMOVED, inverse.expectedDelta().finalNewline());
      EditPlan nothing = plan.then(before, inverse);
      assertEquals(List.of(), nothing.edits());
      assertEquals(FinalNewline.ABSENT, nothing.expectedDelta().finalNewline());
    }
  }

  @Test
  void compositionKeepsTheRegionsOfTheFirstText() {
    Document before = parse("* a\n* b\n");
    EditPlan first =
        new EditPlan(
            List.of(TextEdit.insert(0, "top\n")),
            List.of(new Region(new Span(0, 0), Place.ZEROTH_SECTION, Region.Extent.LINES)),
            new StructuralDelta(
                Optional.of(DocumentOutline.of(parse("top\n")).zerothSection()),
                List.of(),
                FinalNewline.KEPT));
    EditPlan second =
        new EditPlan(
            List.of(new TextEdit(10, 11, "c")),
            List.of(Region.withinLine(1, new Span(10, 11))),
            StructuralDelta.of(FinalNewline.KEPT, new Modified(1, outline("* c\n", 0))));

    EditPlan both = first.then(before, second);

    assertEquals(List.of(TextEdit.insert(0, "top\n"), new TextEdit(6, 7, "c")), both.edits());
    assertEquals(
        List.of(first.regions().getFirst(), Region.withinLine(1, new Span(6, 7))), both.regions());
    assertEquals(
        new StructuralDelta(
            first.expectedDelta().zerothSection(),
            second.expectedDelta().entries(),
            FinalNewline.KEPT),
        both.expectedDelta());
  }

  @Test
  void coversARangeWithOneRegionForEachOwner() {
    OwnSpans owners = OwnSpans.of(parse("top\n* a\n** b\n"));

    assertEquals(
        List.of(
            new Region(new Span(2, 4), Place.ZEROTH_SECTION, Region.Extent.LINES),
            new Region(new Span(4, 8), new EntryText(0), Region.Extent.LINES),
            new Region(new Span(8, 10), new EntryText(1), Region.Extent.LINES)),
        Region.covering(owners, new Span(2, 10)));
    assertEquals(List.of(Region.lines(0, new Span(8, 8))), Region.covering(owners, new Span(8, 8)));
  }

  @Test
  void descriptionsHaveNoContent() {
    EditPlan plan =
        new EditPlan(
            List.of(TextEdit.insert(0, "secret")),
            List.of(),
            StructuralDelta.of(FinalNewline.KEPT, new Added(0, outline("* secret\n", 0))));

    assertFalse((plan + " " + plan.expectedDelta()).contains("secret"));
  }

  private static void assertDefect(EditDefect.Kind kind, int offset, String text, TextEdit edit) {
    EditPlan plan = plan(edit);
    assertEquals(Optional.of(new EditDefect(kind, 0, offset)), plan.defectIn(SourceText.of(text)));
    assertThrows(IllegalArgumentException.class, () -> plan.apply(SourceText.of(text)));
  }

  private static EditPlan plan(TextEdit... edits) {
    return new EditPlan(List.of(edits), List.of(), NOTHING);
  }

  private static EditPlan plan(List<Region> regions, EditPlan plan) {
    return new EditPlan(plan.edits(), regions, plan.expectedDelta());
  }

  private static EntryOutline outline(String text, int entry) {
    return DocumentOutline.of(parse(text)).entries().get(entry);
  }

  private static Document parse(String text) {
    return OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS);
  }

  /** Text without headline, so that a delta without entries is one that fits. */
  private static String randomText(Random random, int size) {
    String[] pieces = {"a", "b", "\n", "\r\n", "\r", "\uD83D\uDE00", "é"};
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(size); i > 0; i--) {
      text.append(pieces[random.nextInt(pieces.length)]);
    }
    return text.toString();
  }

  private static EditPlan randomPlan(Random random, int length) {
    List<TextEdit> edits = new ArrayList<>();
    int at = 0;
    for (int i = random.nextInt(4); i > 0 && at <= length; i--) {
      int start = at + random.nextInt(length - at + 1);
      int end = start + random.nextInt(Math.min(3, length - start) + 1);
      String replacement = randomText(random, 3);
      if (start < end || !replacement.isEmpty()) {
        edits.add(new TextEdit(start, end, replacement));
      }
      at = end;
    }
    return new EditPlan(edits, List.of(), NOTHING);
  }
}
