package orgami.app.links;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.links.Backlinks;
import orgami.engine.links.LinkIndex;
import orgami.engine.links.LinkResolver;
import orgami.engine.links.LinkedDays;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePreferences;

/**
 * What the links of a workspace can lead to, as the window needs it. It is made in the background
 * and only when it is asked for; of the files that have not changed since, nothing is read again.
 * Used on the JavaFX Application Thread.
 */
public final class WorkspaceLinks {
  private final Path home;
  private final Supplier<NotePreferences> preferences;

  /** The last index that was made. */
  private LinkIndex index = LinkIndex.EMPTY;

  /** What was found last, for the files that do not change. */
  private Backlinks backlinks = Backlinks.EMPTY;

  private InnerLinks inner = InnerLinks.NONE;

  private record Linked(LinkIndex index, Backlinks backlinks, InnerLinks inner) {}

  /** An answer with the index that it was made with. */
  private record Answered<T>(LinkIndex index, T answer) {}

  /**
   * @param home what {@code ~} stands for in the path of a link
   * @param preferences say where the notes are that links can name
   */
  public WorkspaceLinks(Path home, Supplier<NotePreferences> preferences) {
    this.home = home;
    this.preferences = preferences;
  }

  /** Returns the folders whose files links can name, as the preferences are now. */
  public List<Path> noteFolders(WorkspaceContent content) {
    return Notes.folders(content.roots(), preferences.get());
  }

  /** Returns what the preferences say now of the notes and the days that links can name. */
  public NotePreferences notes() {
    return preferences.get();
  }

  /** Returns the days that links can name, as the preferences are now. */
  public LinkedDays days(WorkspaceContent content) {
    return LinkedDays.of(preferences.get(), content.roots());
  }

  private LinkResolver resolver(
      LinkIndex of, WorkspaceContent content, List<Path> folders, LinkedDays days) {
    return new LinkResolver(
        of,
        content.roots(),
        home,
        file -> folders.stream().anyMatch(file::startsWith) && !content.isArchive(file),
        days);
  }

  /**
   * Asks something of the links of a state of the files.
   *
   * @param slot drops an earlier question of the same place of the window
   * @param work runs in the background
   */
  public <T> void ask(
      Background.Slot slot,
      WorkspaceContent content,
      Function<LinkResolver, T> work,
      Consumer<T> then,
      Consumer<Throwable> failed) {
    LinkIndex before = index;
    List<Path> folders = noteFolders(content);
    LinkedDays days = days(content);
    slot.submit(
        () -> {
          LinkIndex now =
              before.workspace() == content.index() ? before : before.update(content.index());
          return new Answered<>(now, work.apply(resolver(now, content, folders, days)));
        },
        found -> {
          index = found.index();
          then.accept(found.answer());
        },
        failed);
  }

  /**
   * Finds what links to what in a state of the files. As long as no file has a link to an entry or
   * to a file, no index is made.
   *
   * @param slot drops what was asked for an earlier state
   */
  public void find(
      Background.Slot slot,
      WorkspaceContent content,
      Consumer<Backlinks> then,
      Consumer<Throwable> failed) {
    LinkIndex before = index;
    Backlinks known = backlinks;
    InnerLinks looked = inner;
    List<Path> folders = noteFolders(content);
    LinkedDays days = days(content);
    slot.submit(
        () -> find(content, folders, days, before, known, looked),
        found -> {
          index = found.index();
          backlinks = found.backlinks();
          inner = found.inner();
          then.accept(backlinks);
        },
        failed);
  }

  private Linked find(
      WorkspaceContent content,
      List<Path> folders,
      LinkedDays days,
      LinkIndex before,
      Backlinks known,
      InnerLinks looked) {
    InnerLinks now = looked.update(content.index().files());
    if (!now.any()) {
      return new Linked(before, Backlinks.EMPTY, now);
    }
    LinkIndex changed =
        before.workspace() == content.index() ? before : before.update(content.index());
    return new Linked(changed, known.update(resolver(changed, content, folders, days)), now);
  }
}
