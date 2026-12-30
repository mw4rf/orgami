package orgami.app.write;

import orgami.store.FilePreview;
import orgami.store.FileResult;

/** What became of a {@link orgami.store.FileCommand}. */
public sealed interface FilesOutcome {
  /** The coordinator has answered. What was done is one step to undo. */
  record Finished(FileResult result) implements FilesOutcome {}

  /** The preferences want no write: this is what the command would do. */
  record Rehearsed(FilePreview preview) implements FilesOutcome {}

  /** The command was not even tried. */
  record Blocked(Outcome.Obstacle obstacle) implements FilesOutcome {}
}
