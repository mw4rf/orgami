package orgami.store;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * An operation on a file or a folder, and the changes of content that go with it: when a file gets
 * another name, the links to it in the others. They are one command and one step to undo.
 *
 * <p>Everything is tried first without writing, and nothing is done if one of them is refused. The
 * writes are then made in their order, and the operation last. So every path of a request is the
 * one before the operation, also that of a file which it moves; the content that such a request
 * leaves is what is moved.
 *
 * @param writes changes of existing files, one for each file at most
 */
public record FileCommand(FileOperation operation, List<WriteRequest> writes) {
  /**
   * @throws IllegalArgumentException if a file has two requests, or one that would create it
   */
  public FileCommand {
    Objects.requireNonNull(operation);
    writes = List.copyOf(writes);
    Set<Path> files = new HashSet<>();
    for (WriteRequest write : writes) {
      if (!files.add(write.file()) || write.target() instanceof WriteTarget.NewFile) {
        throw new IllegalArgumentException("one change for each file, which must exist");
      }
    }
  }

  /** An operation on its own. */
  public static FileCommand of(FileOperation operation) {
    return new FileCommand(operation, List.of());
  }

  /** The same command, although the {@link WritePolicy} refuses it: the user has insisted. */
  public FileCommand overridingPolicy() {
    return new FileCommand(
        operation.overridingPolicy(), writes.stream().map(WriteRequest::overridingPolicy).toList());
  }
}
