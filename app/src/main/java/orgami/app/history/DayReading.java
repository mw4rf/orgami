package orgami.app.history;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.app.session.HistoryAccess;
import orgami.app.session.SessionState;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.ChangedNote;
import orgami.engine.history.DayChanges;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.NotePlace;
import orgami.engine.history.VersionId;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.settings.SettingsReader;
import orgami.store.WorkspaceSettings;

/**
 * One reading of what was changed on a day, from the repositories that the folders of the workspace
 * are in. It reads once, in the background; {@link #close} ends it from any thread. It writes
 * nothing.
 */
final class DayReading implements AutoCloseable {
  /**
   * What an answer depends on, but for the names of the files. A day that has the same one has the
   * same answer.
   *
   * @param heads the commit that each repository is at, by its top
   */
  private record Key(
      LocalDate day, Map<Path, String> heads, Preferences preferences, List<Path> roots) {}

  /**
   * @param former the file that a renamed note was
   * @param title the one that it had, if it was deleted or if there is no such note now
   * @param summary empty if a version is no text, or if its text is the same
   */
  record Note(
      ChangedNote.Kind kind,
      Optional<Path> former,
      Optional<String> title,
      Optional<NoteChanges.Summary> summary,
      ChangedDay.Target target) {
    @Override
    public String toString() {
      return "Note[" + kind + "]";
    }
  }

  /**
   * @param title that of the entry, as in the file
   * @param noteTitle as {@link Note#title}
   */
  record Done(String title, Optional<String> noteTitle, ChangedDay.Target target) {
    @Override
    public String toString() {
      return "Done[" + target + "]";
    }
  }

  /** What the repositories say of a day, without the words. */
  static final class Found {
    private final Key key;
    private final List<Note> notes = new ArrayList<>();
    private final List<Done> done = new ArrayList<>();
    private int moreNotes;
    private int moreDone;

    private Found(Key key) {
      this.key = key;
    }

    LocalDate day() {
      return key.day();
    }

    List<Note> notes() {
      return notes;
    }

    List<Done> done() {
      return done;
    }

    int moreNotes() {
      return moreNotes;
    }

    int moreDone() {
      return moreDone;
    }
  }

  private final LocalDate day;
  private final ZoneId zone;
  private final SessionState state;
  private final HistoryAccess access;
  private final SettingsReader settings;
  private final Map<Path, Repository> repositories = new LinkedHashMap<>();
  private Runnable ending = () -> {};
  private boolean closed;

  DayReading(LocalDate day, ZoneId zone, SessionState state, HistoryAccess access) {
    this.day = day;
    this.zone = zone;
    this.state = state;
    this.access = access;
    this.settings = new SettingsReader(state.preferences());
  }

  LocalDate day() {
    return day;
  }

  SessionState state() {
    return state;
  }

  /**
   * Reads the day. Without a repository, or without git, nothing was changed.
   *
   * @param known what was found before, which is given again if no commit was made since
   * @throws GitException as {@code INTERRUPTED} if it was closed; if git gives no answer otherwise
   */
  Found read(Optional<Found> known) throws GitException {
    try {
      Map<Path, String> heads = new LinkedHashMap<>();
      for (Path root : state.content().roots()) {
        requireOpen();
        if (Repository.find(access.git(), root) instanceof Repository.Search.Found(var one)
            && take(one)) {
          one.head().ifPresent(head -> heads.put(one.top(), head));
        }
      }
      Key key = new Key(day, heads, state.preferences(), state.content().roots());
      if (known.filter(before -> before.key.equals(key)).isPresent()) {
        return known.get();
      }
      Found found = new Found(key);
      for (Path top : heads.keySet()) {
        add(found, repositories.get(top));
      }
      return found;
    } finally {
      close();
    }
  }

  private void add(Found found, Repository repository) throws GitException {
    requireOpen();
    DayChanges changes = DayChanges.of(repository, day, zone, workspace(), settings, this::endWith);
    int limit = state.preferences().links().shown();
    for (ChangedNote note : changes.notes()) {
      requireOpen();
      if (found.notes.size() == limit) {
        found.moreNotes++;
        continue;
      }
      NotePlace.InCommit last = (NotePlace.InCommit) changes.last(note);
      found.notes.add(
          new Note(
              note.kind(),
              note.formerFile(),
              title(repository, note, last),
              note.changes().filter(all -> !all.isEmpty()).map(NoteChanges::summary),
              target(repository, note, last, new Sight.Nothing())));
    }
    for (DayChanges.DoneEntry entry : changes.done()) {
      requireOpen();
      if (found.done.size() == limit) {
        found.moreDone++;
        continue;
      }
      NotePlace.InCommit last = (NotePlace.InCommit) entry.note().after();
      found.done.add(
          new Done(
              entry.title(),
              title(repository, entry.note(), last),
              target(repository, entry.note(), last, new Sight.Range(entry.heading()))));
    }
  }

  private static ChangedDay.Target target(
      Repository repository, ChangedNote note, NotePlace.InCommit last, Sight sight) {
    // In the tree without a file, no note has a text.
    VersionId.Commit before =
        note.before() instanceof NotePlace.InCommit(String commit, String path)
            ? new VersionId.Commit(commit, path)
            : new VersionId.Commit(repository.objectFormat().emptyTree(), last.path());
    return new ChangedDay.Target(
        repository.top(),
        note.file(),
        note.kind() == ChangedNote.Kind.DELETED,
        new VersionId.Commit(last.commit(), last.path()),
        new Against.Given(before),
        sight);
  }

  /** The title of a note that is not there now, in a version of it. */
  private Optional<String> title(
      Repository repository, ChangedNote note, NotePlace.InCommit version) throws GitException {
    boolean isThere =
        note.kind() != ChangedNote.Kind.DELETED && state.content().outline(note.file()).isPresent();
    if (isThere
        || !(repository.text(version.commit(), version.path())
            instanceof TextContent.Found(var text))) {
      return Optional.empty();
    }
    return Optional.of(Notes.title(FileOutline.of(settings.read(note.file(), text))));
  }

  private WorkspaceSettings workspace() {
    WorkspacePreferences wanted = state.preferences().workspace();
    return new WorkspaceSettings(
        state.content().roots(),
        wanted.include(),
        wanted.exclude(),
        wanted.archives(),
        wanted.maxFileSizeKb() * 1024L);
  }

  private synchronized void requireOpen() throws GitException {
    if (closed) {
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
  }

  /** Keeps a repository until the end; returns whether it is another one than those before. */
  private synchronized boolean take(Repository one) {
    if (closed || repositories.containsKey(one.top())) {
      one.close();
      return false;
    }
    repositories.put(one.top(), one);
    return true;
  }

  private synchronized void endWith(Runnable end) {
    ending = end;
    if (closed) {
      end.run();
    }
  }

  /** Ends the reading. Nothing is read afterwards. */
  @Override
  public synchronized void close() {
    closed = true;
    ending.run();
    repositories.values().forEach(Repository::close);
  }
}
