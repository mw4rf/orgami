package orgami.cli.apply;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import orgami.engine.links.FileMove;
import orgami.engine.links.LinkChanges;
import orgami.engine.write.OperationRequests;
import orgami.store.FileCommand;
import orgami.store.FileOperation;
import orgami.store.FileSnapshot;

/** The operations on a file as a whole, which touch no text and are none of the engine. */
final class FileChange {
  /** What can be asked for. */
  enum Kind {
    RENAME(
        "rename-file",
        "FILE --to FILE; the new path may be in another folder that exists. The links"
            + " to the file, and the relative ones in it, get the new path, unless --leave-links"),
    TRASH("trash-file", "FILE; it goes to the trash in the directory of --data");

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
    FileSnapshot file =
        files.workspace().current().file(files.file(arguments.word("a file")).path()).orElseThrow();
    Optional<FileOperation> operation =
        switch (kind) {
          case RENAME -> FileOperation.move(file, files.path(arguments.required("--to")));
          case TRASH -> FileOperation.trash(file);
        };
    FileOperation known = operation.orElseThrow(() -> Stopped.refused("the file cannot be read"));
    if (!(known instanceof FileOperation.MoveFile move) || arguments.flag("--leave-links")) {
      return new Asked(FileCommand.of(known), Optional.empty());
    }
    LinkChanges links =
        LinkChanges.of(
            files.resolver(home),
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
