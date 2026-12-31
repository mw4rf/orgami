package orgami.app.links;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.FileNames;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.LinkWriter;
import orgami.engine.links.LinkedDays;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.NotePreferences;

/**
 * What the entries and the files that links are about are called in the window. An object of this
 * class names them where pages are listed, in one state of the files. Immutable.
 */
public final class PlaceNames {
  private static final String STEP = " › ";

  private final WorkspaceContent content;
  private final Optional<Days> days;

  private record Days(LinkedDays notes, DateWords words) {}

  private PlaceNames(WorkspaceContent content, Optional<Days> days) {
    this.content = content;
    this.days = days;
  }

  /** Every file has its title, whatever it says. */
  public static PlaceNames titles(WorkspaceContent content) {
    return new PlaceNames(content, Optional.empty());
  }

  /**
   * The note of a day whose title is only the date is named in words: Journal of 12 January. So is
   * the heading of a day in the date tree of the notes.
   */
  public static PlaceNames ofDays(
      WorkspaceContent content, NotePreferences preferences, LocalDate today, Messages messages) {
    return new PlaceNames(
        content,
        Optional.of(
            new Days(LinkedDays.of(preferences, content.roots()), new DateWords(messages, today))));
  }

  public static PlaceNames ofDays(SessionState state, Messages messages) {
    return ofDays(state.content(), state.preferences().notes(), state.today(), messages);
  }

  /** Returns the title of an entry, with what is shown of its links, or the name of a file. */
  public String name(Path file, Optional<EntryInfo> entry) {
    return entry
        .map(this::name)
        .or(() -> content.outline(file).map(this::name))
        .orElseGet(() -> file.getFileName().toString());
  }

  private String name(EntryInfo entry) {
    String title = LinkWriter.description(entry);
    return days.flatMap(known ->
            known
                .notes()
                .ofHeading(entry)
                .filter(day -> known.words().isOnlyDate(title, day))
                .map(known.words()::journal))
        .orElse(title);
  }

  /** Returns the name of a file. */
  public String name(FileOutline file) {
    String title = Notes.title(file);
    // A date has figures, and most titles have none: only a few files are looked at.
    return days.filter(_ -> title.chars().anyMatch(Character::isDigit))
        .flatMap(known ->
            known
                .notes()
                .ofFile(file.file().path())
                .filter(day -> isUntitled(file) || known.words().isOnlyDate(title, day))
                .map(known.words()::journal))
        .orElse(title);
  }

  private static boolean isUntitled(FileOutline file) {
    return file.file().settings().title().filter(title -> !title.isBlank()).isEmpty();
  }

  /** Returns the title of an entry, with what is shown of its links, or that of a file. */
  public static String name(Path file, Optional<EntryInfo> entry, WorkspaceContent content) {
    return titles(content).name(file, entry);
  }

  /** Returns the name of a file, then the titles above an entry. */
  public static String place(Path file, Optional<EntryInfo> entry, WorkspaceContent content) {
    List<String> steps = new ArrayList<>(List.of(FileNames.of(content.roots(), file)));
    entry.ifPresent(one -> steps.addAll(one.outlinePath()));
    return join(steps);
  }

  /** Puts the steps of a way to an entry on one line. */
  public static String join(List<String> steps) {
    return String.join(STEP, steps);
  }
}
