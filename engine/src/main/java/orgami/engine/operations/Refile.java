package orgami.engine.operations;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import orgami.engine.preferences.LogMode;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.store.EntryRef;

/**
 * Moves an entry, with those it contains, under another one of the same file or to its first level
 * (plan/FIDELITY.md, F12), as {@code org-refile} does. For another file, see {@link RefileAdd}.
 *
 * <p>An entry that already is in the place stays there; its level and its tags are still made right
 * (oracle {@code refile-to-own-parent-skipped-level}).
 *
 * @param heading the new parent, captured when the user chose it; empty for the first level
 * @param log what is recorded in the entry, unless a {@code #+STARTUP:} line of the file says it
 * @param note for a record that wants one
 */
public record Refile(Optional<EntryRef> heading, RefilePlace place, LogMode log, NoteInput note)
    implements Operation {
  public Refile {
    Objects.requireNonNull(heading);
    Objects.requireNonNull(place);
    Objects.requireNonNull(log);
    Objects.requireNonNull(note);
  }

  @Override
  public String name() {
    return "refile-entry";
  }

  @Override
  public Reach reach() {
    return Reach.SUBTREE;
  }

  @Override
  public Outcome plan(Situation situation) {
    return plan(situation, _ -> {});
  }

  /**
   * @param moved receives where the entries that do not move then are
   */
  Outcome plan(Situation situation, Consumer<EntryShift> moved) {
    int target = situation.target();
    Document document = situation.file().document();
    List<Entry> entries = document.allEntries();
    int start = entries.get(target).span().start();
    Optional<Integer> parent = Optional.empty();
    if (heading.isPresent()) {
      if (!(heading.get().resolve(document) instanceof EntryRef.Resolution.Found(int found))) {
        return new Outcome.Refused(Refusal.DESTINATION_NOT_FOUND, start);
      }
      if (target <= found && found < OutlinePaths.subtreeEnd(entries, target)) {
        // Oracle refile-into-itself.
        return new Outcome.Refused(Refusal.DESTINATION_INSIDE_ENTRY, start);
      }
      parent = Optional.of(found);
    }
    MovedSubtree text = MovedSubtree.of(situation.file(), target);
    int position = RefilePosition.of(document, parent, place, target);
    int end = OutlinePaths.subtreeEnd(entries, target);
    moved.accept(new EntryShift(target, end, position, end - target));
    return switch (new RefileText(situation, parent, log, note).of(text)) {
      case RefileText.Result.Obstacle(Outcome outcome) -> outcome;
      case RefileText.Result.Text(List<String> lines, List<EntryOutline> outlines) ->
          new SubtreePlan(document, target).move(position, text, lines, outlines);
    };
  }
}
