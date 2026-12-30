package orgami.store;

import java.nio.file.Path;
import java.util.Optional;

/** How the replacement of a file ended (plan/SAFETY.md §3, steps 10 to 13). */
sealed interface ReplaceOutcome {
  /** The step that failed. */
  enum Step {
    /** Finding the real file and checking that it can be replaced. */
    CHECK_TARGET,
    /** Writing the temp file, permissions and flush included. */
    WRITE_TEMP,
    /** Moving the temp file over the target. */
    MOVE,
    /** Moving it, while another program probably holds the target open. */
    MOVE_IN_USE,
    /** Flushing the directory, after the move. */
    FORCE_DIRECTORY,
    /** Reading the target again, after the move. */
    READ_BACK
  }

  /** The target was read back with the new content, and everything was flushed. */
  record Replaced() implements ReplaceOutcome {}

  /**
   * The target was not replaced: this attempt did not change it.
   *
   * @param step what failed
   * @param reason why; holds paths, never content
   * @param leftover the temp file, if it may still be there because it could not be deleted
   */
  record NotReplaced(Step step, String reason, Optional<Path> leftover)
      implements ReplaceOutcome, AtomicReplace.Preparation {}

  /**
   * The target was replaced, or may have been, but not everything could be confirmed. At {@link
   * Step#FORCE_DIRECTORY} the new content is in place and a power loss may bring the old one back.
   * At {@link Step#READ_BACK} the target could not be read or holds something else. At {@link
   * Step#MOVE} the move failed and its effect is unknown. The caller must look at the file again
   * before anything else, and never retry by itself.
   *
   * @param step what could not be confirmed
   * @param reason why; holds paths, never content
   */
  record Unconfirmed(Step step, String reason) implements ReplaceOutcome {}
}
