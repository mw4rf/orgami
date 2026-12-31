package orgami.store;

import java.nio.file.Path;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads what a file holds and what the application keeps of it. Never writes, creates or locks
 * anything, whatever the application directory holds, and needs no {@link WriteCoordinator}: that
 * of this program or of another one may write meanwhile.
 *
 * <p>May be used by several threads at once. Each call reads the disk: none belongs on the thread
 * of the interface.
 */
public final class BackupReader {
  private final FileOps ops;
  private final Optional<Path> application;

  /**
   * @param workspace gives the access to the disk, in turn with those who write; it need not have
   *     been read
   * @param application absolute path of the application directory, there or not; empty for none,
   *     and then there is no backup
   */
  public BackupReader(Workspace workspace, Optional<Path> application) {
    this.ops = workspace.ops();
    this.application = Objects.requireNonNull(application);
  }

  /** Resolves the symbolic links of the part of an absolute path that is there. */
  public Path realPath(Path file) {
    for (Path there = file; there != null; there = there.getParent()) {
      try {
        return ops.realPath(there).resolve(there.relativize(file)).normalize();
      } catch (FileOpsException e) {
        // Not there: the directory above it may be.
      }
    }
    return file;
  }

  /** Reads a file as it is; empty if it is not there or cannot be read. */
  public Optional<byte[]> read(Path file) {
    try {
      return Optional.of(ops.read(file));
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  /**
   * Lists what a file has held before each of the writes, the newest first. Empty if the backups or
   * the journal cannot be read, which is not the same as no backup.
   *
   * @param file its {@link #realPath}
   */
  public Optional<List<KeptBackup>> backups(Path file) {
    if (application.isEmpty()) {
      return Optional.of(List.of());
    }
    // What is too old may be removed between the listing of a directory and the reading of a file.
    for (int attempt = 0; attempt < 2; attempt++) {
      SafetyDirectory directory = new SafetyDirectory(ops, application.get());
      InstantSource clock = InstantSource.system();
      try {
        return Optional.of(
            new Backups(ops, BackupVault.toRead(directory, clock), Journal.toRead(directory, clock))
                .kept(file));
      } catch (FileOpsException e) {
        // Once more, or not at all.
      }
    }
    return Optional.empty();
  }

  /** Reads a backup; empty if it is gone, or does not hold any more what was stored. */
  public Optional<byte[]> read(StoredBackup backup) {
    return read(backup.location())
        .filter(content -> Fingerprint.of(content).equals(backup.fingerprint()));
  }
}
