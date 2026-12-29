package orgami.store;

import static orgami.store.GateFailure.Reason.IDENTIFIER_CHANGED;
import static orgami.store.GateFailure.Reason.OTHER_ENTRY_AFFECTED;
import static orgami.store.GateFailure.Reason.REFERENCE_DIFFERS;
import static orgami.store.GateFailure.Reason.TARGET_NOT_AFFECTED;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.EntryChange.Removed;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.StructuralDelta.Slot;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.StructureDigest;
import orgami.store.GateTarget.Extent;
import orgami.store.GateTarget.Located;
import orgami.store.GateTarget.Reference.ByContent;
import orgami.store.GateTarget.Reference.ById;

/**
 * Check G7: the entry that changes is the one that was located.
 *
 * <p>After the change, the path and the hash of the entry may be others, so they are compared in
 * the old text; what the new text has at the place of the entry is then the matter of G3 and G4.
 */
final class GateIdentity {
  private static final String ID = "ID";

  private final OwnSpans parts;
  private final List<EntryOutline> entries;
  private final StructureDigest digest;
  private final StructuralDelta delta;
  private final Located target;
  private final int at;

  private GateIdentity(
      Document before, DocumentOutline outline, StructuralDelta delta, Located target) {
    this.parts = OwnSpans.of(before);
    this.entries = outline.entries();
    this.digest = StructureDigest.of(before);
    this.delta = delta;
    this.target = target;
    this.at = target.entry();
  }

  /**
   * @param aligned the entries of the new text where the delta has them; nothing if their number is
   *     not the declared one, which G4 refuses
   */
  static List<GateFailure> check(
      Document before,
      DocumentOutline oldOutline,
      DocumentOutline newOutline,
      Optional<List<Slot>> aligned,
      StructuralDelta delta,
      GateTarget target) {
    return switch (target) {
      case GateTarget.WholeFile() -> List.of();
      case Located located ->
          located.entry() < oldOutline.entries().size()
              ? new GateIdentity(before, oldOutline, delta, located)
                  .failures(newOutline.entries(), aligned)
              : List.of(new GateFailure(REFERENCE_DIFFERS, before.source().length()));
    };
  }

  private List<GateFailure> failures(List<EntryOutline> now, Optional<List<Slot>> aligned) {
    List<GateFailure> failures = new ArrayList<>();
    List<Integer> designated =
        IntStream.range(0, entries.size()).filter(this::isDesignated).boxed().toList();
    if (!designated.equals(List.of(at))) {
      failures.add(failure(REFERENCE_DIFFERS));
    }
    checkAffected(failures);
    if (target.reference() instanceof ById(String id) && aligned.isPresent()) {
      List<Integer> holders =
          IntStream.range(0, now.size()).filter(i -> hasId(now.get(i), id)).boxed().toList();
      if (!holdersAreRight(holders, aligned.get())) {
        failures.add(failure(IDENTIFIER_CHANGED));
      }
    }
    return failures;
  }

  private GateFailure failure(GateFailure.Reason reason) {
    return new GateFailure(reason, parts.entry(at).start());
  }

  private boolean isDesignated(int entry) {
    return switch (target.reference()) {
      case ById(String id) -> hasId(entries.get(entry), id);
      case ByContent(List<String> path, int ordinal, String textHash) ->
          digest.entries().get(entry).body().textHash().equals(textHash)
              && path(entry).equals(path)
              && ordinal(entry) == ordinal;
    };
  }

  private static boolean hasId(EntryOutline entry, String id) {
    return entry.body().properties().stream()
        .anyMatch(property -> property.key().equalsIgnoreCase(ID) && property.value().equals(id));
  }

  /** Returns the entry that contains another one, or -1. */
  private int parent(int entry) {
    int level = entries.get(entry).level();
    int parent = entry - 1;
    while (parent >= 0 && entries.get(parent).level() >= level) {
      parent--;
    }
    return parent;
  }

  private List<String> path(int entry) {
    LinkedList<String> titles = new LinkedList<>();
    for (int one = entry; one >= 0; one = parent(one)) {
      titles.addFirst(entries.get(one).title());
    }
    return titles;
  }

  private int ordinal(int entry) {
    int parent = parent(entry);
    String title = entries.get(entry).title();
    return (int)
        IntStream.range(parent + 1, entry)
            .filter(other -> entries.get(other).title().equals(title) && parent(other) == parent)
            .count();
  }

  /** Returns the entry after the last one that an entry contains. */
  private int subtreeEnd(int entry) {
    int end = entry + 1;
    while (end < entries.size() && entries.get(end).level() > entries.get(entry).level()) {
      end++;
    }
    return end;
  }

  private boolean isAncestor(int entry) {
    for (int one = parent(at); one >= 0; one = parent(one)) {
      if (one == entry) {
        return true;
      }
    }
    return false;
  }

  private boolean isTarget(int entry) {
    int end = target.extent() == Extent.SUBTREE ? subtreeEnd(at) : at + 1;
    return at <= entry && entry < end;
  }

  /**
   * The change must affect the target, or add entries to it. Besides the target it may modify the
   * ancestors, whose cookies count their children. Entries are added in the target or beside it,
   * except when it is removed: it moves then.
   */
  private void checkAffected(List<GateFailure> failures) {
    boolean moves = delta.entries().contains(new Removed(at));
    boolean affected = false;
    boolean other = delta.zerothSection().isPresent();
    for (EntryChange change : delta.entries()) {
      switch (change) {
        case Modified(int entry, EntryOutline _) -> {
          affected |= isTarget(entry);
          other |= !isTarget(entry) && !isAncestor(entry);
        }
        case Removed(int entry) -> {
          affected |= isTarget(entry);
          other |= !isTarget(entry);
        }
        case Added(int position, EntryOutline _) -> {
          affected = true;
          other |= !moves && (position < at || position > subtreeEnd(at));
        }
      }
    }
    if (!affected) {
      failures.add(failure(TARGET_NOT_AFFECTED));
    }
    if (other) {
      failures.add(failure(OTHER_ENTRY_AFFECTED));
    }
  }

  /** The target still has the identifier, alone. If it was removed, one entry at most has it. */
  private boolean holdersAreRight(List<Integer> holders, List<Slot> aligned) {
    for (int i = 0; i < aligned.size(); i++) {
      if (aligned.get(i).origin().orElse(-1) == at) {
        return holders.equals(List.of(i));
      }
    }
    return holders.size() <= 1;
  }
}
