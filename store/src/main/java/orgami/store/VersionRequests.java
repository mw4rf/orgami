package orgami.store;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.store.Operation.Outcome;
import orgami.store.WriteCoordinator.RestoreRefusals;

/**
 * Makes the requests that bring back a file as it was in a version that the caller has read
 * elsewhere, such as a commit of git (plan/SAFETY.md §8). They are writes like any other: through
 * the gate and the policy, with a backup and a record. {@link
 * WriteCoordinator#dryRun(WriteRequest)} says what one would change, also when the gate refuses it.
 *
 * <p>The file then holds the version byte for byte, or nothing is written: no final newline is
 * added, and no line ending is changed. Archive files are read-only here as for every operation but
 * archiving (DEC-029).
 */
public final class VersionRequests {
  private static final String RESTORE_VERSION = "restore-version";

  /** Not {@code restore-file}, which is what takes a file out of the trash. */
  private static final String RESTORE_DELETED_FILE = "restore-deleted-file";

  private VersionRequests() {}

  /**
   * The request that gives an existing file the content of a version. A missing file is not made
   * again.
   *
   * @param file absolute path, as in the workspace
   * @param version the whole content
   * @param compared what the file held when the user compared it with the version: if it holds
   *     something else by then, the request is refused with {@link RestoreRefusals#CHANGED_SINCE}
   */
  public static WriteRequest wholeFile(Path file, byte[] version, Fingerprint compared) {
    Objects.requireNonNull(compared);
    byte[] content = version.clone();
    return WriteRequest.wholeFile(
        RESTORE_VERSION,
        file,
        base ->
            Backups.hasChanged(base, Optional.of(compared))
                ? new Outcome.Refused(RestoreRefusals.CHANGED_SINCE)
                : Backups.replacement(base, content, RestoreRefusals.VERSION_UNREADABLE));
  }

  /**
   * The request that makes a file that was deleted again, as {@link WriteCoordinator#create} makes
   * a new one; as for that one, there is no undo, and its directory must exist. It is refused if
   * the name is taken, also by one that differs by its letter case or by how an accent is written
   * only: on some file systems both are one file.
   *
   * @param file absolute path, as the workspace would have it
   * @param version the whole content
   */
  public static WriteRequest deletedFile(Path file, byte[] version) {
    byte[] content = version.clone();
    return new WriteRequest(
        RESTORE_DELETED_FILE,
        file,
        new WriteTarget.NewFile(false, true),
        base -> creation(base, content),
        false);
  }

  private static Outcome creation(Operation.Base base, byte[] content) {
    if (content.length == 0) {
      return new Outcome.Refused(RestoreRefusals.VERSION_EMPTY);
    }
    return Utf8.decode(content) instanceof Utf8.Decoded.Valid(SourceText source)
        ? WriteCoordinator.creation(base, source.text())
        : new Outcome.Refused(RestoreRefusals.VERSION_UNREADABLE);
  }
}
