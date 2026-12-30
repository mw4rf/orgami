package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import orgami.store.WriteCoordinator.Course;

/**
 * Designates what a {@link FileCommand} has done, to undo it with {@link
 * WriteCoordinator#undo(FileUndo)}; or what such an undo has done, to redo it. Still valid after a
 * restart, as long as the journal keeps it.
 *
 * @param operation what the user asked for
 * @param course what was done of it: this command is the change, its undo or its redo
 * @param steps in the order in which they were made, at least one
 */
public record FileUndo(String operation, Course course, List<Step> steps) {
  public FileUndo {
    Objects.requireNonNull(operation);
    Objects.requireNonNull(course);
    steps = List.copyOf(steps);
    if (steps.isEmpty()) {
      throw new IllegalArgumentException("without a step");
    }
  }

  /**
   * One transaction.
   *
   * @param transaction its identifier in the journal
   * @param file the file, or the folder, as it was named before it
   * @param to its name since, if it has another place and not another content
   */
  public record Step(UUID transaction, Path file, Optional<Path> to) {
    public Step {
      Objects.requireNonNull(transaction);
      Objects.requireNonNull(file);
      Objects.requireNonNull(to);
    }

    static Step of(UndoToken write) {
      return new Step(write.transaction(), write.file(), Optional.empty());
    }

    UndoToken token() {
      return new UndoToken(transaction, file);
    }

    /** Where a file is after this step that was at a path before it. */
    Path follow(Path path) {
      return to.isPresent() && path.startsWith(file)
          ? path.equals(file) ? to.get() : to.get().resolve(file.relativize(path))
          : path;
    }
  }

  /** The same with writes that were made after it: they are undone first. */
  public FileUndo with(List<UndoToken> writes) {
    return new FileUndo(
        operation, course, Stream.concat(steps.stream(), writes.stream().map(Step::of)).toList());
  }

  /** What a command does that undoes this one. */
  Course undoing() {
    return course == Course.UNDO ? Course.REDO : Course.UNDO;
  }
}
