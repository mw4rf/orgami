package orgami.engine.git;

/** How a file differs from the last commit. */
public enum Uncommitted {
  MODIFIED,
  /** The last commit does not have it. A file that git is told to ignore is not one. */
  NEW,
  /** It is not there any more. */
  DELETED,
  /** A merge left it for the user to settle. */
  CONFLICT
}
