package orgami.app.session;

import java.nio.file.Path;
import orgami.store.WorkspaceFolder;

/** How the creation of a folder ended. */
public sealed interface FolderOutcome {
  /** The folder is there. */
  record Present(Path folder) implements FolderOutcome {}

  /** Nothing was looked at. */
  record NotStarted(ReportOutcome.Reason reason) implements FolderOutcome {}

  /** The preferences do not name it, or not any more: nothing was looked at. */
  record NotNamed() implements FolderOutcome {}

  /** The rules of {@link WorkspaceFolder} forbid it: nothing was created. */
  record Refused(WorkspaceFolder.Reason reason) implements FolderOutcome {}

  /** Something in the same folder has this name, or one that some systems take for the same. */
  record Taken() implements FolderOutcome {}

  /** It is not there, and was not to be created. */
  record Missing() implements FolderOutcome {}

  /** The file system failed. Folders on the way may have been created. */
  record Failed() implements FolderOutcome {}
}
