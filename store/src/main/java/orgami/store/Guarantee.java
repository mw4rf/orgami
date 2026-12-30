package orgami.store;

import java.nio.file.Path;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * What plan/SAFETY.md promises where files have POSIX permissions, and a system may not give. None
 * of them decides whether a file is whole: a file has its old or its new content everywhere.
 */
public enum Guarantee {
  /** Once a write is told as made, a power cut cannot bring the old content back. */
  WRITE_SURVIVES_POWER_CUT,
  /**
   * Who may read and write a file stays the same when it is replaced, and the files of orgami are
   * for their owner only. Missing on a volume without permissions and access lists, such as FAT.
   */
  PERMISSIONS_KEPT,
  /** A file that took the name of another is told from it, even with the same size and time. */
  FILE_IDENTITY;

  /**
   * What is missing on the system this program runs on, for these folders. Where the system is
   * Windows, their volumes are looked up: not for the JavaFX thread.
   */
  public static Set<Guarantee> missing(Collection<Path> folders) {
    return missing(new RealFileOps(), folders);
  }

  static Set<Guarantee> missing(FileOps ops, Collection<Path> folders) {
    if (ops.posix()) {
      return Set.of();
    }
    Set<Guarantee> missing = EnumSet.of(WRITE_SURVIVES_POWER_CUT, FILE_IDENTITY);
    if (!folders.stream().allMatch(folder -> keepsAccess(ops, folder))) {
      missing.add(PERMISSIONS_KEPT);
    }
    return missing;
  }

  /** What cannot be known is not promised. */
  private static boolean keepsAccess(FileOps ops, Path folder) {
    try {
      return ops.keepsAccess(folder);
    } catch (FileOpsException e) {
      return false;
    }
  }
}
