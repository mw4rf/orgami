package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import orgami.orgcore.edit.EditDefect;

/**
 * Why a file was not written. The file is then as it was, to the byte. Holds paths, offsets and
 * names, never text of a file.
 */
public sealed interface Refusal {
  /** The reasons that need no detail. */
  enum Plain implements Refusal {
    /** The patterns of the workspace leave this file out, or it is under none of its roots. */
    NOT_IN_WORKSPACE,
    FILE_NOT_FOUND,
    /** The directory of the file to create does not exist. */
    DIRECTORY_NOT_FOUND,
    /** The file to create exists already. */
    FILE_EXISTS,
    /** The file does not hold what the user was shown, or the folder has other files. */
    CHANGED_SINCE_READ,
    /**
     * A symbolic link, or a folder that holds one which would lead elsewhere from there. For the
     * trash, a folder that is in the workspace through a link only.
     */
    SYMBOLIC_LINK,
    /**
     * A change of this file, which is in the folder, was cut short and is left open for the user.
     * What the recovery knows of it is a path that would lead nowhere.
     */
    LEFT_OPEN,
    /** The folder is one of the workspace itself, or holds one. */
    ROOT_FOLDER,
    /** The folder holds what orgami itself keeps, or is in it. */
    OWN_FILES,
    /** The folder holds the history that git keeps of it, or of a part of it. */
    GIT_FOLDER,
    /** A folder cannot go into itself. */
    INSIDE_ITSELF,
    /** The system says of a folder, only once it is moved, that it goes to another volume. */
    OTHER_VOLUME,
    /** Windows has no file with the name of the file to create. */
    FILE_NAME,
    /** The path of the file to create is longer than what most programs of Windows open. */
    PATH_TOO_LONG,
    /** Another program was writing the file during each attempt to read it. */
    FILE_KEEPS_CHANGING,
    /** Both changes of a pair are for the same file: they should be one change. */
    PAIR_ON_ONE_FILE,
    /** The coordinator was shut down. */
    CLOSED
  }

  /** The file is read-only (plan/SAFETY.md §9). There is one refusal for each reason. */
  record ReadOnlyFile(ReadOnlyReason reason) implements Refusal {}

  /** The file would be read-only once written. */
  record WouldBeReadOnly(ReadOnlyReason reason) implements Refusal {}

  /** The entry was not found, or not with certainty. */
  record EntryNotResolved(EntryRef.Resolution.Failure failure) implements Refusal {}

  /**
   * The operation refuses.
   *
   * @param key see {@link Operation.Outcome.Refused}
   */
  record ByOperation(String key) implements Refusal {}

  /** The policy refuses; {@link WriteRequest#overridingPolicy} writes all the same. */
  record ByPolicy(List<WritePolicy.Reason> reasons) implements Refusal {
    public ByPolicy {
      reasons = List.copyOf(reasons);
    }

    public ByPolicy(WritePolicy.Reason reason) {
      this(List.of(reason));
    }
  }

  /** The plan cannot be applied: a defect of the operation. */
  record PlanDoesNotFit(EditDefect defect) implements Refusal {}

  /** A check of the gate failed: a defect of the operation. There is one refusal for each. */
  record ByGate(GateFailure failure) implements Refusal {}

  /**
   * Nothing can be written in the workspace until the application starts again: no backup or no
   * journal, no write.
   *
   * @param detail what failed, with its path
   */
  record WorkspaceReadOnly(Part part, String detail) implements Refusal {}

  /**
   * Another instance of the application writes with the same application directory.
   *
   * @param process its identifier, if it is known
   */
  record OtherInstance(OptionalLong process) implements Refusal {}

  /**
   * The file system failed before the file was replaced.
   *
   * @param detail what failed, with its path
   * @param leftover a file that could not be removed: a temp file, which the next start removes, or
   *     the empty file that a creation starts with
   */
  record WriteFailed(Step step, String detail, Optional<Path> leftover) implements Refusal {}

  /**
   * An exception where none is expected.
   *
   * @param exception the name of its class; its message may hold content
   */
  record Defect(String exception) implements Refusal {}

  /** What the store keeps in the application directory. */
  enum Part {
    INSTANCE_LOCK,
    BACKUPS,
    JOURNAL
  }

  /** The steps of plan/SAFETY.md §3 that can fail in this way. */
  enum Step {
    /** Finding the file that a path leads to. */
    LOCATE,
    /** Creating the empty file that a new file starts with. */
    CREATE,
    /** Checking that the file can be replaced. */
    CHECK_TARGET,
    WRITE_TEMP,
    /** Comparing the file with what was read (S7). */
    RECHECK,
    REPLACE,
    /** Giving a file or a folder another place. */
    MOVE,
    /** Removing a file that was copied to another volume, or an empty folder. */
    REMOVE,
    /** Replacing the file, while another program probably holds it open. */
    FILE_IN_USE
  }
}
