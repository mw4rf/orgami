package orgami.engine.sync;

/** The steps of a synchronisation, in their order. */
public enum SyncStep {
  /** Looks at the repository, and refuses what a synchronisation could make worse. */
  STATUS,
  /** {@code git pull}, which merges or rebases as the user's configuration says. */
  PULL,
  /** {@code git add} of the changed files of the workspace, and of no other. */
  ADD,
  /** {@code git commit} of the same files, with the configured message. */
  COMMIT,
  /** {@code git push}. */
  PUSH
}
