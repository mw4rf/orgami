package orgami.engine.agenda;

import java.util.List;
import orgami.engine.agenda.DateSource.Diary;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.DiaryDateStyle;
import orgami.orgcore.text.Span;

/**
 * The dates of one file, found once and used for any period: what the agenda needs of a file.
 * Immutable, and a pure function of the outline and the preferences, so that only the files that
 * change are read again.
 *
 * <p>Entries that lists leave out ({@link orgami.engine.index.EntryInfo#hidden}) have none, and
 * nothing before the first headline counts.
 */
public final class AgendaFile {
  private final FileOutline outline;
  private final List<DateSource> sources;

  /** The dates with the inactive ones, which may change what is a range. */
  private final List<DateSource> withInactive;

  private AgendaFile(FileOutline outline, List<DateSource> sources, List<DateSource> withInactive) {
    this.outline = outline;
    this.sources = sources;
    this.withInactive = withInactive;
  }

  /**
   * @param preferences those of the agendas made of it, which may leave the inactive timestamps
   *     out: they say whether a title may give a time, and whether inactive timestamps are dates
   */
  public static AgendaFile of(FileOutline outline, AgendaPreferences preferences) {
    boolean headline = preferences.timeInHeadline();
    List<DateSource> sources = new DateFinder(outline, headline, false).sources();
    return new AgendaFile(
        outline,
        sources,
        preferences.inactiveTimestamps()
            ? new DateFinder(outline, headline, true).sources()
            : sources);
  }

  public FileOutline outline() {
    return outline;
  }

  /**
   * Returns the dates in the order in which Emacs collects them: deadlines, log records, scheduled
   * dates, ranges, timestamps, lines of the diary, each in text order.
   *
   * @param inactive whether inactive timestamps are among them, if the object was made with them
   */
  List<DateSource> sources(boolean inactive) {
    return inactive ? withInactive : sources;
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
