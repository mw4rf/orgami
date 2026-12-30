package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** How a {@link FileCommand}, or the undo of one, ended. */
public sealed interface FileResult {
  /**
   * All was done, and the journal says so.
   *
   * @param undo to undo it
   * @param files the files that were written or have another place, as the workspace now has them;
   *     none for one that went to the trash
   * @param warnings what the user should know
   */
  record Done(FileUndo undo, List<FileSnapshot> files, List<WritePolicy.Reason> warnings)
      implements FileResult {
    public Done {
      Objects.requireNonNull(undo);
      files = List.copyOf(files);
      warnings = List.copyOf(warnings);
    }
  }

  /** The file or the folder is there already: nothing was done, no write either. */
  record NoChange() implements FileResult {}

  /**
   * Nothing was done.
   *
   * @param file what stood in the way
   * @param why never a {@link WriteResult.Written}
   */
  record NothingDone(Path file, WriteResult why) implements FileResult {}

  /**
   * Some of the writes were made, and what came after them was not, or is not certain. The
   * operation itself comes last in a command, so no file has another place; in an undo it may have.
   *
   * @param undo takes back what was made
   * @param file what stood in the way
   * @param why never a {@link WriteResult.Written}; one that is not confirmed is in {@code undo}
   * @param left after an undo, what of the command can still be undone
   */
  record HalfDone(FileUndo undo, Path file, WriteResult why, Optional<FileUndo> left)
      implements FileResult {}

  /**
   * The operation on the file or the folder was made, or may have been, and this is not certain to
   * last; between two volumes, the file may be in both places. The next start, or the next
   * operation on it, concludes.
   *
   * @param undo takes back all of the command, once it is concluded that this was made
   * @param detail what failed, with its path
   * @param left as for {@link HalfDone}
   */
  record NotConfirmed(FileUndo undo, Path file, String detail, Optional<FileUndo> left)
      implements FileResult {}
}
