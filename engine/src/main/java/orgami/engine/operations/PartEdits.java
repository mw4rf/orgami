package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.Scope;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Collects changes inside lines of a {@link Part} that leave its structure as it is. {@link
 * PlanBuilder} takes those of an entry; for the text before the first headline, whose lines it
 * cannot edit, the plan is made here.
 */
final class PartEdits {
  private record Change(Span place, String text) {}

  private final Part part;
  private final List<Change> changes = new ArrayList<>();

  PartEdits(Part part) {
    this.part = part;
  }

  /** Gives a part of a line another content. The places do not overlap. */
  void replace(Span place, String text) {
    if (!part.source().text(place).equals(text)) {
      changes.add(new Change(place, text));
    }
  }

  void addTo(PlanBuilder plan) {
    changes.forEach(
        change -> plan.withinLine(part.entry().orElseThrow(), change.place(), change.text()));
  }

  /** Adds the changes before the first headline to what is planned after it, if anything is. */
  Outcome addTo(Outcome entries) {
    if (changes.isEmpty() || entries instanceof Outcome.Refused) {
      return entries;
    }
    SourceText source = part.source();
    if (FinalNewline.between(source.text(), "\n") == FinalNewline.ADDED
        && source.charAt(source.length() - 1) == '\r') {
      return new Outcome.Refused(Refusal.CARRIAGE_RETURN, source.length() - 1);
    }
    List<TextEdit> edits = new ArrayList<>();
    List<Region> regions = new ArrayList<>();
    for (Change change :
        changes.stream()
            .sorted(Comparator.comparingInt((Change one) -> one.place().start()))
            .toList()) {
      edits.add(TextEdit.replace(change.place(), change.text()));
      regions.add(
          new Region(change.place(), Scope.Place.ZEROTH_SECTION, Region.Extent.WITHIN_LINE));
    }
    StructuralDelta after =
        entries instanceof Outcome.Planned(EditPlan plan)
            ? plan.expectedDelta()
            : endOfFile(source, edits, regions);
    if (entries instanceof Outcome.Planned(EditPlan plan)) {
      edits.addAll(plan.edits());
      regions.addAll(plan.regions());
    }
    return new Outcome.Planned(
        new EditPlan(
            edits,
            regions,
            new StructuralDelta(
                Optional.of(DocumentOutline.of(part.document()).zerothSection()),
                after.entries(),
                after.finalNewline())));
  }

  /** Adds the missing final newline, as {@link PlanBuilder} does. */
  private static StructuralDelta endOfFile(
      SourceText source, List<TextEdit> edits, List<Region> regions) {
    boolean missing = FinalNewline.between(source.text(), "\n") == FinalNewline.ADDED;
    if (missing) {
      boolean carriageReturn = source.lineEndings().style() == LineEndings.Style.CRLF;
      edits.add(TextEdit.insert(source.length(), carriageReturn ? "\r\n" : "\n"));
      regions.add(Region.endOfFile(source.length()));
    }
    return StructuralDelta.of(missing ? FinalNewline.ADDED : FinalNewline.KEPT);
  }
}
