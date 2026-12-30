package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What the {@link WriteCoordinator} found when it opened the application directory, for the user to
 * see. No Org file was modified.
 *
 * @param obstacle why nothing can be written until the application starts again, if so
 * @param interrupted the writes that were under way when the application last stopped
 * @param halfPairs the pairs of changes of which only the first was made
 * @param stopped the commands of several writes that were under way, unless all was written
 * @param lostRecord where the record of such commands was, if it could not be read
 * @param damagedParts how many parts of the journal could not be read; after a crash, one is normal
 * @param removedTempFiles how many leftover temp files were removed
 * @param problems what else could not be looked at or removed; paths and reasons, never content
 */
public record StartUp(
    Optional<Refusal> obstacle,
    List<Interrupted> interrupted,
    List<HalfPair> halfPairs,
    List<Stopped> stopped,
    Optional<Path> lostRecord,
    int damagedParts,
    int removedTempFiles,
    List<String> problems) {
  public StartUp {
    interrupted = List.copyOf(interrupted);
    halfPairs = List.copyOf(halfPairs);
    stopped = List.copyOf(stopped);
    problems = List.copyOf(problems);
  }

  static StartUp blocked(Refusal obstacle) {
    return new StartUp(
        Optional.of(obstacle), List.of(), List.of(), List.of(), Optional.empty(), 0, 0, List.of());
  }

  /**
   * A write that had no conclusion.
   *
   * @param transaction to be given to {@link WriteCoordinator#settle} after the user has seen a
   *     {@link Conclusion#CHANGED_ELSEWHERE}
   * @param operation name of the operation
   * @param file with symbolic links resolved
   * @param time when it began
   * @param to where the file or the folder was to go, if it was not to be written
   * @param backup where the content before it is kept, if it still is and may be needed
   */
  public record Interrupted(
      UUID transaction,
      String operation,
      Path file,
      Instant time,
      Conclusion conclusion,
      Optional<Path> to,
      Optional<Path> backup) {}

  /** What became of an interrupted write. */
  public enum Conclusion {
    /** It did not take place. A creation may have left an empty file. What was to move is there. */
    NOT_WRITTEN,
    /** It took place. */
    WRITTEN,
    /** The file holds something else: another program has written it. Reported until settled. */
    CHANGED_ELSEWHERE,
    /**
     * The file was to go to another volume and is whole in both places. Reported until settled, or
     * until one of them is gone.
     */
    IN_BOTH_PLACES,
    /** The file could not be read or flushed. It is not written until there is a conclusion. */
    UNDETERMINED
  }

  /**
   * A text that is in two files, because it was added to the first and not removed from the second.
   *
   * @param pair to be given to {@link WriteCoordinator#settle} once the user has dealt with it
   * @param first the file it was added to, with symbolic links resolved
   * @param second the file it was to be removed from, with symbolic links resolved
   */
  public record HalfPair(UUID pair, String operation, Path first, Path second, Instant time) {}

  /**
   * A command of several writes whose end is not on record. It is reported once.
   *
   * @param command that of {@link WriteCoordinator.Command#id}
   * @param operation name of the operation that the user asked for, undone or made again
   * @param time when it began
   * @param files in the order in which they were to be written, each once
   * @param halfPairs those of {@link StartUp#halfPairs} that it has left
   */
  public record Stopped(
      UUID command,
      String operation,
      WriteCoordinator.Course course,
      Instant time,
      List<FileState> files,
      List<HalfPair> halfPairs) {
    public Stopped {
      files = List.copyOf(files);
      halfPairs = List.copyOf(halfPairs);
    }
  }

  /** What a command has left of a file, with symbolic links resolved. */
  public record FileState(Path file, State state) {}

  /** How much of what a command was to write in a file was written, as the journal has it. */
  public enum State {
    WRITTEN,
    /** Some of its writes, and not all. */
    PARTLY_WRITTEN,
    NOT_WRITTEN,
    /** The journal does not say it, or another program has written the file since. */
    UNKNOWN
  }
}
