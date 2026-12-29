package orgami.app.session;

import java.nio.file.Path;
import orgami.store.ExportFile;

/** How an export of a report ended. No text of an entry is in it. */
public sealed interface ReportOutcome {
  /** The file has the report. */
  record Exported(Path file) implements ReportOutcome {}

  /** Nothing was looked at. */
  record NotStarted(Reason reason) implements ReportOutcome {}

  /** The rules of {@link ExportFile} forbid the file, which is as it was. */
  record Refused(Path file, ExportFile.Reason reason) implements ReportOutcome {}

  /**
   * The file system failed.
   *
   * @param certain whether the file is as it was; it may also have the report otherwise
   */
  record Failed(Path file, boolean certain) implements ReportOutcome {}

  /** Why an export is not started. */
  enum Reason {
    /** No folder is open, or the application ends. */
    CLOSED,
    DRY_RUN,
    INVALID_PREFERENCES,
    /**
     * The file would be among those of orgami itself: its preferences, its backups, its journal.
     */
    OWN_FOLDER,
    /** Git may be working on the file. */
    SYNCHRONISING,
    /** A programming error; the log has its kind. */
    DEFECT
  }
}
