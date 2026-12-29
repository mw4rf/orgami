package orgami.engine.operations;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.Applied;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.StructureDigest.EntryDigest;
import orgami.store.Gate;
import orgami.store.GateFailure;
import orgami.store.GateInput;
import orgami.store.GateTarget;
import orgami.store.GateVerdict;

/** Runs operations as the application will: situation, plan, gate, new text. */
final class Harness {
  private static final Gate GATE = new Gate(4L << 20);
  private static final Path FILE = Path.of("case.org");

  private Harness() {}

  /** What became of a text. */
  sealed interface Result {
    /** The gate let the change through. */
    record Written(SourceText after, EditPlan plan) implements Result {}

    /** The operation proposes nothing. */
    record Unwritten(Outcome outcome) implements Result {}

    /** The operation is wrong. */
    record Stopped(List<GateFailure> failures) implements Result {}
  }

  static OrgFile file(Preferences preferences, String text) {
    return file(preferences, FILE, text);
  }

  static OrgFile file(Preferences preferences, Path path, String text) {
    return new SettingsReader(preferences).read(path, SourceText.of(text));
  }

  /**
   * @param entry the target, or -1 for the file
   */
  static Result run(
      Operation operation, OrgFile file, int entry, Preferences preferences, LocalDateTime now) {
    OptionalInt target = entry < 0 ? OptionalInt.empty() : OptionalInt.of(entry);
    Outcome outcome = operation.plan(new Situation(file, target, preferences, now));
    return outcome instanceof Outcome.Planned(EditPlan plan)
        ? pass(plan, file, entry, operation.reach())
        : new Result.Unwritten(outcome);
  }

  private static Result pass(EditPlan plan, OrgFile file, int entry, Operation.Reach reach) {
    Document document = file.document();
    GateTarget target =
        switch (reach) {
          case WHOLE_FILE -> new GateTarget.WholeFile();
          case ENTRY -> located(document, entry, GateTarget.Extent.ENTRY);
          case SUBTREE -> located(document, entry, GateTarget.Extent.SUBTREE);
        };
    Optional<SourceText> applied = apply(plan, document.source());
    if (applied.isEmpty()) {
      throw new AssertionError("the edits do not fit: " + plan.defectIn(document.source()));
    }
    GateVerdict verdict =
        GATE.check(new GateInput(document, file.settings().syntax(), plan, applied.get(), target));
    return switch (verdict) {
      case GateVerdict.Passed(Document after, byte[] _) -> new Result.Written(after.source(), plan);
      case GateVerdict.Refused(List<GateFailure> failures) -> new Result.Stopped(failures);
    };
  }

  private static Optional<SourceText> apply(EditPlan plan, SourceText source) {
    return plan.defectIn(source).isPresent()
        ? Optional.empty()
        : Optional.of(plan.apply(source)).map(Applied::text);
  }

  private static GateTarget located(Document document, int entry, GateTarget.Extent extent) {
    return new GateTarget.Located(entry, reference(document, entry), extent);
  }

  /**
   * Returns whether another entry has the same reference, as under two parents of one title: no
   * change of such an entry is written (plan/SAFETY.md §5).
   */
  static boolean isAmbiguous(Document document, int entry) {
    GateTarget.Reference reference = reference(document, entry);
    for (int other = 0; other < document.allEntries().size(); other++) {
      if (other != entry && reference(document, other).equals(reference)) {
        return true;
      }
    }
    return false;
  }

  /** The entry as someone would have captured it before: its path, its place, its text. */
  private static GateTarget.Reference reference(Document document, int entry) {
    List<EntryDigest> entries = StructureDigest.of(document).entries();
    List<String> path = new ArrayList<>();
    int level = Integer.MAX_VALUE;
    for (int i = entry; i >= 0; i--) {
      if (entries.get(i).level() < level) {
        level = entries.get(i).level();
        path.addFirst(entries.get(i).title());
      }
    }
    int ordinal = 0;
    int parent = parent(entries, entry);
    for (int i = entry - 1; i > parent; i--) {
      if (parent(entries, i) == parent && entries.get(i).title().equals(path.getLast())) {
        ordinal++;
      }
    }
    return new GateTarget.Reference.ByContent(path, ordinal, entries.get(entry).body().textHash());
  }

  private static int parent(List<EntryDigest> entries, int entry) {
    int above = entry - 1;
    while (above >= 0 && entries.get(above).level() >= entries.get(entry).level()) {
      above--;
    }
    return above;
  }

  /**
   * Returns whether the text that no region covers is in the new text, in its place. The gate says
   * so too; this does not use its code.
   */
  static boolean keepsTheRest(SourceText before, SourceText after, EditPlan plan) {
    boolean[] free = new boolean[before.length()];
    for (Region region : plan.regions()) {
      java.util.Arrays.fill(free, region.span().start(), region.span().end(), true);
    }
    for (int at = 0; at < free.length; at++) {
      int moved = at;
      for (TextEdit edit : plan.edits()) {
        moved += edit.end() <= at ? edit.growth() : 0;
      }
      if (!free[at] && (moved >= after.length() || after.charAt(moved) != before.charAt(at))) {
        return false;
      }
    }
    return true;
  }
}
