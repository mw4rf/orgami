package orgami.engine.sync;

/** The steps of a synchronisation, in their order. */
public enum SyncStep {
  /** Looks at the repository, and refuses what a synchronisation could make worse. */
  STATUS,
  /** {@code git add} of the changed files of the workspace, and of no other. */
  ADD,
  /** {@code git commit} of the same files, with the configured message. */
  COMMIT,
  /** {@code git fetch}: receives the commits of the remote and changes no file. */
  FETCH,
  /** Merges both sides without touching a file, and tells which files that would change. */
  REHEARSE,
  /** Moves the branch and the files to the merged tree, by a fast-forward whatever it is. */
  MERGE,
  /** {@code git push}. */
  PUSH
}
