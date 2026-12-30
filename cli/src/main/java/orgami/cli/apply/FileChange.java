package orgami.cli.apply;

import java.util.Arrays;
import java.util.Optional;
import orgami.store.FileCommand;
import orgami.store.FileOperation;
import orgami.store.FileSnapshot;

/** The operations on a file as a whole, which touch no text and are none of the engine. */
final class FileChange {
  /** What can be asked for. */
  enum Kind {
    RENAME(
        "rename-file",
        "FILE --to FILE; the new path may be in another folder that exists. Links to the file are"
            + " left as they are"),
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

  /** Reads the arguments of an operation. */
  static FileCommand read(Kind kind, Arguments arguments, OrgDirectory files) {
    FileSnapshot file =
        files.workspace().current().file(files.file(arguments.word("a file")).path()).orElseThrow();
    Optional<FileOperation> operation =
        switch (kind) {
          case RENAME -> FileOperation.move(file, files.path(arguments.required("--to")));
          case TRASH -> FileOperation.trash(file);
        };
    return FileCommand.of(operation.orElseThrow(() -> Stopped.refused("the file cannot be read")));
  }
}
