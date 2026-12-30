package orgami.store;

import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The names of the transient files the store creates next to Org files: {@code .orgami-<32
 * hexadecimal digits>.tmp}.
 *
 * <p>Hidden and without the {@code .org} suffix, such a file is no agenda file and does not open in
 * Org mode; it has the form of no Emacs backup, auto-save or lock file. It does not repeat the name
 * of the target, so that it is never too long. The random part makes a collision with another
 * process or with a leftover practically impossible, and the whole pattern lets a leftover be
 * recognised as ours.
 */
final class TempFileName {
  private static final Pattern PATTERN = Pattern.compile("\\.orgami-[0-9a-f]{32}\\.tmp");

  private TempFileName() {}

  /** Returns a new name in the directory of {@code target}. */
  static Path nextTo(Path target) {
    String random = UUID.randomUUID().toString().replace("-", "");
    return target.resolveSibling(".orgami-" + random + ".tmp");
  }

  /** The same with a name that can be found again: the folders of a transaction. */
  static Path nextTo(Path target, UUID transaction) {
    return target.resolveSibling(".orgami-" + transaction.toString().replace("-", "") + ".tmp");
  }

  /** Tells whether the last element of the path is a name given by {@code nextTo}. */
  static boolean matches(Path path) {
    Path name = path.getFileName();
    return name != null && PATTERN.matcher(name.toString()).matches();
  }
}
