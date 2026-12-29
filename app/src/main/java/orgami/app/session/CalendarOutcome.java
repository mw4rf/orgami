package orgami.app.session;

import java.nio.file.Path;
import orgami.engine.query.QueryError;
import orgami.store.ExportFile;

/** How an export of the calendar ended. No text of an entry is in it. */
public sealed interface CalendarOutcome {
  /**
   * The file has the calendar.
   *
   * @param events how many events it has
   * @param unevaluated how many diary expressions are not in it
   */
  record Exported(Path file, int events, int unevaluated) implements CalendarOutcome {}

  /** Nothing was looked at. */
  record NotStarted(Reason reason) implements CalendarOutcome {}

  /** {@code ical.include} is not a query. */
  record InvalidQuery(QueryError error) implements CalendarOutcome {}

  /** The rules of {@link ExportFile} forbid the file, which is as it was. */
  record Refused(Path file, ExportFile.Reason reason) implements CalendarOutcome {}

  /**
   * The file system failed.
   *
   * @param certain whether the file is as it was; it may also have the calendar otherwise
   */
  record Failed(Path file, boolean certain) implements CalendarOutcome {}

  /** Why an export is not started. */
  enum Reason {
    /** No folder is open, or the application ends. */
    CLOSED,
    DRY_RUN,
    INVALID_PREFERENCES,
    /** {@code ical.output} is not the whole path of a file. */
    INCOMPLETE_PATH,
    /** Git may be working on the file. */
    SYNCHRONISING,
    /** A programming error; the log has its kind. */
    DEFECT
  }
}
