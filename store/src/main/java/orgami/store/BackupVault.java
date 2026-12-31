package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The previous contents of the Org files, kept whole in the application directory (plan/SAFETY.md
 * §8).
 *
 * <p>Layout: {@code backups/<SHA-256 of the path>/<sequence>-<time>-<size>-<SHA-256 of the
 * content>.bak}. A backup takes that name only once its content is flushed, so a file with such a
 * name is complete; {@link #read} checks it all the same.
 *
 * <p>Files are designated by their absolute path with symbolic links resolved: the same file under
 * two paths would have two sets of backups.
 *
 * <p>No message ever holds content.
 */
final class BackupVault {
  /** The result of {@link #store}: the {@link Backup}, or why the workspace is read-only. */
  sealed interface Stored permits Backup, ReadOnly {}

  /**
   * What a removal of old backups did.
   *
   * @param removed how many backups were removed
   * @param failures why others that should have been could not be; paths only
   */
  record Pruned(int removed, List<String> failures) {}

  private static final Pattern NAME =
      Pattern.compile("([0-9]{8,18})-([0-9]{8}T[0-9]{9}Z)-([0-9]{1,18})-([0-9a-f]{64})\\.bak");
  private static final Pattern KEY = Pattern.compile("[0-9a-f]{64}");
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmssSSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

  private final SafetyDirectory directory;
  private final FileOps ops;
  private final Path root;
  private final InstantSource clock;

  private BackupVault(SafetyDirectory directory, InstantSource clock) {
    this.directory = directory;
    this.ops = directory.ops();
    this.root = directory.resolve("backups");
    this.clock = clock;
  }

  /** Opens the vault, created if needed. If that fails, the directory says it is read-only. */
  static BackupVault open(SafetyDirectory directory, InstantSource clock) {
    BackupVault vault = new BackupVault(directory, clock);
    try {
      directory.ensure(vault.root);
      directory.requireWritable(vault.root);
    } catch (FileOpsException e) {
      directory.refuse(ReadOnly.Part.BACKUPS, e.getMessage());
    }
    return vault;
  }

  /** The vault for {@link #list}, {@link #find} and {@link #read} only: nothing is created. */
  static BackupVault toRead(SafetyDirectory directory, InstantSource clock) {
    return new BackupVault(directory, clock);
  }

  static String key(Path file) {
    if (!file.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path: " + file);
    }
    return Fingerprint.of(file.toString().getBytes(StandardCharsets.UTF_8)).sha256();
  }

  private Path directoryOf(Path file) {
    return root.resolve(key(file));
  }

  /**
   * Keeps this content of the file. A {@link Backup} is complete and flushed: nothing but its
   * removal can lose it. Without one, the file must not be written.
   */
  Stored store(Path file, byte[] content) {
    Path target = directoryOf(file);
    if (directory.readOnly().isPresent()) {
      return directory.readOnly().get();
    }
    try {
      directory.ensure(target);
      List<Backup> present = backupsIn(target);
      long sequence = present.isEmpty() ? 1 : present.getLast().sequence() + 1;
      Instant time = clock.instant().truncatedTo(ChronoUnit.MILLIS);
      Fingerprint fingerprint = Fingerprint.of(content);
      String name =
          String.format(
              Locale.ROOT,
              "%08d-%s-%d-%s.bak",
              sequence,
              TIME.format(time),
              fingerprint.size(),
              fingerprint.sha256());
      Backup backup = new Backup(target.resolve(name), sequence, time, fingerprint);
      write(backup.location(), content);
      return backup;
    } catch (FileOpsException e) {
      return directory.refuse(ReadOnly.Part.BACKUPS, e.getMessage());
    }
  }

  /** After a failure, the temp file stays for the next recovery if it cannot be deleted now. */
  private void write(Path location, byte[] content) throws FileOpsException {
    Path temp = TempFileName.nextTo(location);
    try {
      ops.create(temp);
      ops.append(temp, content);
      ops.force(temp);
      ops.move(temp, location);
      ops.forceDirectory(location.getParent());
    } catch (FileOpsException e) {
      try {
        ops.delete(temp);
      } catch (FileOpsException again) {
        e.addSuppressed(again);
      }
      throw e;
    }
  }

  /** Lists the backups of a file, the oldest first. */
  List<Backup> list(Path file) throws FileOpsException {
    try {
      return backupsIn(directoryOf(file));
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return List.of();
      }
      throw e;
    }
  }

  /** Finds the newest backup of a file that holds this content. */
  Optional<Backup> find(Path file, Fingerprint fingerprint) throws FileOpsException {
    return list(file).reversed().stream()
        .filter(backup -> backup.fingerprint().equals(fingerprint))
        .findFirst();
  }

  /** Reads a backup, and fails if it no longer holds what was stored. */
  byte[] read(Backup backup) throws FileOpsException {
    byte[] content = ops.read(backup.location());
    if (!Fingerprint.of(content).equals(backup.fingerprint())) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "read", backup.location(), "the backup is damaged");
    }
    return content;
  }

  /** Removes the backups of one file that the settings let go. */
  Pruned prune(Path file, Retention retention) {
    return prune(List.of(directoryOf(file)), retention);
  }

  /** Removes the backups of all files that the settings let go. To be called after a recovery. */
  Pruned prune(Retention retention) {
    try {
      return prune(directories(), retention);
    } catch (FileOpsException e) {
      return new Pruned(0, List.of(e.getMessage()));
    }
  }

  /** Does so for some of the {@link #directories} only. */
  Pruned prune(List<Path> directories, Retention retention) {
    // To the millisecond, like the time of a backup, which must not look older than it is.
    Instant limit =
        clock.instant().truncatedTo(ChronoUnit.MILLIS).minus(Duration.ofDays(retention.keepDays()));
    int kept = Math.max(1, retention.keepCount());
    int removed = 0;
    List<String> failures = new ArrayList<>();
    for (Path bucket : directories) {
      try {
        List<Backup> backups = backupsIn(bucket);
        for (Backup backup : backups.subList(0, Math.max(0, backups.size() - kept))) {
          if (backup.time().isBefore(limit)) {
            ops.delete(backup.location());
            removed++;
          }
        }
      } catch (FileOpsException e) {
        if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
          failures.add(e.getMessage());
        }
      }
    }
    return new Pruned(removed, List.copyOf(failures));
  }

  /** The directories that hold the backups, one per file ever written. */
  List<Path> directories() throws FileOpsException {
    return ops.list(root).stream()
        .filter(path -> KEY.matcher(path.getFileName().toString()).matches())
        .toList();
  }

  private List<Backup> backupsIn(Path bucket) throws FileOpsException {
    return ops.list(bucket).stream()
        .flatMap(path -> parse(path).stream())
        .sorted(Comparator.comparingLong(Backup::sequence))
        .toList();
  }

  /** Reads the name; whatever is not a backup of ours is left out, and so never removed. */
  private static Optional<Backup> parse(Path path) {
    Matcher name = NAME.matcher(path.getFileName().toString());
    if (!name.matches()) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          new Backup(
              path,
              Long.parseLong(name.group(1)),
              TIME.parse(name.group(2), Instant::from),
              new Fingerprint(Long.parseLong(name.group(3)), name.group(4))));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }
}
