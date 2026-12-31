package orgami.app.session;

import orgami.engine.sync.SyncFailure;

/** What became of a version that the user wanted to mark. It never has the words. */
public sealed interface Marking {
  /** The version is made, and has its name. It goes to the remote with the next exchange. */
  record Marked() implements Marking {}

  /** Git was asked, and made none. */
  record Failed(SyncFailure reason) implements Marking {}

  /** Git was not asked: the preferences or an error of orgami stand in the way. */
  record NotStarted(SyncRecord.Reason reason) implements Marking {}

  /** Git was not asked: both sides have changed the same notes, and the user has not chosen yet. */
  record ConflictWaits() implements Marking {}

  /** Git is turned off, or the folder is still being read. */
  record NoGit() implements Marking {}
}
