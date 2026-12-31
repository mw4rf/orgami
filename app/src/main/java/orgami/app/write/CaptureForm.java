package orgami.app.write;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import orgami.app.model.CapturePlace;
import orgami.app.model.TypedDates;
import orgami.app.model.TypedTitle;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.DayNotes;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CaptureTemplates;
import orgami.engine.operations.CaptureTemplates.Answers;
import orgami.engine.operations.CaptureTemplates.Destination;
import orgami.engine.operations.CaptureTemplates.Draft;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.CapturePreferences.DateChoice;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.store.EntryRef;

/**
 * What the capture dialog holds, and the change that it stands for. Immutable and pure.
 *
 * @param template {@link #blank} if the user has chosen none
 * @param title the title line as it is typed; see {@link TypedTitle}
 * @param body the text under the heading, in place of that of the template
 * @param where what the user has answered, if the template asks for a destination
 * @param selected the entry that is selected, for what goes under it
 * @param position what the user has answered, if it is asked for
 * @param scheduled the same; a date in the title line comes before it, as before the deadline
 * @param identifier the identifier that the entry gets, unless the template gives it one
 */
public record CaptureForm(
    Template template,
    String title,
    String body,
    Optional<Where> where,
    Optional<SelectedEntry> selected,
    CaptureEntry.Position position,
    Optional<PlannedDate> scheduled,
    Optional<PlannedDate> deadline,
    Optional<String> identifier) {
  private static final String ID = "ID";

  public CaptureForm {
    Objects.requireNonNull(template);
    Objects.requireNonNull(title);
    Objects.requireNonNull(body);
    Objects.requireNonNull(position);
  }

  /** A destination that the user chooses. */
  public sealed interface Where {
    /** Under the selected entry. */
    record Selected() implements Where {}

    /** In a file, which is made if it does not exist. */
    record In(CapturePlace place) implements Where {}
  }

  /** What is missing before there is anything to write. */
  public enum Missing {
    TITLE,
    /** See {@link TypedTitle#problem}. */
    DATE,
    DESTINATION,
    /** The entry goes under the selected one, and there is none. */
    SELECTION,
    /** The path of the template designates nothing under the folders. */
    PATH
  }

  /**
   * What the form stands for.
   *
   * @param typed the title line, read with the states of the file where the entry goes
   * @param missing empty if there is a capture
   */
  public record Reading(
      TypedTitle typed,
      TodoKeywords keywords,
      Optional<Capture> capture,
      Optional<Missing> missing) {}

  /**
   * Returns what there is without a template: a heading with a title, at the place that the user
   * says, with the state and the tags of the preferences.
   */
  public static Template blank(CapturePreferences preferences) {
    return new Template(
        "",
        Optional.empty(),
        new CapturePreferences.Target.Asked(),
        preferences.defaultKeyword(),
        preferences.defaultTags(),
        DateChoice.NONE,
        DateChoice.NONE,
        Map.of(),
        "",
        Optional.empty());
  }

  /** Returns a template whose entries go under the selected one, whatever its own target. */
  public static Template underSelected(Template template) {
    return new Template(
        template.name(),
        template.key(),
        new CapturePreferences.Target.UnderSelected(),
        template.keyword(),
        template.tags(),
        template.scheduled(),
        template.deadline(),
        template.properties(),
        template.body(),
        template.position());
  }

  /** Returns a template that asks for the scheduled date, whatever its own. */
  public static Template askingWhen(Template template) {
    return new Template(
        template.name(),
        template.key(),
        template.target(),
        template.keyword(),
        template.tags(),
        DateChoice.ASK,
        template.deadline(),
        template.properties(),
        template.body(),
        template.position());
  }

  /** Reads the form against the files as they are known. */
  public Reading read(SessionState state, TypedDates dates) {
    boolean asked = template.target() instanceof CapturePreferences.Target.Asked;
    Optional<Draft> draft =
        asked && where.isEmpty()
            ? Optional.empty()
            : Optional.of(
                CaptureTemplates.fill(
                    state.preferences(),
                    template,
                    state.today(),
                    new Answers(
                        title,
                        where.map(CaptureForm::destination),
                        Optional.of(position),
                        scheduled,
                        deadline)));
    boolean under = draft.filter(filled -> filled.path().isEmpty()).isPresent();
    Optional<Path> file =
        under
            ? selected.map(SelectedEntry::path)
            : draft.flatMap(Draft::path).flatMap(path -> file(state.content(), path));
    TodoKeywords keywords = keywords(state, file);
    TypedTitle typed = TypedTitle.parse(title, keywords, dates);
    Optional<Missing> missing =
        draft.isEmpty()
            ? Optional.of(Missing.DESTINATION)
            : file.isEmpty()
                ? Optional.of(under ? Missing.SELECTION : Missing.PATH)
                : typed.problem().isPresent()
                    ? Optional.of(Missing.DATE)
                    : typed.title().isEmpty() ? Optional.of(Missing.TITLE) : Optional.empty();
    if (missing.isPresent()) {
      return new Reading(typed, keywords, Optional.empty(), missing);
    }
    CaptureEntry filled = draft.get().operation();
    return new Reading(
        typed,
        keywords,
        Optional.of(
            new Capture(
                file.get(),
                under ? selected : Optional.empty(),
                !under && !state.content().files().containsKey(file.get()),
                new CaptureEntry(
                    filled.target(),
                    filled.position(),
                    under
                        ? inNote(entry(filled.entry(), typed), keywords, state)
                        : entry(filled.entry(), typed)))),
        missing);
  }

  private static Destination destination(Where where) {
    return switch (where) {
      case Where.Selected _ ->
          new Destination(Optional.empty(), new CaptureEntry.Target.UnderSelected());
      case Where.In(CapturePlace(Path file, List<String> titles)) ->
          new Destination(
              Optional.of(file.toString()),
              titles.isEmpty()
                  ? new CaptureEntry.Target.TopLevel()
                  : new CaptureEntry.Target.UnderOutline(titles));
    };
  }

  /** What is typed in the title line replaces what the template has; tags are added to its own. */
  private NewEntry entry(NewEntry filled, TypedTitle typed) {
    List<Property> properties = new ArrayList<>(filled.properties());
    if (properties.stream().noneMatch(property -> property.key().equalsIgnoreCase(ID))) {
      identifier.ifPresent(id -> properties.add(new Property(ID, id)));
    }
    return new NewEntry(
        typed.keyword().or(filled::keyword),
        typed.priority().or(filled::priority),
        typed.title(),
        Stream.concat(filled.tags().stream(), typed.tags().stream()).distinct().toList(),
        typed.scheduled().or(filled::scheduled),
        typed.deadline().or(filled::deadline),
        properties,
        body);
  }

  /**
   * Schedules a new task that goes under an entry of the note of a day for this day, if the
   * preferences want it and it has no date.
   */
  private NewEntry inNote(NewEntry entry, TodoKeywords keywords, SessionState state) {
    NotePreferences notes = state.preferences().notes();
    if (notes.daily().tasks() != NotePreferences.DayTasks.SCHEDULE
        || entry.keyword().filter(word -> !keywords.isDone(word)).isEmpty()
        || entry.scheduled().isPresent()
        || entry.deadline().isPresent()) {
      return entry;
    }
    SelectedEntry above = selected.orElseThrow();
    return DayNotes.of(notes, state.content().roots())
        .dayUnder(above.file(), above.index())
        .map(day ->
            new NewEntry(
                entry.keyword(),
                entry.priority(),
                entry.title(),
                entry.tags(),
                Optional.of(PlannedDate.byCommand(day)),
                Optional.empty(),
                entry.properties(),
                entry.body()))
        .orElse(entry);
  }

  /**
   * Returns the file that a path designates: the one that exists under a folder, else the one to
   * make under the first folder.
   *
   * @param path relative to a folder, or absolute and under one
   */
  public static Optional<Path> file(WorkspaceContent content, String path) {
    try {
      List<Path> candidates =
          content.roots().stream()
              .flatMap(root ->
                  Stream.of(root.resolve(path).normalize()).filter(file -> file.startsWith(root)))
              .distinct()
              .toList();
      return candidates.stream()
          .filter(content.files()::containsKey)
          .findFirst()
          .or(() -> candidates.stream().findFirst());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  private static TodoKeywords keywords(SessionState state, Optional<Path> file) {
    return file.flatMap(state.content()::outline)
        .map(outline -> outline.file().settings().keywords())
        .orElseGet(() ->
            new SettingsReader(state.preferences())
                .read(Path.of("new.org"), SourceText.of(""))
                .settings()
                .keywords());
  }

  /** Returns what a selected entry has become in another state of the files. */
  public static Optional<SelectedEntry> follow(SelectedEntry entry, WorkspaceContent content) {
    Optional<FileOutline> now = content.outline(entry.path());
    if (now.filter(outline -> outline.file() == entry.file()).isPresent()) {
      return Optional.of(entry);
    }
    EntryRef reference = entry.reference(false);
    return now.flatMap(outline ->
        reference.resolve(outline.file().document()) instanceof EntryRef.Resolution.Found(int index)
            ? Optional.of(new SelectedEntry(outline.entries().get(index)))
            : Optional.empty());
  }

  /**
   * Returns the first identifier that no entry has.
   *
   * @param next makes another one at each call
   */
  public static String unused(Supplier<String> next, Predicate<String> taken) {
    String id = next.get();
    while (taken.test(id)) {
      id = next.get();
    }
    return id;
  }

  /** Describes nothing of the content (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "CaptureForm[title=" + title.length() + ", body=" + body.length() + "]";
  }
}
