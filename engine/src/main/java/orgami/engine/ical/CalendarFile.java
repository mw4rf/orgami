package orgami.engine.ical;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import orgami.store.ExportFile;
import orgami.store.WorkspaceSnapshot;

/**
 * The file that the export writes. {@link ExportFile} decides whether it may: only a file that
 * starts with {@link CalendarExport#MARKER}, byte for byte, is replaced.
 */
public final class CalendarFile {
  private final ExportFile file;

  /**
   * @throws IllegalArgumentException if the path is not absolute or names no file
   */
  public CalendarFile(Path path) {
    this.file = new ExportFile(path, CalendarExport.MARKER.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Writes a calendar, if the place allows it.
   *
   * @param workspace the files as they were last loaded, none of which is ever written
   */
  public ExportFile.Outcome write(CalendarExport.Calendar calendar, WorkspaceSnapshot workspace) {
    return file.write(calendar.text().getBytes(StandardCharsets.UTF_8), workspace);
  }
}
