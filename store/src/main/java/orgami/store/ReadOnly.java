package orgami.store;

/**
 * Why nothing can be written in the workspace: no backup or no journal, no write (plan/SAFETY.md
 * §9).
 *
 * @param part what failed
 * @param reason how; holds paths, never content
 */
record ReadOnly(Part part, String reason) implements BackupVault.Stored, Journal.Begun {
  /** What the store keeps in the application directory. */
  enum Part {
    BACKUPS,
    JOURNAL
  }
}
