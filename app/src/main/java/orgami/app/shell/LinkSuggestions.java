package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import orgami.app.i18n.Messages;
import orgami.app.links.DayChoices;
import orgami.app.links.PlaceNames;
import orgami.app.model.DateWords;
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
 * What is offered after the two brackets of a link that is typed: the notes, the days, and the
 * headings after a star. A suggestion is written by {@link LinkActions#write}, as the commands Link
 * to Note and Insert Link do. What the files have is read once for each state of them, in the
 * background.
 */
final class LinkSuggestions {
  /** After it there are only headings, as in the question of Insert Link. */
  private static final String HEADINGS = "*";

  /** How many days there are at most: they must not hide the notes. */
  private static final int DAYS = 2;

  /** One letter begins too many of their names. */
  private static final int SHORTEST_DAY = 2;

  private final Messages messages;
  private final Supplier<SessionState> state;
  private final LinkActions links;

  private record Known<T>(WorkspaceContent content, NotePreferences preferences, T value) {}

  /** The last ones that were read; other threads see them, and at worst read them again. */
  private volatile Known<List<Note>> notes;

  private volatile Known<LinkCompletion> places;

  LinkSuggestions(Messages messages, Supplier<SessionState> state, LinkActions links) {
    this.messages = messages;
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

  /**
   * The day that is typed: today, tomorrow, yesterday, a weekday, in English or in the language of
   * the interface, or a date in figures.
   */
  CompletionSource days() {
    return days(true);
  }

  /** The days whose word is begun only: a note is more likely to be meant. */
  CompletionSource begunDays() {
    return days(false);
  }

  private CompletionSource days(boolean whole) {
    return (_, typed) -> {
      String text = typed.strip();
      if (text.length() < SHORTEST_DAY || text.startsWith(HEADINGS)) {
        return _ -> List.of();
      }
      LocalDate today = state.get().today();
      return limit ->
          DayChoices.of(messages, today).candidates(text).stream()
              // It begins with what is typed: with as many letters, it is the same.
              .filter(day ->
                  whole == day.word().filter(word -> word.length() > text.length()).isEmpty())
              .limit(Math.min(limit, DAYS))
              .map(day ->
                  new Suggestion(
                      new DateWords(messages, today).full(day.day()),
                      messages.text("editor.completion.day"),
                      (passage, unsaved, place) -> links.write(passage, unsaved, day.day(), place)))
              .toList();
    };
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
