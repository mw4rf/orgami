package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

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

    /**
     * The file is written, and the user is told.
     *
     * @param reasons what, one at least
     */
    record Warn(List<Reason> reasons) implements Answer {
      public Warn {
        reasons = some(reasons);
      }

      public Warn(Reason reason) {
        this(List.of(reason));
      }
    }

    /**
     * The file is not written, unless the request overrides it: this is then a warning.
     *
     * @param reasons why, one at least
     */
    record Refuse(List<Reason> reasons) implements Answer {
      public Refuse {
        reasons = some(reasons);
      }

      public Refuse(Reason reason) {
        this(List.of(reason));
      }
    }

    private static List<Reason> some(List<Reason> reasons) {
      if (reasons.isEmpty()) {
        throw new IllegalArgumentException("without a reason");
      }
      return List.copyOf(reasons);
    }
  }

  /**
   * Something to tell the user.
   *
   * @param key what, for the interface to translate: lower-case letters, digits, dots and hyphens.
   *     It is logged; nothing else is
   * @param detail paths, names of programs and the like, never text of a file
   * @param sign what was found, for a reason that concerns Emacs: who holds the file, since when
   */
  record Reason(String key, String detail, Optional<Assessment.Reason> sign) {
    private static final Pattern KEY = Pattern.compile("[a-z0-9.-]{1,80}");

    /**
     * @throws IllegalArgumentException if this is not a key
     */
    public Reason {
      if (!KEY.matcher(key).matches()) {
        throw new IllegalArgumentException("not a key");
      }
      Objects.requireNonNull(detail);
      Objects.requireNonNull(sign);
    }

    public Reason(String key, String detail) {
      this(key, detail, Optional.empty());
    }
  }
}
