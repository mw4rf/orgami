package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.LogMode;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Removes the scheduled date or the deadline of an entry (plan/FIDELITY.md, F05 and F06), as {@code
 * org-schedule} and {@code org-deadline} do with a prefix argument: every item of that kind on the
 * planning line, the line itself if nothing is left on it, and a record if changes are recorded.
 *
 * <p>Emacs also deletes the items of that kind in the body. This does not (plan/FIDELITY.md, "Where
 * orgami does not follow Emacs").
 *
 * @param which {@code SCHEDULED} or {@code DEADLINE}
 * @param note for a record that wants one
 */
public record RemoveDate(PlanningKeyword which, NoteInput note) implements Operation {
  /**
   * @throws IllegalArgumentException if {@code which} is {@code CLOSED}
   */
  public RemoveDate {
    DateRecord.requireDate(which);
    Objects.requireNonNull(note);
  }

  @Override
  public String name() {
    return "remove-planning-date";
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    FormatPreferences format = situation.preferences().format();
    Stamps stamps = new Stamps(format);
    Metadata metadata = Metadata.forDates(plan, target, format.adaptIndentation());
    Optional<String> old = metadata.stamp(which);
    if (metadata.items().stream().anyMatch(item -> item.keyword() == which)) {
      metadata.removeDates(which);
    }
    LogMode mode =
        old.isPresent() ? DateRecord.mode(DateRecord.rules(situation), which) : LogMode.NONE;
    if (mode != LogMode.NONE && !stamps.canWriteDayNames()) {
      plan.refuse(
          Refusal.DAY_NAMES_MISSING, plan.document().allEntries().get(target).span().start());
    }
    String heading =
        old.map(text -> DateRecord.removed(which, text, stamps.inactive(situation.now())))
            .orElse("");
    return DateRecord.finish(situation, plan, metadata, which, mode, heading, note);
  }
}
