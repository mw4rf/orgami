package orgami.app.write;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.function.Predicate;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.ArchiveInFile;
import orgami.engine.operations.ArchiveRules;
import orgami.engine.operations.Archiving;
import orgami.engine.operations.MovedSubtree;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Refile;
import orgami.engine.operations.RefileAdd;
import orgami.engine.operations.RefilePlace;
import orgami.engine.operations.RefileRemove;
import orgami.engine.preferences.LogMode;
import orgami.engine.write.OperationRequests;
import orgami.engine.write.OperationRequests.Pair;
import orgami.orgcore.tree.Entry;

/** The changes that put an entry elsewhere, with those it contains. */
public final class StructureChanges {
  private StructureChanges() {}

  /** What moves an entry: one change, or two that go together. */
  public sealed interface Move {
    /** One change of the file of the entry. */
    record InOneFile(Change change) implements Move {}

    /**
     * The entry is added to another file, then removed from its own.
     *
     * @param to the file that receives it
     * @param creates whether that file does not exist, which no undo takes back
     * @param maker for {@link Writer#submitPair}
     */
    record ToAnotherFile(Path to, boolean creates, Function<OperationRequests, Pair> maker)
        implements Move {}
  }

  /**
   * Moves an entry under a heading, after the entries that it has, as {@code org-refile} does
   * without {@code org-reverse-note-order}. Org records nothing by default; a {@code #+STARTUP:}
   * line may say otherwise.
   *
   * @param note for a move to another file; in one file the user is asked by the {@link Writer}
   */
  public static Move refile(SelectedEntry entry, SelectedEntry heading, NoteInput note) {
    if (entry.path().equals(heading.path())) {
      return new Move.InOneFile(
          new Change(
              entry,
              answers ->
                  new Refile(
                      Optional.of(heading.reference(false)),
                      RefilePlace.LAST,
                      LogMode.NONE,
                      answers.note())));
    }
    RefileAdd add = adding(entry, heading, note);
    return new Move.ToAnotherFile(
        heading.path(),
        false,
        requests ->
            new Pair(
                requests.onEntry(add, heading.path(), heading.reference(false)),
                requests.onEntry(
                    new RefileRemove(add.moved()), entry.path(), entry.reference(false))));
  }

  /** Returns the first half of a move to the file of a heading, to ask what it wants to know. */
  public static RefileAdd adding(SelectedEntry entry, SelectedEntry heading, NoteInput note) {
    return new RefileAdd(
        MovedSubtree.of(entry.file(), entry.index()), true, RefilePlace.LAST, LogMode.NONE, note);
  }

  /**
   * Archives an entry where it, its file or the preferences say.
   *
   * @param home what {@code ~} stands for
   * @param exists whether there is a file
   */
  public static Move archive(SelectedEntry entry, Path home, Predicate<Path> exists) {
    if (Archiving.of(entry.file(), entry.index(), home) instanceof Archiving.InTwoFiles files
        && ClockChanges.obstacle(files.remove(), entry).isEmpty()) {
      boolean there = exists.test(files.archive());
      Operation add = files.add(there);
      return new Move.ToAnotherFile(
          files.archive(),
          !there,
          requests ->
              new Pair(
                  there
                      ? requests.onFile(add, files.archive())
                      : requests.creating(add, files.archive()),
                  requests.onEntry(files.remove(), entry.path(), entry.reference(false))));
    }
    // It is also what says why an entry cannot be archived, be it in another file.
    return new Move.InOneFile(Change.of(entry, new ArchiveInFile(home, ArchiveRules.DEFAULTS)));
  }

  /** Returns how many entries an entry contains, at any depth. */
  public static int contained(SelectedEntry entry) {
    List<Entry> all = entry.file().document().allEntries();
    return end(all, entry.index()) - entry.index() - 1;
  }

  /** Whether two entries, and those they contain, have the same text. */
  public static boolean isSameText(SelectedEntry one, SelectedEntry other) {
    return MovedSubtree.of(one.file(), one.index())
        .equals(MovedSubtree.of(other.file(), other.index()));
  }

  /**
   * Returns the place in {@code Document.allEntries} that an entry has once it went past the next
   * one of its level, or the previous one; nothing if there is none.
   */
  public static OptionalInt placePast(EntryInfo entry, boolean next) {
    List<Entry> all = entry.file().document().allEntries();
    int at = new SelectedEntry(entry).index();
    int level = entry.entry().level();
    if (next) {
      int end = end(all, at);
      return end < all.size() && all.get(end).level() == level
          ? OptionalInt.of(at + end(all, end) - end)
          : OptionalInt.empty();
    }
    int previous = at - 1;
    while (previous >= 0 && all.get(previous).level() > level) {
      previous--;
    }
    return previous >= 0 && all.get(previous).level() == level
        ? OptionalInt.of(previous)
        : OptionalInt.empty();
  }

  /** Returns the place after the last entry that one contains. */
  private static int end(List<Entry> all, int entry) {
    int end = entry + 1;
    while (end < all.size() && all.get(end).level() > all.get(entry).level()) {
      end++;
    }
    return end;
  }
}
