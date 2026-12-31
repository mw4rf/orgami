package orgami.engine.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreateDayWithProperty;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.properties.TypedValue;
import orgami.engine.report.Total;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.ViewResult.Cell;
import orgami.engine.view.ViewResult.Column;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.ZerothSection;

/**
 * The properties of the days of the journal (plan/CONFIG.md §16): those of the drawer of the file
 * of the day, before its first headline, or of the heading of the day in a date tree. Nothing is
 * inherited.
 *
 * <p>Immutable, and it writes nothing: a change is an operation for {@code OperationRequests}. The
 * names of the properties are those that the caller gives.
 */
public final class DayProperties {
  /**
   * A property of a day.
   *
   * @param key the name as the caller gives it
   * @param definition what it may hold in that note, or in the one that would be created
   * @param cell its text and its value, as a column of a view has them; without text if it is not
   *     set or the day has no note
   */
  public record Value(String key, PropertyDefinition definition, Cell cell) {
    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Value[" + definition + ", " + cell + "]";
    }
  }

  /**
   * The values of several days.
   *
   * @param columns one for each name, in the order of the names
   * @param days every day, in order, also one without a note
   * @param sums one for each column
   */
  public record Table(List<Column> columns, List<Day> days, List<Optional<Sum>> sums) {
    public Table {
      columns = List.copyOf(columns);
      days = List.copyOf(days);
      sums = List.copyOf(sums);
    }
  }

  /**
   * @param cells one for each column
   */
  public record Day(LocalDate date, List<Cell> cells) {
    public Day {
      cells = List.copyOf(cells);
    }
  }

  /**
   * What a column of numbers or of durations comes to.
   *
   * @param total over the days that have a valid value; its entries are the days, and {@link
   *     Total#mean} is over the same ones
   * @param invalid how many days have a text that does not match the type, which is left out
   */
  public record Sum(Total total, int invalid) {}

  /** What changes a property of a day. */
  public sealed interface Change {
    /** For {@code OperationRequests.onFile}: the note, or the file that has the date tree. */
    record OfFile(Path file, Operation operation) implements Change {
      /** Describes nothing of the path. */
      @Override
      public String toString() {
        return "OfFile[" + operation + "]";
      }
    }

    /** For {@code OperationRequests.onEntry}, on the heading of the day. */
    record OfHeading(EntryInfo day, Operation operation) implements Change {}

    /** For {@code OperationRequests.creating}: the note is made with the property in it. */
    record InNewFile(Path file, Operation operation) implements Change {
      /** Describes nothing of the path. */
      @Override
      public String toString() {
        return "InNewFile[" + operation + "]";
      }
    }

    /** The day has that value already, or nothing to remove. */
    record Unneeded() implements Change {}

    /** It is not possible. */
    record Refused(Refusal reason) implements Change {}
  }

  /** Where the properties of a day are, or would be. */
  private record Place(FileOutline file, Optional<EntryInfo> heading) {
    PropertyDefinition definition(String name) {
      return heading
          .map(entry -> PropertyDefinition.of(entry, name))
          .orElseGet(() -> PropertyDefinition.of(file, name));
    }

    Cell cell(String name) {
      Optional<String> text =
          heading.isPresent()
              ? heading.get().ownProperty(name).map(PropertyValue::text)
              : file.property(name);
      return new Cell(
          text, text.filter(written -> !written.isEmpty()).flatMap(definition(name)::parse));
    }

    /**
     * Returns a name as the drawer has it, since a change would write it in another letter case.
     */
    String spelling(String name) {
      SourceText source = file.file().document().source();
      Optional<PropertyDrawer> drawer =
          heading.isPresent()
              ? heading.get().entry().propertyDrawer()
              : file.file().document().zerothSection().flatMap(ZerothSection::propertyDrawer);
      return drawer.stream()
          .flatMap(lines -> lines.properties().stream())
          .flatMap(line -> line.name(source).stream())
          .map(source::text)
          .filter(written -> Settings.propertyKey(written).equals(Settings.propertyKey(name)))
          .findFirst()
          .orElse(name);
    }
  }

  private static final Cell NO_VALUE = new Cell(Optional.empty(), Optional.empty());

  private final Preferences preferences;
  private final NoteWriter notes;
  private final WorkspaceIndex index;
  private final List<Path> roots;

  /**
   * @param ids gives the identifiers of new files
   * @param now for the time that a template wants
   * @param names the names of days and months that a template wants
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @throws IllegalArgumentException if there is no folder
   */
  public DayProperties(
      Preferences preferences,
      Supplier<String> ids,
      LocalDateTime now,
      DateNames names,
      WorkspaceIndex index,
      List<Path> roots) {
    this.preferences = Objects.requireNonNull(preferences);
    this.notes = new NoteWriter(preferences, ids, now, names);
    this.index = Objects.requireNonNull(index);
    this.roots = List.copyOf(roots);
    if (roots.isEmpty()) {
      throw new IllegalArgumentException("no folder");
    }
  }

  /** Returns the properties of a day, one for each name and in that order. */
  public List<Value> of(LocalDate day, List<String> names) {
    Optional<DailyNote> note = notes.daily(index, roots, day);
    Optional<Place> there = note.flatMap(this::place);
    Place place = there.orElseGet(() -> note.map(this::newPlace).orElseGet(this::nowhere));
    return names.stream()
        .map(name ->
            new Value(
                name, place.definition(name), there.map(one -> one.cell(name)).orElse(NO_VALUE)))
        .toList();
  }

  /**
   * Returns the properties of several days.
   *
   * @param last the last day, with the first one
   */
  public Table table(LocalDate first, LocalDate last, List<String> names) {
    List<Column> columns = names.stream().map(this::column).toList();
    // Planning a note for each day without one would cost more than looking for the others.
    Set<LocalDate> written = notes.days(index, roots, first, last);
    List<Day> days = new ArrayList<>();
    for (LocalDate day : first.datesUntil(last.plusDays(1)).toList()) {
      Optional<Place> place =
          written.contains(day)
              ? notes.daily(index, roots, day).flatMap(this::place)
              : Optional.empty();
      days.add(
          new Day(
              day,
              names.stream()
                  .map(name -> place.map(one -> one.cell(name)).orElse(NO_VALUE))
                  .toList()));
    }
    List<Optional<Sum>> sums = new ArrayList<>();
    for (int i = 0; i < columns.size(); i++) {
      int at = i;
      sums.add(sum(columns.get(i).type(), days.stream().map(day -> day.cells().get(at)).toList()));
    }
    return new Table(columns, days, sums);
  }

  private Column column(String name) {
    List<TypedProperty> declared = preferences.properties();
    String label =
        declared.stream()
            .filter(property -> property.key().equalsIgnoreCase(name))
            .findFirst()
            .map(TypedProperty::label)
            .orElse(name);
    return new Column(name, label, PropertyDefinition.declaredType(declared, name));
  }

  private static Optional<Sum> sum(Type type, List<Cell> cells) {
    if (!type.isSummable()) {
      return Optional.empty();
    }
    List<TypedValue> values = cells.stream().flatMap(cell -> cell.value().stream()).toList();
    int invalid = (int) cells.stream().filter(Cell::isInvalid).count();
    return Optional.of(new Sum(Total.ofValues(type, cells.size(), values), invalid));
  }

  /**
   * Plans to give a property of a day a value. A day without a note gets one from its template with
   * the property in it, in one change.
   *
   * @param value refused if it does not match the type, as {@link SetProperty} does
   * @return nothing if the preferences want no notes for days
   */
  public Optional<Change> set(LocalDate day, String name, String value) {
    return notes
        .daily(index, roots, day)
        .map(note ->
            switch (note) {
              case DailyNote.InFile _, DailyNote.AtHeading _ ->
                  onNote(
                      note,
                      (holder, place) -> new SetProperty(holder, place.spelling(name), value));
              case DailyNote.Missing missing -> onNewNote(missing, day, name, value);
              case DailyNote.Refused(Refusal reason) -> new Change.Refused(reason);
            });
  }

  /**
   * Plans to remove a property of a day; its drawer goes with the last one. No note is created.
   *
   * @return nothing if the preferences want no notes for days
   */
  public Optional<Change> remove(LocalDate day, String name) {
    return notes
        .daily(index, roots, day)
        .map(note -> onNote(note, (holder, _) -> new DeleteProperty(holder, name)));
  }

  /** Makes the operation on the drawer of a note that is there. */
  private interface OnDrawer {
    Operation of(PropertyHolder holder, Place place);
  }

  private Change onNote(DailyNote note, OnDrawer change) {
    Optional<Place> found = place(note);
    if (found.isEmpty()) {
      return new Change.Unneeded();
    }
    Place place = found.get();
    if (place.heading().isPresent()) {
      EntryInfo heading = place.heading().get();
      int entry = place.file().entries().indexOf(heading);
      Operation operation = change.of(PropertyHolder.ENTRY, place);
      return checked(
          operation,
          place.file().file(),
          OptionalInt.of(entry),
          new Change.OfHeading(heading, operation));
    }
    Operation operation = change.of(PropertyHolder.FILE, place);
    OrgFile file = place.file().file();
    return checked(operation, file, OptionalInt.empty(), new Change.OfFile(file.path(), operation));
  }

  private Change onNewNote(DailyNote.Missing missing, LocalDate day, String name, String value) {
    if (missing.operation() instanceof CreateFile(String text)) {
      return inNewFile(missing.file(), text, name, value);
    }
    if (!(missing.operation() instanceof CreateDay)) {
      throw new IllegalStateException("another way to create the note of a day");
    }
    Operation operation = new CreateDayWithProperty(day, name, value);
    return checked(
        operation,
        newPlace(missing).file().file(),
        OptionalInt.empty(),
        missing.newFile()
            ? new Change.InNewFile(missing.file(), operation)
            : new Change.OfFile(missing.file(), operation));
  }

  /** The text of the template gets the property as the file would, so that one write is enough. */
  private Change inNewFile(Path path, String text, String name, String value) {
    if (preferences.notes().daily().template().isEmpty()) {
      // As for the identifier of a file (plan/CONFIG.md §10).
      return new Change.Refused(Refusal.NO_TEXT_BEFORE_HEADLINES);
    }
    Place place = outline(path, text);
    OrgFile file = place.file().file();
    Outcome outcome =
        new SetProperty(PropertyHolder.FILE, place.spelling(name), value)
            .plan(situation(file, OptionalInt.empty()));
    return switch (outcome) {
      case Outcome.Planned planned ->
          new Change.InNewFile(
              path, new CreateFile(planned.plan().apply(file.document().source()).text().text()));
      // The template gives it that value.
      case Outcome.NoChange _ -> new Change.InNewFile(path, new CreateFile(text));
      case Outcome.Refused refused -> new Change.Refused(refused.reason());
      case Outcome.NeedsInput _ -> throw new IllegalStateException("a property asks nothing");
    };
  }

  /** Tries an operation on the file as it is known. */
  private Change checked(Operation operation, OrgFile file, OptionalInt entry, Change change) {
    return switch (operation.plan(situation(file, entry))) {
      case Outcome.Planned _ -> change;
      case Outcome.NoChange _ -> new Change.Unneeded();
      case Outcome.Refused refused -> new Change.Refused(refused.reason());
      case Outcome.NeedsInput _ -> throw new IllegalStateException("a property asks nothing");
    };
  }

  /** None of these operations looks at the time. */
  private Situation situation(OrgFile file, OptionalInt entry) {
    return new Situation(file, entry, preferences, LocalDate.EPOCH.atStartOfDay());
  }

  /** Returns where the properties of a note are; nothing if the note is not there. */
  private Optional<Place> place(DailyNote note) {
    return switch (note) {
      case DailyNote.InFile(Path file) ->
          index.file(file).map(known -> new Place(known.outline(), Optional.empty()));
      case DailyNote.AtHeading(EntryInfo day) ->
          index.file(day.file().path()).map(known -> new Place(known.outline(), Optional.of(day)));
      case DailyNote.Missing _, DailyNote.Refused _ -> Optional.empty();
    };
  }

  /** Returns what the settings of a note that is not there would be. */
  private Place newPlace(DailyNote note) {
    if (!(note instanceof DailyNote.Missing(Path file, Operation operation, _))) {
      return nowhere();
    }
    return index
        .file(file)
        .map(FileIndex::outline)
        .map(outline -> new Place(outline, Optional.empty()))
        .orElseGet(() -> outline(file, operation instanceof CreateFile(String text) ? text : ""));
  }

  private Place nowhere() {
    return outline(Path.of("new.org"), "");
  }

  private Place outline(Path path, String text) {
    OrgFile file = new SettingsReader(preferences).read(path, SourceText.of(text));
    return new Place(FileOutline.of(file), Optional.empty());
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "DayProperties[folders=" + roots.size() + "]";
  }
}
