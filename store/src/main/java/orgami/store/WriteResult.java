package orgami.store;

import java.util.List;
import java.util.Optional;

/**
 * How a write ended. Nothing in it holds text of a file but the snapshots, which do not show it.
 */
public sealed interface WriteResult {
  /**
   * The file was replaced, flushed and read back, and the journal says so.
   *
   * @param snapshot the file as it was read again after the write, and as the workspace now has it.
   *     If another program has written since, it is that newer content.
   * @param undo to undo it
   * @param warnings what the user should know
   */
  record Written(FileSnapshot snapshot, UndoToken undo, List<WritePolicy.Reason> warnings)
      implements WriteResult {
    public Written {
      warnings = List.copyOf(warnings);
    }
  }

  /**
   * There was nothing to change, and nothing was written.
   *
   * @param snapshot the file as it was read; empty if it was to be created
   */
  record NoChange(Optional<FileSnapshot> snapshot) implements WriteResult {}

  /**
   * The file was not written.
   *
   * @param reasons all of them, at least one
   */
  record Refused(List<Refusal> reasons) implements WriteResult {
    public Refused {
      reasons = List.copyOf(reasons);
      if (reasons.isEmpty()) {
        throw new IllegalArgumentException("a refusal without reason");
      }
    }

    static Refused because(Refusal reason) {
      return new Refused(List.of(reason));
    }
  }

  /**
   * Another program changed the file during the write, which was given up (SAFETY S7). It is never
   * tried again without the user.
   *
   * @param snapshot the file as it is now, already in the workspace; empty if it is gone or keeps
   *     changing
   */
  record ChangedOnDisk(Optional<FileSnapshot> snapshot) implements WriteResult {}

  /**
   * The file was replaced, or may have been, and this is not certain to last. The case stays open
   * in the journal; the next write of the file, or the next start, concludes on it first.
   *
   * @param step what could not be confirmed
   * @param detail what failed, with its path
   * @param holds what the file was found to hold right after
   * @param snapshot the file as it was read then, already in the workspace
   * @param undo to undo it, once it is concluded that the file was written
   */
  record ReplacedNotConfirmed(
      Step step, String detail, Holds holds, Optional<FileSnapshot> snapshot, UndoToken undo)
      implements WriteResult {}

  /**
   * An earlier write of this file was not confirmed, and there is still no telling whether it took
   * place. The file must not be written before (plan/SAFETY.md §3).
   *
   * @param detail what failed, with its path
   */
  record RecoveryPending(String detail) implements WriteResult {}

  /** What can remain unconfirmed. */
  enum Step {
    /** Whether the file was replaced at all. */
    REPLACE,
    /** Whether a power loss can bring the old content back. */
    FLUSH,
    /** Whether the file holds what was written. */
    READ_BACK,
    /** Nothing about the file, but the journal could not say that it was written. */
    RECORD
  }

  /** What a file was found to hold. */
  enum Holds {
    NEW_CONTENT,
    OLD_CONTENT,
    /** Another program has written it. */
    OTHER_CONTENT,
    /** The file could not be read. */
    UNKNOWN
  }
}
