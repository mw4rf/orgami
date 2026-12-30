package orgami.store;

import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.Set;

/**
 * What the file system says about one name, taken in a single look.
 *
 * @param type what the name designates
 * @param size size in bytes; meaningful for a {@link Type#FILE} only
 * @param modified last modification time, with the precision of the file system
 * @param identity identifies the file itself, whatever its name: it survives a rename and differs
 *     when another file takes the name. To compare for equality only. {@link #NO_IDENTITY} where
 *     the file system tells none, which then says nothing
 * @param permissions the permission bits; without POSIX, only whether the owner may write
 */
record FileStat(
    Type type, long size, Instant modified, String identity, Set<PosixFilePermission> permissions) {

  /** All files of Windows have it: equal ones do not make one file. */
  static final String NO_IDENTITY = "";

  /** What a name designates. */
  enum Type {
    FILE,
    DIRECTORY,
    SYMBOLIC_LINK,
    /** A pipe, a socket or a device. */
    OTHER
  }

  FileStat {
    permissions = Set.copyOf(permissions);
  }

  boolean hasIdentity() {
    return !identity.equals(NO_IDENTITY);
  }
}
