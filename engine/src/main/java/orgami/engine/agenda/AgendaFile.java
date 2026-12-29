package orgami.engine.agenda;

import java.util.List;
import orgami.engine.index.FileOutline;

/**
 * The dates of one file, found once and used for any period: what the agenda needs of a file.
 * Immutable, and a pure function of the outline, so that only the files that change are read again.
 *
 * <p>Entries that lists leave out ({@link orgami.engine.index.EntryInfo#hidden}) have none, and
 * nothing before the first headline counts.
 */
public final class AgendaFile {
  private final FileOutline outline;
  private final List<DateSource> sources;
  private final List<UnevaluatedDate> unevaluated;

  private AgendaFile(FileOutline outline, DateFinder dates) {
    this.outline = outline;
    this.sources = dates.sources();
    this.unevaluated = dates.unevaluated();
  }

  public static AgendaFile of(FileOutline outline) {
    return new AgendaFile(outline, new DateFinder(outline));
  }

  public FileOutline outline() {
    return outline;
  }

  /**
   * Returns the dates in the order in which Emacs collects them: deadlines, log records, scheduled
   * dates, ranges, timestamps, each in text order.
   */
  List<DateSource> sources() {
    return sources;
  }

  /** Returns the expressions of the diary, in the same order, lines last. */
  List<UnevaluatedDate> unevaluated() {
    return unevaluated;
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "AgendaFile[dates=" + sources.size() + "]";
  }
}
