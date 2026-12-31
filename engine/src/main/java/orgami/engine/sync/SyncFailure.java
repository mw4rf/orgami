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
   * Files are in conflict from a merge or a rebase that the user has begun, and git left its marks
   * in them. Edit them, then {@code git add} them and conclude with {@code git commit} or {@code
   * git rebase --continue}; or give up with {@code git merge --abort} or {@code git rebase
   * --abort}. No synchronisation makes such a conflict.
   */
  CONFLICT,
  /** A merge, a rebase or the like is not concluded. Conclude it, or give it up. */
  UNFINISHED_OPERATION,
  /**
   * The merge would overwrite files that are changed or that git does not know, and changed
   * nothing: {@link SyncResult#blockingFiles}. Commit them or put them elsewhere, then synchronise
   * again.
   */
  LOCAL_CHANGES_IN_THE_WAY,
  /**
   * Both sides changed the same file and git cannot merge it by itself. Nothing was touched: {@link
   * SyncResult#needsChoice} has the versions, and {@link GitSync#resolve} takes the choices.
   */
  NEEDS_CHOICE,
  /**
   * Both sides changed names, links or the like in a way that has no choice between two files.
   * Nothing was touched. Merge in a terminal.
   */
  MERGE_BY_HAND,
  /**
   * Both sides have commits, and this git cannot merge them without touching a file. Nothing was
   * touched. Install git 2.38 or later, or merge in a terminal.
   */
  OLD_GIT,
  /**
   * Another program holds files that the merge would change: {@link SyncResult#blockingFiles}.
   * Nothing was touched. Save or close them there, then synchronise again.
   */
  HELD_BY_ANOTHER_PROGRAM,
  /**
   * A merge was cut short, and files may be there in part: {@link SyncResult#blockingFiles}. They
   * are not committed. Look at them; {@code git restore} brings back the last version of one, a
   * commit by hand keeps one as it is.
   */
  MERGE_CUT_SHORT,
  /** One of the sides has other commits than those looked at. Nothing was touched. Look again. */
  STALE,
  /** A file in conflict has no choice yet: {@link SyncResult#conflictedFiles}. */
  MISSING_CHOICE,
  /**
   * A merged text is too large for a file of the workspace, or has marks of a conflict that none of
   * its versions has: {@link SyncResult#conflictedFiles}. Take the whole file of one side.
   */
  CONTENT_REFUSED,
  /** The preferences ask for a dry run, in which no merge changes a file. */
  DRY_RUN,
  /**
   * The remote wants an authentication that cannot be given without a terminal, or refused the one
   * it was given. Do {@code git fetch} in a terminal once, or set up a credential helper or an
   * agent.
   */
  AUTHENTICATION,
  /** The remote does not answer, or is not a repository. Look at the network and at its address. */
  REMOTE_UNREACHABLE,
  /** The remote has commits that are not here. Synchronise again. */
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
