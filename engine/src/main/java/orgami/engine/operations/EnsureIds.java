package orgami.engine.operations;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Gives an identifier to every entry of a file that has none, in text order: {@code ids.ensure =
 * "file"} (DEC-028). It does what a {@code before-save-hook} that calls {@code org-id-get-create}
 * on all entries does (oracle {@code id-everywhere*}): archived, commented and empty entries get
 * one too, the text before the first headline does not.
 *
 * <p>It is a change of its own, after the one that the user asked for (plan/SAFETY.md §10). The
 * entry of the situation is ignored.
 *
 * @param ids new identifiers, as {@link EnsureId} wants them; at least {@link #missing}, and those
 *     that are left over are not used
 */
public record EnsureIds(List<String> ids) implements Operation {
  public EnsureIds {
    ids = List.copyOf(ids);
  }

  /** Returns how many entries of a file have no identifier. */
  public static int missing(OrgFile file) {
    return missing(file.document());
  }

  /** Returns the same for a file as the store has read it. */
  public static int missing(Document document) {
    return (int)
        document.allEntries().stream()
            .filter(entry -> !Identifiers.hasOne(document, entry.propertyDrawer()))
            .count();
  }

  @Override
  public String name() {
    return "ensure-ids";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    return plan(situation, _ -> true, ids);
  }

  /**
   * Does it for some entries only.
   *
   * @param wanted says it of a place in {@code Document.allEntries}
   */
  static Outcome plan(Situation situation, IntPredicate wanted, List<String> ids) {
    Document document = situation.file().document();
    PlanBuilder plan = new PlanBuilder(document);
    Set<String> used = new HashSet<>(Identifiers.in(situation.file()));
    Iterator<String> next = ids.iterator();
    List<Entry> entries = document.allEntries();
    for (int i = 0; i < entries.size() && !plan.isRefused(); i++) {
      if (!wanted.test(i) || Identifiers.hasOne(document, entries.get(i).propertyDrawer())) {
        continue;
      }
      int offset = entries.get(i).span().start();
      if (!next.hasNext()) {
        plan.refuse(Refusal.NOT_ENOUGH_IDS, offset);
        break;
      }
      String id = next.next();
      if (!Identifiers.isValid(id)) {
        plan.refuse(Refusal.INVALID_ID, offset);
      } else if (!used.add(id)) {
        plan.refuse(Refusal.ID_ALREADY_USED, offset);
      }
      PropertyDrawer drawer = PropertyHolder.entryDrawer(plan, situation, i);
      drawer.set(Identifiers.KEY, id);
      drawer.write();
    }
    return plan.build();
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "EnsureIds[ids=" + ids.size() + "]";
  }
}
