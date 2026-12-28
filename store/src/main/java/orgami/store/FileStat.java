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
 *     when another file takes the name. To compare for equality only.
 * @param permissions the permission bits
 */
record FileStat(
    Type type, long size, Instant modified, String identity, Set<PosixFilePermission> permissions) {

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
}
