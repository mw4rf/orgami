package orgami.engine.operations;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.preferences.LogMode;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.tree.Document;

/**
 * The first half of a move to another file (plan/FIDELITY.md, F12): adds the subtree there. The
 * second half is {@link RefileRemove}, with the same text; they are submitted as a pair, in this
 * order, so that a failure between them leaves the text twice and never loses it.
 *
 * <p>The entry of the situation is the new parent; without one the subtree goes to the first level,
 * also in a file that is being created. An archive file is refused by the store (DEC-029).
 *
 * @param moved captured from the file that it leaves
 * @param underEntry whether the situation has the new parent
 * @param log what is recorded in the entry, unless a {@code #+STARTUP:} line of the file that it
 *     goes to says it
 * @param note for a record that wants one
 */
public record RefileAdd(
    MovedSubtree moved, boolean underEntry, RefilePlace place, LogMode log, NoteInput note)
    implements Operation {
  public RefileAdd {
    Objects.requireNonNull(moved);
    Objects.requireNonNull(place);
    Objects.requireNonNull(log);
    Objects.requireNonNull(note);
  }

  @Override
  public String name() {
    return "refile-add";
  }

  @Override
  public Reach reach() {
    return underEntry ? Reach.ENTRY : Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    Optional<Integer> parent = underEntry ? Optional.of(situation.target()) : Optional.empty();
    if (moved.hasCarriageReturn()) {
      return new Outcome.Refused(
          Refusal.CARRIAGE_RETURN,
          parent.map(entry -> document.allEntries().get(entry).span().start()).orElse(0));
    }
    int position = RefilePosition.of(document, parent, place, -1);
    return switch (new RefileText(situation, parent, log, note).of(moved)) {
      case RefileText.Result.Obstacle(Outcome outcome) -> outcome;
      case RefileText.Result.Text(List<String> lines, List<EntryOutline> outlines) -> {
        PlanBuilder plan = new PlanBuilder(document);
        plan.addEntries(position, lines, outlines);
        yield plan.build();
      }
    };
  }
}
