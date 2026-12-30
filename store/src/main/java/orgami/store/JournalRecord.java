package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/** One record of the {@link Journal}. */
sealed interface JournalRecord {
  /** The transaction it belongs to. */
  UUID transaction();

  /** When it was written. */
  Instant time();

  /**
   * A file is about to be replaced; or, with a relocation, to get another place as it is.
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
   * @param relocation where the file goes, or what becomes of the folder, if nothing is written:
   *     {@code before} and {@code after} are then the same, that of an empty file for a folder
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
      Optional<PairMember> pair,
      Optional<Relocation> relocation)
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

    /** The change of the content of a file. */
    Begin(
        UUID transaction,
        Instant time,
        String operation,
        Path file,
        Fingerprint before,
        Fingerprint after,
        List<ByteEdit> inverse,
        boolean creation,
        Optional<PairMember> pair) {
      this(
          transaction,
          time,
          operation,
          file,
          before,
          after,
          inverse,
          creation,
          pair,
          Optional.empty());
    }

    /** The path of the file or the folder, and the other one if it was to get one. */
    List<Path> places() {
      return Stream.concat(Stream.of(file), relocation.map(Relocation::to).stream()).toList();
    }

    /** Whether the transaction decides what is at a path, in a folder around it or below it. */
    boolean concerns(Path path) {
      boolean folder = relocation.isPresent() && relocation.get().what().isFolder();
      return places().stream()
          .anyMatch(place -> place.startsWith(path) || folder && path.startsWith(place));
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

  /**
   * Another place for a file or a folder, whose content nobody touches.
   *
   * @param to absolute path with symbolic links resolved; that of the folder itself if it is made
   *     or removed
   */
  record Relocation(What what, Path to) {}

  /**
   * What a relocation is about. The journal keeps the number of the constant: a new one goes last,
   * and none is ever moved or removed.
   */
  enum What {
    FILE,
    FOLDER,
    /** An empty folder is made. */
    NEW_FOLDER,
    /** An empty folder is removed. */
    REMOVED_FOLDER,
    /** A folder that goes to another volume, see {@link FolderCopy}. */
    COPIED_FOLDER;

    boolean isFolder() {
      return this != FILE;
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
