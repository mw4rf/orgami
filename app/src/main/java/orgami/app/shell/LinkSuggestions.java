package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import orgami.app.links.PlaceNames;
import orgami.app.model.FileNames;
import orgami.app.note.CompletionSource;
import orgami.app.note.CompletionSource.Suggestion;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.LinkCompletion;
import orgami.engine.notes.Note;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePreferences;

/**
 * What is offered after the two brackets of a link that is typed: the notes, and the headings after
 * a star. A suggestion is written by {@link LinkActions#write}, as the commands Link to Note and
 * Insert Link do. What the files have is read once for each state of them, in the background.
 */
final class LinkSuggestions {
  /** After it there are only headings, as in the question of Insert Link. */
  private static final String HEADINGS = "*";

  private final Supplier<SessionState> state;
  private final LinkActions links;

  private record Known<T>(WorkspaceContent content, NotePreferences preferences, T value) {}

  /** The last ones that were read; other threads see them, and at worst read them again. */
  private volatile Known<List<Note>> notes;

  private volatile Known<LinkCompletion> places;

  LinkSuggestions(Supplier<SessionState> state, LinkActions links) {
    this.state = state;
    this.links = links;
  }

  /**
   * The notes whose title or path has each word that is typed, as in the question of Link to Note.
   * Without a folder of notes every file is one.
   */
  CompletionSource notes() {
    return (_, typed) -> {
      if (typed.strip().startsWith(HEADINGS)) {
        return _ -> List.of();
      }
      SessionState now = state.get();
      WorkspaceContent content = now.content();
      return limit ->
          NotebookActions.matching(
                  typed,
                  notes(content, now.preferences().notes()),
                  content.roots(),
                  FileNames.SEPARATOR)
              .limit(limit)
              .map(note ->
                  suggestion(
                      note.title(),
                      FileNames.of(content.roots(), note.file()),
                      note.file(),
                      Optional.empty()))
              .toList();
    };
  }

  private List<Note> notes(WorkspaceContent content, NotePreferences preferences) {
    Known<List<Note>> known = notes;
    if (known == null || known.content() != content || !known.preferences().equals(preferences)) {
      List<Path> roots = content.roots();
      List<Note> all =
          Notes.folders(roots, preferences).isEmpty()
              ? Notes.list(content.index(), roots, content::isArchive)
              : Notes.list(content.index(), roots, preferences, content::isArchive);
      known = new Known<>(content, preferences, all);
      notes = known;
    }
    return known.value();
  }

  /** The headings of all files whose title has what is typed after a star. */
  CompletionSource headings() {
    return (passage, typed) -> {
      if (!typed.strip().startsWith(HEADINGS)) {
        return _ -> List.of();
      }
      SessionState now = state.get();
      WorkspaceContent content = now.content();
      return limit ->
          places(content, now.preferences().notes())
              .candidates(typed, passage.path(), limit)
              .stream()
              .map(place ->
                  suggestion(
                      PlaceNames.name(place.file(), place.entry(), content),
                      PlaceNames.place(place.file(), place.entry(), content),
                      place.file(),
                      place.entry()))
              .toList();
    };
  }

  private LinkCompletion places(WorkspaceContent content, NotePreferences preferences) {
    Known<LinkCompletion> known = places;
    if (known == null || known.content() != content) {
      known =
          new Known<>(content, preferences, LinkCompletion.of(content.index(), content.roots()));
      places = known;
    }
    return known.value();
  }

  private Suggestion suggestion(String name, String where, Path file, Optional<EntryInfo> entry) {
    return new Suggestion(
        name,
        where,
        (passage, unsaved, place) -> links.write(passage, unsaved, file, entry, "", place));
  }
}
