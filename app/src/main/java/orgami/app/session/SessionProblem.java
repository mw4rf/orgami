package orgami.app.session;

import java.util.Optional;
import java.util.UUID;
import orgami.store.StartUp;

/**
 * Something that kept the session from doing what was asked. What is wrong inside the workspace is
 * in {@link WorkspaceContent}.
 *
 * @param detail a path or a reason, for the user; never content of an Org file
 * @param stopped the command of which the end is not known, for {@link Kind#COMMAND_STOPPED}
 * @param open what {@link Session#settle} ends, if the case is told until the user has looked at it
 */
public record SessionProblem(
    Kind kind, String detail, Optional<StartUp.Stopped> stopped, Optional<UUID> open) {
  public SessionProblem(Kind kind, String detail) {
    this(kind, detail, Optional.empty(), Optional.empty());
  }

  static SessionProblem open(Kind kind, String detail, UUID identifier) {
    return new SessionProblem(kind, detail, Optional.empty(), Optional.of(identifier));
  }

  /** What happened. The key of its text is {@code session.problem.} and {@link #key}. */
  public enum Kind {
    /** {@code preferences.toml} exists and could not be read. */
    PREFERENCES_UNREADABLE("preferences-unreadable"),
    /** The folder is open, and will not be remembered. */
    NOT_SAVED("not-saved"),
    /** Another instance of the application writes: this one writes nothing. */
    OTHER_INSTANCE("other-instance"),
    /** Nothing can be written until the application starts again. */
    WRITES_BLOCKED("writes-blocked"),
    /** A write was cut short by the end of the application, and did not take place. */
    WRITE_LOST("write-lost"),
    /** Such a write, of a file that another program has changed since. */
    WRITE_CHANGED_ELSEWHERE("write-changed-elsewhere"),
    /** Such a write, and there is no telling whether it took place. */
    WRITE_UNDETERMINED("write-undetermined"),
    /** A file was on its way to another volume, and is in both places. */
    FILE_IN_BOTH_PLACES("file-in-both-places"),
    /** A text was moved between two files and is in both. */
    HALF_MOVED("half-moved"),
    /** A clock was stopped, and the other one of the same change was not started. */
    HALF_CLOCKED("half-clocked"),
    /** An identifier was added for a link that was not written, or that was undone alone. */
    HALF_LINKED("half-linked"),
    /** Only one of two changes that go together was undone, or made again. */
    HALF_UNDONE("half-undone"),
    /** A command of several writes was cut short by the end of the application. */
    COMMAND_STOPPED("command-stopped"),
    /** Such commands may have been, and what is known of them cannot be read. */
    COMMAND_UNREADABLE("command-unreadable"),
    /** A backup or a record of the application could not be looked at or removed. */
    SAFETY_FILES("safety-files"),
    /** The files were read and could not be shown: a defect of the application. */
    DEFECT("defect");

    private final String key;

    Kind(String key) {
      this.key = key;
    }

    public String key() {
      return key;
    }

    /** Whether the store reports it once: it stays until the application ends. */
    boolean isToldOnce() {
      return this == WRITE_LOST || this == COMMAND_STOPPED || this == COMMAND_UNREADABLE;
    }

    /** Whether it is about what was written, or is not. */
    boolean isOfWrites() {
      return switch (this) {
        case OTHER_INSTANCE,
            WRITES_BLOCKED,
            WRITE_LOST,
            WRITE_CHANGED_ELSEWHERE,
            WRITE_UNDETERMINED,
            FILE_IN_BOTH_PLACES,
            HALF_MOVED,
            HALF_CLOCKED,
            HALF_LINKED,
            HALF_UNDONE,
            COMMAND_STOPPED,
            COMMAND_UNREADABLE,
            SAFETY_FILES ->
            true;
        case PREFERENCES_UNREADABLE, NOT_SAVED, DEFECT -> false;
      };
    }
  }
}
