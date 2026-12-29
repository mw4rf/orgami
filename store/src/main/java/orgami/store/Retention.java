package orgami.store;

/**
 * How long backups are kept (plan/CONFIG.md §11). A backup is removed only if both settings let it
 * go: it is older than {@code keepDays} and {@code keepCount} newer ones of the same file exist.
 * The newest backup of a file is never removed, whatever the settings.
 *
 * @param keepDays every backup at most this old is kept
 * @param keepCount this many newest backups of each file are kept
 */
public record Retention(int keepDays, int keepCount) {
  /**
   * @throws IllegalArgumentException if a number is negative
   */
  public Retention {
    if (keepDays < 0 || keepCount < 0) {
      throw new IllegalArgumentException("negative retention");
    }
  }
}
