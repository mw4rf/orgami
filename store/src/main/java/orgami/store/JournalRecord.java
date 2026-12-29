package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** One record of the {@link Journal}. */
sealed interface JournalRecord {
  /** The transaction it belongs to. */
  UUID transaction();

  /** When it was written. */
  Instant time();

  /**
   * A file is about to be replaced.
   *
   * @param operation name of the operation, never text of the file
   * @param file absolute path with symbolic links resolved
   * @param before what the file holds
   * @param after what it is meant to hold
   * @param inverse the edits that lead from the content after to the content before; holds text of
   *     the file
   * @param creation whether the file did not exist; {@code before} is then that of an empty file,
   *     which is what a creation starts with
   * @param pair the place of this transaction in a pair, if it belongs to one
   */
  record Begin(
      UUID transaction,
      Instant time,
      String operation,
      Path file,
      Fingerprint before,
      Fingerprint after,
      List<ByteEdit> inverse,
      boolean creation,
      Optional<PairMember> pair)
      implements JournalRecord {
    public Begin {
      inverse = List.copyOf(inverse);
    }

    /** The change of an existing file, on its own. */
    Begin(
        UUID transaction,
        Instant time,
        String operation,
        Path file,
        Fingerprint before,
        Fingerprint after,
        List<ByteEdit> inverse) {
      this(transaction, time, operation, file, before, after, inverse, false, Optional.empty());
    }

    /**
     * Rebuilds the content before from the content after. Empty if this is not the content after,
     * or if the result is not the content before.
     */
    Optional<byte[]> contentBefore(byte[] contentAfter) {
      if (!Fingerprint.of(contentAfter).equals(after)) {
        return Optional.empty();
      }
      try {
        byte[] result = ByteEdit.apply(inverse, contentAfter);
        return Fingerprint.of(result).equals(before) ? Optional.of(result) : Optional.empty();
      } catch (IllegalArgumentException e) {
        return Optional.empty();
      }
    }
  }

  /** The file was replaced. */
  record Commit(UUID transaction, Instant time) implements JournalRecord {}

  /** The file was not replaced, or the user settled the case. */
  record Abort(UUID transaction, Instant time) implements JournalRecord {}

  /**
   * The file was replaced, or may have been, but this could not be confirmed. Completes nothing:
   * the recovery concludes.
   */
  record Unconfirmed(UUID transaction, Instant time) implements JournalRecord {}

  /**
   * The user has dealt with a pair of which only the first change was made.
   *
   * @param transaction the identifier of the pair, not of a transaction
   */
  record PairSettled(UUID transaction, Instant time) implements JournalRecord {}

  /**
   * The place of a transaction in a pair: the first adds a text to a file, the second removes it
   * from another.
   *
   * @param pair identifies the pair
   * @param first whether this is the first one
   * @param other the file of the other one, with symbolic links resolved
   */
  record PairMember(UUID pair, boolean first, Path other) {}
}
