package orgami.cli.apply;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import orgami.engine.links.FileMove;
import orgami.engine.links.LinkChanges;
import orgami.engine.write.OperationRequests;
import orgami.store.FileCommand;
import orgami.store.FileOperation;
import orgami.store.FileSnapshot;

/**
 * The operations on a file or a folder as a whole, which touch no text and are none of the engine.
 */
final class FileChange {
  /** What can be asked for. */
  enum Kind {
    RENAME(
        "rename-file",
        "FILE --to FILE; the new path may be in another folder that exists. The links"
            + " to the file, and the relative ones in it, get the new path, unless --leave-links"),
    TRASH("trash-file", "FILE; it goes to the trash in the directory of --data"),
    TRASH_FOLDER(
        "trash-folder",
        "FOLDER; it goes to that trash with all that is in it, Org files or not; without --data,"
            + " what would go is listed");

    private final String word;
    private final String usage;

    Kind(String word, String usage) {
      this.word = word;
      this.usage = usage;
    }

    String word() {
      return word;
    }

    String usage() {
      return usage;
    }

    static Optional<Kind> of(String word) {
      return Arrays.stream(values()).filter(kind -> kind.word.equals(word)).findFirst();
    }
  }

  private FileChange() {}

  /**
   * What was asked for.
   *
   * @param links what the links need; empty if they are left alone, or if the file goes away
   */
  record Asked(FileCommand command, Optional<LinkChanges> links) {}

  /** Reads the arguments of an operation. */
  static Asked read(
      Kind kind, Arguments arguments, OrgDirectory files, Path home, OperationRequests requests) {
    if (kind == Kind.TRASH_FOLDER) {
      Path folder = files.path(arguments.word("a folder"));
      if (!Files.isDirectory(folder)) {
        throw Stopped.wrong("this path is no folder of the workspace");
      }
      return new Asked(
          FileCommand.of(FileOperation.trashFolder(files.workspace().current(), folder)),
          Optional.empty());
    }
    FileSnapshot file =
        files.workspace().current().file(files.file(arguments.word("a file")).path()).orElseThrow();
    Optional<FileOperation> operation =
        switch (kind) {
          case RENAME -> FileOperation.move(file, files.path(arguments.required("--to")));
          case TRASH -> FileOperation.trash(file);
          case TRASH_FOLDER -> throw new IllegalArgumentException(kind.word());
        };
    FileOperation known = operation.orElseThrow(() -> Stopped.refused("the file cannot be read"));
    if (!(known instanceof FileOperation.MoveFile move) || arguments.flag("--leave-links")) {
      return new Asked(FileCommand.of(known), Optional.empty());
    }
    LinkChanges links =
        LinkChanges.of(
            files.resolver(home),
            files.otherNames(),
            new FileMove(move.file(), move.to()),
            path ->
                files
                    .workspace()
                    .current()
                    .file(path)
                    .filter(one -> one.readOnlyReasons().isEmpty())
                    .isPresent());
    return new Asked(new FileCommand(known, links.writes(requests)), Optional.of(links));
  }
}
