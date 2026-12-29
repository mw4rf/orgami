package orgami.engine.operations;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.tree.Document;

/**
 * Archives an entry in its own file (plan/FIDELITY.md, F14), as {@code org-archive-subtree} does
 * when the location names that file: one change, where the entry is added at one place and removed
 * from the other. {@link Archiving} says when it is the right one; it refuses if the location names
 * another file.
 *
 * @param home the home directory of the user
 */
public record ArchiveInFile(Path home, ArchiveRules rules) implements Operation {
  public ArchiveInFile {
    Objects.requireNonNull(home);
    Objects.requireNonNull(rules);
  }

  @Override
  public String name() {
    return "archive-in-file";
  }

  @Override
  public Reach reach() {
    return Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    return plan(situation, _ -> {});
  }

  /**
   * @param shifted receives where the entries that do not move then are
   */
  Outcome plan(Situation situation, Consumer<EntryShift> shifted) {
    OrgFile file = situation.file();
    Document document = file.document();
    int target = situation.target();
    int offset = document.allEntries().get(target).span().start();
    Optional<ArchiveLocation> location = ArchiveLocation.of(file, target, home);
    if (location.isEmpty()) {
      return new Outcome.Refused(Refusal.ARCHIVE_LOCATION_INVALID, offset);
    }
    if (!location.get().isIn(file.path())) {
      return new Outcome.Refused(Refusal.ARCHIVE_ELSEWHERE, offset);
    }
    ArchivedEntry entry = ArchivedEntry.of(file, target, home);
    if (location.get().dateTree() && entry.closedIsUnusual()) {
      return new Outcome.Refused(Refusal.UNUSUAL_PLANNING_LINE, offset);
    }
    SyntaxSettings syntax = file.settings().syntax();
    PlanBuilder plan = new PlanBuilder(document);
    ArchivePlace place =
        ArchivePlace.find(
            plan,
            syntax,
            situation.preferences().format(),
            location.get(),
            entry.closed().orElse(situation.now().toLocalDate()),
            List.of(),
            rules.reversed());
    if (plan.isRefused()) {
      return plan.build();
    }
    Optional<ArchivedEntry.Written> written =
        entry.written(
            plan,
            offset,
            place.level(),
            syntax,
            true,
            rules,
            situation.preferences(),
            situation.now());
    if (written.isEmpty()) {
      return plan.build();
    }
    place.add(written.get());
    PlanSequence steps = new PlanSequence(situation);
    steps.add(plan.build(), offset);
    if (steps.isRefused()) {
      return steps.build();
    }
    int moved = place.position() <= target ? target + place.added(written.get()) : target;
    int size = OutlinePaths.subtreeEnd(document.allEntries(), target) - target;
    if (OutlinePaths.subtreeEnd(steps.document().allEntries(), moved) != moved + size) {
      // The copy is in the entry itself, and would go away with it.
      return new Outcome.Refused(Refusal.ARCHIVE_INSIDE_ENTRY, offset);
    }
    RemoveArchived.remove(steps, moved);
    shifted.accept(
        new EntryShift(target, target + size, place.position(), place.added(written.get())));
    return steps.build();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "ArchiveInFile[]";
  }
}
