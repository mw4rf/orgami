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
 * @param damagedParts how many parts of the journal could not be read; after a crash, one is normal
 * @param removedTempFiles how many leftover temp files were removed
 * @param problems what else could not be looked at or removed; paths and reasons, never content
 */
public record StartUp(
    Optional<Refusal> obstacle,
    List<Interrupted> interrupted,
    List<HalfPair> halfPairs,
    int damagedParts,
    int removedTempFiles,
    List<String> problems) {
  public StartUp {
    interrupted = List.copyOf(interrupted);
    halfPairs = List.copyOf(halfPairs);
    problems = List.copyOf(problems);
  }

  static StartUp blocked(Refusal obstacle) {
    return new StartUp(Optional.of(obstacle), List.of(), List.of(), 0, 0, List.of());
  }

  /**
   * A write that had no conclusion.
   *
   * @param transaction to be given to {@link WriteCoordinator#settle} after the user has seen a
   *     {@link Conclusion#CHANGED_ELSEWHERE}
   * @param operation name of the operation
   * @param file with symbolic links resolved
   * @param time when it began
   * @param backup where the content before it is kept, if it still is and may be needed
   */
  public record Interrupted(
      UUID transaction,
      String operation,
      Path file,
      Instant time,
      Conclusion conclusion,
      Optional<Path> backup) {}

  /** What became of an interrupted write. */
  public enum Conclusion {
    /** It did not take place. A creation may have left an empty file. */
    NOT_WRITTEN,
    /** It took place. */
    WRITTEN,
    /** The file holds something else: another program has written it. Reported until settled. */
    CHANGED_ELSEWHERE,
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
}
