package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Whether a file may be written now, as far as Emacs is concerned (plan/SAFETY.md §7). It protects
 * nothing: that no change is overwritten is ensured by the {@link Recheck} alone.
 */
public sealed interface Assessment {
  /**
   * The file may be written.
   *
   * @param warnings what to tell the user; often empty
   */
  record Allowed(List<Reason> warnings) implements Assessment {
    public Allowed {
      warnings = List.copyOf(warnings);
    }
  }

  /**
   * The file must not be written.
   *
   * @param reasons why, a {@link Locked} among them
   */
  record Refused(List<Reason> reasons) implements Assessment {
    public Refused {
      reasons = List.copyOf(reasons);
    }
  }

  /** A sign that Emacs holds changes to the file that were not saved. */
  sealed interface Reason {}

  /**
   * Emacs has unsaved changes in a buffer, and will report a conflict when it saves them.
   *
   * @param lock the lock file
   * @param holder who made it; empty if the lock file does not say it in the form Emacs uses
   * @param since when the changes began; empty if the system does not tell
   */
  record Locked(Path lock, Optional<Holder> holder, Optional<Instant> since) implements Reason {}

  /**
   * Changes that Emacs saved apart are more recent than the file. Once the file is written they are
   * not: Emacs then offers no longer to recover them.
   *
   * @param autoSave the file that holds them
   * @param modified when they were saved
   */
  record AutoSaved(Path autoSave, Instant modified) implements Reason {}

  /**
   * The Emacs that made a lock file. To be shown to the user, never logged: {@link #toString} holds
   * nothing of it.
   *
   * @param process its process number on that machine; it may be no possible number
   */
  record Holder(String user, String host, long process) {
    @Override
    public String toString() {
      return "Holder[not shown]";
    }
  }
}
