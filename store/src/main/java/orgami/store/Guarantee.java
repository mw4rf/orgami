package orgami.store;

import java.util.EnumSet;
import java.util.Set;

/**
 * What plan/SAFETY.md promises where files have POSIX permissions, and a system may not give. None
 * of them decides whether a file is whole: a file has its old or its new content everywhere.
 */
public enum Guarantee {
  /** Once a write is told as made, a power cut cannot bring the old content back. */
  WRITE_SURVIVES_POWER_CUT,
  /** A file that is replaced keeps its permissions; those of orgami are for their owner only. */
  PERMISSIONS_KEPT,
  /** A file that took the name of another is told from it, even with the same size and time. */
  FILE_IDENTITY;

  /** What is missing on the system this program runs on. */
  public static Set<Guarantee> missing() {
    return missing(new RealFileOps());
  }

  static Set<Guarantee> missing(FileOps ops) {
    return ops.posix() ? Set.of() : EnumSet.allOf(Guarantee.class);
  }
}
