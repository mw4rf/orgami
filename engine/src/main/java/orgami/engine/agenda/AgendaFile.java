package orgami.engine.agenda;

import java.util.List;
import orgami.engine.agenda.DateSource.Diary;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences.DiaryDateStyle;
import orgami.orgcore.text.Span;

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

  private AgendaFile(FileOutline outline, DateFinder dates) {
    this.outline = outline;
    this.sources = dates.sources();
  }

  public static AgendaFile of(FileOutline outline) {
    return new AgendaFile(outline, new DateFinder(outline));
  }

  public FileOutline outline() {
    return outline;
  }

  /**
   * Returns the dates in the order in which Emacs collects them: deadlines, log records, scheduled
   * dates, ranges, timestamps, lines of the diary, each in text order.
   */
  List<DateSource> sources() {
    return sources;
  }

  /** Returns how many expressions of the diary the agenda finds, read or not. */
  public int diaryExpressions() {
    return (int) sources.stream().filter(Diary.class::isInstance).count();
  }

  /** Returns the places of the expressions of the diary whose days only Emacs knows. */
  public List<Span> unreadDiaryExpressions(DiaryDateStyle style) {
    return sources.stream()
        .filter(source -> source instanceof Diary diary && diary.rule(style.order()).isEmpty())
        .map(DateSource::span)
        .toList();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "AgendaFile[dates=" + sources.size() + "]";
  }
}
