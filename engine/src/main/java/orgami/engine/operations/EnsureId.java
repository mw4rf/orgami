package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.ZerothSection;

/**
 * Gives an identifier to an entry or a file that has none (plan/FIDELITY.md, F10), as {@code
 * org-id-get-create} does. One that has one keeps it.
 *
 * <p>A line {@code :ID: nil} is no identifier here but one for {@code EntryRef.capture}: use {@code
 * EntryRef.captureByContent}.
 *
 * @param id a new identifier, in the letter case in which it is to be written. The caller makes it
 *     and checks that no other file of the workspace has it; this operation checks its file.
 */
public record EnsureId(PropertyHolder holder, String id) implements Operation {
  public EnsureId {
    Objects.requireNonNull(holder);
    Objects.requireNonNull(id);
  }

  @Override
  public String name() {
    return "ensure-id";
  }

  @Override
  public Reach reach() {
    return holder.reach();
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    Optional<PropertyDrawer> existing =
        holder == PropertyHolder.ENTRY
            ? document.allEntries().get(situation.target()).propertyDrawer()
            : document.zerothSection().flatMap(ZerothSection::propertyDrawer);
    if (Identifiers.hasOne(document, existing)) {
      return new Outcome.NoChange();
    }
    PlanBuilder plan = new PlanBuilder(document);
    if (!Identifiers.isValid(id)) {
      plan.refuse(Refusal.INVALID_ID, holder.offset(situation));
    }
    if (Identifiers.in(situation.file()).contains(id)) {
      plan.refuse(Refusal.ID_ALREADY_USED, holder.offset(situation));
    }
    var drawer = holder.drawer(plan, situation);
    drawer.set(Identifiers.KEY, id);
    drawer.write();
    return plan.build();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "EnsureId[holder=" + holder + "]";
  }
}
