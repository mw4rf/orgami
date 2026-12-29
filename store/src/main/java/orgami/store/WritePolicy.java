package orgami.store;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Says whether a file may be written now, seen from outside the file: whether Emacs holds unsaved
 * changes to it, for example (plan/SAFETY.md §7). That no change of another program is overwritten
 * does not depend on it.
 */
@FunctionalInterface
public interface WritePolicy {
  /** Never objects. */
  WritePolicy ALWAYS = (file, realFile) -> new Answer.Allow();

  /**
   * Called on the thread of the coordinator, just before the backup, for each change that would
   * otherwise be written, and in a dry run. It may look at the file system and must not change it.
   * An exception refuses the write.
   *
   * @param file the file, as in {@link FileSnapshot#path}
   * @param realFile the same with symbolic links resolved: the file that would be replaced
   */
  Answer mayWrite(Path file, Path realFile);

  /** What a policy says. */
  sealed interface Answer {
    record Allow() implements Answer {}

    /** The file is written, and the user is told. */
    record Warn(Reason reason) implements Answer {
      public Warn {
        Objects.requireNonNull(reason);
      }
    }

    /** The file is not written, unless the request overrides it. */
    record Refuse(Reason reason) implements Answer {
      public Refuse {
        Objects.requireNonNull(reason);
      }
    }
  }

  /**
   * Something to tell the user.
   *
   * @param key what, for the interface to translate
   * @param detail paths, names of programs and the like, never text of a file
   */
  record Reason(String key, String detail) {
    public Reason {
      Objects.requireNonNull(key);
      Objects.requireNonNull(detail);
    }
  }
}
