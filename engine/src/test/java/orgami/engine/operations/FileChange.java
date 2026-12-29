package orgami.engine.operations;

import java.util.Objects;

/**
 * A change of one file of a case.
 *
 * @param file its name in the case; a file that is not there is created
 * @param entry the place of the entry in {@code allEntries}; -1 for the file
 */
record FileChange(String file, int entry, Operation operation) {
  FileChange {
    Objects.requireNonNull(file);
    Objects.requireNonNull(operation);
  }

  static FileChange onEntry(String file, int entry, Operation operation) {
    return new FileChange(file, entry, operation);
  }

  /** The operation must reach the whole file. */
  static FileChange onFile(String file, Operation operation) {
    return new FileChange(file, -1, operation);
  }
}
