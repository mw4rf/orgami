package orgami.engine.operations;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.tree.Document;

/** Changes of one file that are planned one after the other and written as one. */
final class PlanSequence {
  private final Document first;
  private Situation situation;
  private Optional<EditPlan> plan = Optional.empty();
  private Optional<Outcome.Refused> refusal = Optional.empty();

  PlanSequence(Situation situation) {
    this.first = situation.file().document();
    this.situation = situation;
  }

  /** Returns the file as the changes so far leave it, with an entry of it. */
  Situation at(int entry) {
    return new Situation(
        situation.file(), OptionalInt.of(entry), situation.preferences(), situation.now());
  }

  /** Returns the file as the changes so far leave it. */
  Situation whole() {
    return situation;
  }

  Document document() {
    return situation.file().document();
  }

  boolean isRefused() {
    return refusal.isPresent();
  }

  /**
   * Adds a change, planned for the file as the others leave it. If it is not possible, neither is
   * the whole.
   *
   * @param offset where to say so, in the text before all of them
   */
  void add(Outcome outcome, int offset) {
    if (isRefused()) {
      return;
    }
    switch (outcome) {
      case Outcome.Planned(EditPlan next) -> {
        plan = Optional.of(plan.map(before -> before.then(first, next)).orElse(next));
        OrgFile file = situation.file();
        Document after =
            OrgParser.parse(next.apply(file.document().source()).text(), file.settings().syntax());
        situation =
            new Situation(
                new OrgFile(file.path(), after, file.settings()),
                OptionalInt.empty(),
                situation.preferences(),
                situation.now());
      }
      case Outcome.Refused refused ->
          refusal = Optional.of(new Outcome.Refused(refused.reason(), offset));
      case Outcome.NoChange _, Outcome.NeedsInput _ -> {}
    }
  }

  Outcome build() {
    if (refusal.isPresent()) {
      return refusal.get();
    }
    if (plan.isEmpty() || document().source().equals(first.source())) {
      return new Outcome.NoChange();
    }
    return new Outcome.Planned(withoutUndone(plan.get()));
  }

  /**
   * One change may give an entry back the text that another one took from it, as a cookie that is
   * counted twice: the whole does not change that entry, and must not say so.
   */
  private EditPlan withoutUndone(EditPlan whole) {
    StructuralDelta delta = whole.expectedDelta();
    OwnSpans old = OwnSpans.of(first);
    OwnSpans now = OwnSpans.of(document());
    List<StructuralDelta.Slot> slots = delta.slots(old.entryCount());
    Set<Integer> same = new HashSet<>();
    for (int place = 0; place < Math.min(slots.size(), now.entryCount()); place++) {
      OptionalInt origin = slots.get(place).origin();
      if (origin.isPresent()
          && first
              .source()
              .text(old.entry(origin.getAsInt()))
              .equals(document().source().text(now.entry(place)))) {
        same.add(origin.getAsInt());
      }
    }
    return new EditPlan(
        whole.edits(),
        whole.regions(),
        new StructuralDelta(
            delta.zerothSection(),
            delta.entries().stream()
                .filter(change ->
                    !(change instanceof EntryChange.Modified(int entry, _) && same.contains(entry)))
                .toList(),
            delta.finalNewline()));
  }
}
