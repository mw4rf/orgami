package orgami.engine.history;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import orgami.store.Fingerprint;

/**
 * A content that a file had, and where it came from. Without its text: see {@link Timeline#text}.
 *
 * @param instant when it was made: the date of the commit, or that of the write of orgami; for a
 *     backup that no write on record made, when it was last seen, just before it was replaced; for
 *     the file as it is, when the timeline looked
 * @param name the words that the user gave to it; empty if none
 * @param content identifies the bytes; empty if there are too many of them to be read
 */
public record Version(
    VersionId id,
    Instant instant,
    Origin origin,
    Optional<String> name,
    Optional<Fingerprint> content) {
  /** Where the content of a version came from. */
  public sealed interface Origin {
    /** A commit made on this machine, or by the same author. */
    record ThisMachine() implements Origin {}

    /**
     * A commit of someone else.
     *
     * @param name text of the user
     */
    record OtherAuthor(String name) implements Origin {
      /** Without the name. */
      @Override
      public String toString() {
        return "OtherAuthor[]";
      }
    }

    /**
     * A write of orgami that is in no commit.
     *
     * @param operation the name of the write, as the journal has it
     */
    record OrgamiWrite(String operation) implements Origin {}

    /**
     * No write of orgami on record: another program, or a write that is older than the journal goes
     * back.
     */
    record ChangedElsewhere() implements Origin {}

    /** The file as it is, which is not as in the last commit. */
    record Now() implements Origin {}
  }

  public Version {
    Objects.requireNonNull(id);
    Objects.requireNonNull(instant);
    Objects.requireNonNull(origin);
    Objects.requireNonNull(name);
    Objects.requireNonNull(content);
  }

  /** Whether both are known to have the same bytes. */
  boolean isLike(Version other) {
    return content.isPresent() && content.equals(other.content);
  }

  /** Without the texts of the user. */
  @Override
  public String toString() {
    return "Version[" + id + ", " + instant + ", " + origin + "]";
  }
}
