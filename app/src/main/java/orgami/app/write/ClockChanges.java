package orgami.app.write;

import java.util.List;
import java.util.Optional;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.operations.ArchiveInFile;
import orgami.engine.operations.ArchiveToSibling;
import orgami.engine.operations.ClockCancel;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.ClockOut;
import orgami.engine.operations.Operation;
import orgami.engine.operations.RemoveArchived;
import orgami.store.EntryRef;
import orgami.store.WriteResult;

/** The changes of the clocks of entries, and what a clock that runs forbids. */
public final class ClockChanges {
  /** The reason why an entry whose clock runs is not archived. */
  static final String RUNS = "operation.clock-runs";

  private ClockChanges() {}

  /**
   * Starts a clock on an entry. The state that the preferences give it may want a note.
   *
   * @param answer what becomes of the one that runs in the same file; without it there is none
   */
  public static Change in(SelectedEntry entry, ClockIn.Answer answer) {
    return new Change(entry, answers -> new ClockIn(answer, answers.note()));
  }

  /** Stops the clock of an entry now. */
  public static Change out(SelectedEntry entry) {
    return new Change(entry, answers -> new ClockOut(answers.note()));
  }

  /** Removes the line of the clock of an entry. */
  public static Change cancel(SelectedEntry entry) {
    return Change.of(entry, new ClockCancel());
  }

  /**
   * Returns an entry as the files have it now, or as it was if it is not found: its change is then
   * refused with the reason.
   *
   * @param settled the entry after what was typed for it, possibly read before the last change
   * @param shown the same as a list shows it, possibly read before what was typed
   */
  public static SelectedEntry now(
      WorkspaceIndex index, SelectedEntry settled, SelectedEntry shown) {
    return find(index, settled).or(() -> find(index, shown)).orElse(settled);
  }

  private static Optional<SelectedEntry> find(WorkspaceIndex index, SelectedEntry entry) {
    return index
        .file(entry.path())
        .map(known -> known.outline())
        .flatMap(file ->
            reference(entry).resolve(file.file().document())
                    instanceof EntryRef.Resolution.Found(int place)
                ? Optional.of(new SelectedEntry(file.entries().get(place)))
                : Optional.empty());
  }

  /** Returns what finds an entry again when its clock is started or stopped. */
  public static EntryRef reference(SelectedEntry entry) {
    return entry.reference(false);
  }

  /**
   * Returns why an operation is not for an entry: to archive it could mark it done and leave its
   * clock running, where Emacs stops it.
   */
  static Optional<WriteResult> obstacle(Operation operation, SelectedEntry entry) {
    boolean archives =
        operation instanceof ArchiveInFile
            || operation instanceof ArchiveToSibling
            || operation instanceof RemoveArchived;
    return archives && runsWithin(entry)
        ? Optional.of(new WriteResult.Refused(List.of(new orgami.store.Refusal.ByOperation(RUNS))))
        : Optional.empty();
  }

  /** Whether the clock of an entry, or of one that it contains, runs. */
  private static boolean runsWithin(SelectedEntry entry) {
    List<EntryInfo> all = FileOutline.of(entry.file()).entries();
    int first = entry.index();
    int level = entry.info().entry().level();
    for (int i = first; i < all.size(); i++) {
      if (i > first && all.get(i).entry().level() <= level) {
        break;
      }
      if (!RunningClocks.of(all.get(i), i).isEmpty()) {
        return true;
      }
    }
    return false;
  }
}
