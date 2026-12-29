package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.StructureDigest;
import orgami.store.GateTarget.Extent;
import orgami.store.GateTarget.Located;
import orgami.store.GateTarget.Reference.ByContent;

/** Builds what the gate looks at, one part at a time, so that a test can make one of them wrong. */
final class Change {
  static final long LIMIT = 1 << 20;

  final Document before;
  final List<TextEdit> edits = new ArrayList<>();
  final List<Region> regions = new ArrayList<>();
  final List<EntryChange> changes = new ArrayList<>();
  Optional<BodyOutline> zeroth = Optional.empty();
  FinalNewline finalNewline = FinalNewline.KEPT;
  GateTarget target = new GateTarget.WholeFile();
  SyntaxSettings settings = SyntaxSettings.DEFAULTS;
  UnaryOperator<String> damage = UnaryOperator.identity();
  long limit = LIMIT;

  Change(String before) {
    this.before = parse(before);
  }

  static Document parse(String text) {
    return OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS);
  }

  static DocumentOutline outline(String text) {
    return DocumentOutline.of(parse(text));
  }

  /** The outline of an entry before the change. */
  EntryOutline entry(int index) {
    return DocumentOutline.of(before).entries().get(index);
  }

  /** The only place of a string in the old text. */
  Span find(String text) {
    int at = before.text().indexOf(text);
    assertTrue(at >= 0 && before.text().indexOf(text, at + 1) < 0, "not found once");
    return new Span(at, at + text.length());
  }

  Change edit(TextEdit edit) {
    edits.add(edit);
    return this;
  }

  Change replace(String old, String now) {
    return edit(TextEdit.replace(find(old), now));
  }

  Change insertBefore(String place, String text) {
    return edit(TextEdit.insert(find(place).start(), text));
  }

  Change region(Region region) {
    regions.add(region);
    return this;
  }

  /** The whole own text of an entry. */
  Change regionOf(int entry) {
    return region(Region.lines(entry, before.allEntries().get(entry).ownSpan()));
  }

  Change delta(EntryChange... all) {
    changes.addAll(Arrays.asList(all));
    return this;
  }

  Change zeroth(String outline) {
    zeroth = Optional.of(outline(outline).zerothSection());
    return this;
  }

  Change newline(FinalNewline newline) {
    finalNewline = newline;
    return this;
  }

  Change target(int entry, Extent extent) {
    target = byContent(before, entry, extent);
    return this;
  }

  Change target(GateTarget located) {
    target = located;
    return this;
  }

  /** Changes the new text behind the back of the plan. */
  Change damage(String old, String now) {
    damage =
        text -> {
          assertTrue(text.contains(old), "nothing to damage");
          return text.replace(old, now);
        };
    return this;
  }

  EditPlan plan() {
    return new EditPlan(edits, regions, new StructuralDelta(zeroth, changes, finalNewline));
  }

  GateInput input() {
    EditPlan plan = plan();
    String after =
        plan.defectIn(before.source()).isPresent()
            ? before.text()
            : plan.apply(before.source()).text().text();
    return new GateInput(before, settings, plan, SourceText.of(damage.apply(after)), target);
  }

  GateVerdict check() {
    return new Gate(limit).check(input());
  }

  void assertPasses() {
    assertEquals(List.of(), failures(check()));
  }

  /** Checks that this and nothing else is wrong. */
  void assertRefused(GateFailure... expected) {
    assertEquals(List.of(expected), failures(check()));
  }

  static List<GateFailure> failures(GateVerdict verdict) {
    return switch (verdict) {
      case GateVerdict.Passed _ -> List.of();
      case GateVerdict.Refused(List<GateFailure> failures) -> failures;
    };
  }

  static GateFailure failure(GateFailure.Reason reason, int offset) {
    return new GateFailure(reason, offset);
  }

  /** A reference of the second form, as it is captured. Written apart from the gate. */
  static Located byContent(Document document, int entry, Extent extent) {
    List<EntryOutline> all = DocumentOutline.of(document).entries();
    List<String> path = new ArrayList<>();
    for (int one = entry; one >= 0; one = parent(all, one)) {
      path.addFirst(all.get(one).title());
    }
    int ordinal = 0;
    for (int one = 0; one < entry; one++) {
      boolean sibling = parent(all, one) == parent(all, entry);
      ordinal += sibling && all.get(one).title().equals(all.get(entry).title()) ? 1 : 0;
    }
    String hash = StructureDigest.of(document).entries().get(entry).body().textHash();
    return new Located(entry, new ByContent(path, ordinal, hash), extent);
  }

  /** The last entry before this one that is less deep, or -1. */
  private static int parent(List<EntryOutline> all, int entry) {
    int parent = -1;
    for (int one = 0; one < entry; one++) {
      parent = all.get(one).level() < all.get(entry).level() ? one : parent;
    }
    return parent;
  }
}
