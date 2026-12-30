package orgami.engine.sync;

/**
 * Why a synchronisation stopped. Each constant says what the user has to do; after that, the
 * command can be given again. orgami repairs none of this by itself, save for a lock that its own
 * git left ({@link SyncResult#lock}).
 */
public enum SyncFailure {
  /** The program cannot be started. Install git, or its command line tools on macOS. */
  GIT_NOT_FOUND,
  /** The configured repository is no directory. Correct {@code git.repository}. */
  NO_DIRECTORY,
  /** The directory is no working tree of git. Correct {@code git.repository}, or create one. */
  NOT_A_REPOSITORY,
  /**
   * The directory is a part of a larger repository, which holds other things than the user named.
   * Set {@code git.repository} to the top directory of that repository if it is the one meant.
   */
  INSIDE_ANOTHER_REPOSITORY,
  /** No root of the workspace is in the repository, or around it. Correct the preferences. */
  OUTSIDE_WORKSPACE,
  /** A synchronisation of this repository is running. Wait for its end. */
  ALREADY_RUNNING,
  /** No branch is checked out. Check one out. */
  NO_BRANCH,
  /** The repository has no remote. Add one, and push the branch once with {@code -u}. */
  NO_REMOTE,
  /** The branch follows no branch of a remote, or one that is not there. Push it once with -u. */
  NO_UPSTREAM,
  /** The configuration of git makes a plain push a forced one. Change it, or push by hand. */
  FORCED_PUSH_CONFIGURED,
  /**
   * Files are in conflict: both sides changed them and git left its marks in them. Edit them, then
   * {@code git add} them and conclude with {@code git commit} or {@code git rebase --continue}; or
   * give up with {@code git merge --abort} or {@code git rebase --abort}.
   */
  CONFLICT,
  /** A merge, a rebase or the like is not concluded. Conclude it, or give it up. */
  UNFINISHED_OPERATION,
  /**
   * The pull would overwrite changes that are not committed, and changed nothing. Commit them, then
   * synchronise again.
   */
  LOCAL_CHANGES_IN_THE_WAY,
  /**
   * Both sides have commits and git is not told how to join them. Set {@code pull.rebase}, or
   * {@code pull.ff}, in the configuration of git.
   */
  DIVERGED,
  /**
   * The remote wants an authentication that cannot be given without a terminal, or refused the one
   * it was given. Do {@code git pull} in a terminal once, or set up a credential helper or an
   * agent.
   */
  AUTHENTICATION,
  /** The remote does not answer, or is not a repository. Look at the network and at its address. */
  REMOTE_UNREACHABLE,
  /** Somebody pushed since the pull. Synchronise again. */
  PUSH_REJECTED,
  /** The remote refuses the push by a rule of its own. Look at that rule. */
  PUSH_REFUSED_BY_REMOTE,
  /** Git does not know who commits. Set {@code user.name} and {@code user.email}. */
  IDENTITY_MISSING,
  /** The commit was refused, by a hook or for want of a signature. Commit in a terminal to see. */
  COMMIT_REFUSED,
  /** Another git works on the repository, or one left its lock file. End it, or remove the file. */
  LOCKED,
  /** Git took too long and was ended. Do the step in a terminal to see what it waits for. */
  TIMEOUT,
  /** The thread was interrupted and git was ended. */
  INTERRUPTED,
  /** The answer of git is too long or has another form than expected. Report it. */
  UNREADABLE_ANSWER,
  /** Any other failure, which the messages of git explain. */
  GIT_FAILED
}
