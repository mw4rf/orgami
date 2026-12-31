package orgami.engine.notes;

import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.PlainText;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.CreatePeriod;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.Situation;
import orgami.engine.operations.Stamps;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.IdPreferences;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.store.PortableName;

/**
 * Says which file and which bytes a new note is, and where the note of a day is (plan/CONFIG.md
 * §10). It writes nothing: the operations that it gives go to the coordinator, which creates a file
 * only where there is none, and no folder.
 */
public final class NoteWriter {
  /** The longest file name made of a title, in bytes of UTF-8, without number and extension. */
  static final int LONGEST_NAME = 100;

  private static final String EXTENSION = ".org";
  private static final String UNNAMED = "note";

  private final Preferences preferences;
  private final Supplier<String> ids;
  private final LocalDateTime now;
  private final DateNames names;

  /**
   * For looking only: a time that a template wants would be that of 1970, and the name of a day
   * would be in English.
   */
  public NoteWriter(Preferences preferences, Supplier<String> ids) {
    this(preferences, ids, LocalDate.EPOCH.atStartOfDay(), DateNames.ENGLISH);
  }

  /**
   * @param ids gives the identifiers of new files, such as {@code NewIdentifiers}
   * @param now for the time in the names and templates
   * @param names for the names of days and months in the templates, in the language in which the
   *     dates are shown
   */
  public NoteWriter(
      Preferences preferences, Supplier<String> ids, LocalDateTime now, DateNames names) {
    this.preferences = Objects.requireNonNull(preferences);
    this.ids = Objects.requireNonNull(ids);
    this.now = Objects.requireNonNull(now);
    this.names = Objects.requireNonNull(names);
  }

  /**
   * Plans a new note of no kind. If Windows keeps the name that its title makes for a device, the
   * name gets {@code _} after that word ({@link PortableName#withoutDevice}).
   *
   * @param title one line that is not blank; the blanks around it are left out
   * @param folder one of {@link Notes#folders}, or one below
   * @param taken the files that are known: those of the workspace, and those that the store said
   *     exist. Another name is made if one of them has it, whatever the letter case.
   * @param today for the placeholders of the template
   */
  public NewNote note(String title, Path folder, Collection<Path> taken, LocalDate today) {
    return note(title, preferences.notes().plain(), folder, taken, today);
  }

  /**
   * Does the same for a kind of notes.
   *
   * @param folder as above; the file is in the directory of the kind below it
   */
  public NewNote note(
      String title,
      NotePreferences.Kind kind,
      Path folder,
      Collection<Path> taken,
      LocalDate today) {
    String stripped = title.strip();
    Optional<Refusal> obstacle = obstacle(stripped);
    if (obstacle.isPresent()) {
      return new NewNote.Refused(obstacle.get());
    }
    Path file;
    try {
      file = file(Notes.folder(folder, kind), fileName(stripped, kind, today), taken);
    } catch (InvalidPathException e) {
      return new NewNote.Refused(Refusal.NAME_NOT_PORTABLE);
    }
    return planned(file, kind, stripped, today);
  }

  /**
   * @param title as {@link #obstacle} lets it pass
   */
  private String fileName(String title, NotePreferences.Kind kind, LocalDate today) {
    String slug = name(title, preferences.notes().slugSeparator());
    String made = named(kind.fileName(), slug, today);
    // A reserved word that the user wrote is not changed, and refused below.
    boolean ofUser =
        PortableName.problem(named(kind.fileName(), UNNAMED, today))
            .filter(problem -> problem.reason() == PortableName.Reason.RESERVED)
            .isPresent();
    return ofUser ? made : PortableName.withoutDevice(made);
  }

  /**
   * Plans the note that a link names and that is not there. It has the text that {@link #note}
   * makes of its title in that folder, for the first kind whose notes are there or else for no
   * kind, and the name that the link gives, also if {@link #note} makes another one of the title.
   *
   * @param file in one of {@link Notes#folders}; its name ends with {@code .org}
   * @param shown what the link shows, which is the title if a new note of this title has the name
   *     of the file; else the title is this name without its extension
   * @param folders those of {@link Notes#folders}
   */
  public NewNote ofLink(
      Path file, Optional<String> shown, Collection<Path> folders, LocalDate today) {
    Path folder = file.getParent();
    NotePreferences.Kind plain = preferences.notes().plain();
    NotePreferences.Kind kind =
        Stream.concat(Stream.of(plain), preferences.notes().kinds().stream())
            .filter(one -> folders.stream().anyMatch(known -> isFolderOf(one, known, folder)))
            .findFirst()
            .orElse(plain);
    String fileName = file.getFileName().toString();
    String name =
        fileName.endsWith(EXTENSION)
            ? fileName.substring(0, fileName.length() - EXTENSION.length())
            : fileName;
    String title =
        shown
            .map(String::strip)
            .filter(one -> obstacle(one).isEmpty())
            .filter(one -> fileName(one, kind, today).equals(fileName))
            .orElseGet(name::strip);
    return obstacle(title)
        .<NewNote>map(NewNote.Refused::new)
        .orElseGet(() -> planned(file, kind, title, today));
  }

  private static boolean isFolderOf(NotePreferences.Kind kind, Path folder, Path wanted) {
    try {
      return Notes.folder(folder, kind).equals(wanted);
    } catch (InvalidPathException e) {
      return false;
    }
  }

  private NewNote planned(Path file, NotePreferences.Kind kind, String title, LocalDate today) {
    return switch (create(file, kind.template(), today, title)) {
      case Text.Made(CreateFile operation) -> new NewNote.Planned(file, operation);
      case Text.Refused(Refusal reason) -> new NewNote.Refused(reason);
    };
  }

  private String named(String pattern, String slug, LocalDate today) {
    return Placeholders.fill(
        pattern, word -> word.equals("slug") ? slug : Placeholders.ofTime(word, today, now));
  }

  private static Optional<Refusal> obstacle(String title) {
    if (title.isEmpty()) {
      return Optional.of(Refusal.EMPTY_TITLE);
    }
    if (title.indexOf('\n') >= 0 || title.indexOf('\r') >= 0) {
      return Optional.of(Refusal.TITLE_OF_SEVERAL_LINES);
    }
    boolean unusual =
        title
            .codePoints()
            .anyMatch(c ->
                c != '\t' && Character.isISOControl(c)
                    || Character.getType(c) == Character.SURROGATE);
    return unusual ? Optional.of(Refusal.INVALID_CHARACTER) : Optional.empty();
  }

  /** Returns the first of {@code name.org}, {@code name-2.org}, {@code name-3.org}… not taken. */
  private static Path file(Path folder, String name, Collection<Path> taken) {
    Set<String> used = taken.stream().map(NoteWriter::key).collect(Collectors.toSet());
    int dot = name.endsWith(EXTENSION) ? name.length() - EXTENSION.length() : name.length();
    Path file = folder.resolve(name);
    for (int number = 2; used.contains(key(file)); number++) {
      file = folder.resolve(name.substring(0, dot) + "-" + number + name.substring(dot));
    }
    return file;
  }

  /** Two paths with one key may be one file for the system. */
  private static String key(Path file) {
    return Normalizer.normalize(file.normalize().toString(), Normalizer.Form.NFC)
        .toLowerCase(Locale.ROOT);
  }

  /** Returns the name of the file of a title, cut to a length that every file system takes. */
  static String name(String title, NotePreferences.SlugSeparator separator) {
    String name =
        switch (separator) {
          case HYPHEN -> hyphenated(title);
          case UNDERSCORE -> cut(RoamSlug.of(title));
        };
    return name.isEmpty() ? UNNAMED : name;
  }

  private static String cut(String slug) {
    int end = 0;
    int bytes = 0;
    while (end < slug.length()) {
      String next = Character.toString(slug.codePointAt(end));
      bytes += next.getBytes(StandardCharsets.UTF_8).length;
      if (bytes > LONGEST_NAME) {
        break;
      }
      end += next.length();
    }
    return slug.substring(0, end).replaceAll("_$", "");
  }

  /**
   * Returns the letters and digits of a title in lower case, without the accents of Latin letters,
   * and one hyphen for whatever is between them.
   */
  private static String hyphenated(String title) {
    StringBuilder name = new StringBuilder();
    int bytes = 0;
    boolean gap = false;
    for (int c : PlainText.of(title).codePoints().toArray()) {
      if (!isPartOfWord(c)) {
        gap = !name.isEmpty();
        continue;
      }
      String next = (gap ? "-" : "") + Character.toString(c);
      bytes += next.getBytes(StandardCharsets.UTF_8).length;
      if (bytes > LONGEST_NAME) {
        break;
      }
      name.append(next);
      gap = false;
    }
    return name.toString();
  }

  private static boolean isPartOfWord(int c) {
    return Character.isLetterOrDigit(c)
        || switch (Character.getType(c)) {
          case Character.NON_SPACING_MARK,
              Character.COMBINING_SPACING_MARK,
              Character.ENCLOSING_MARK ->
              true;
          default -> false;
        };
  }

  /**
   * Finds the note of a day, or plans it. The folders of the workspace are looked through in order;
   * a new file goes into the first one.
   *
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @return nothing if {@code notes.daily.mode} is {@code off}
   * @throws IllegalArgumentException if there is no folder
   */
  public Optional<DailyNote> daily(WorkspaceIndex index, List<Path> roots, LocalDate day) {
    if (roots.isEmpty()) {
      throw new IllegalArgumentException("no folder");
    }
    NotePreferences.Daily daily = preferences.notes().daily();
    return switch (daily.mode()) {
      case OFF -> Optional.empty();
      case FILE_PER_DAY -> Optional.of(ofFile(index, roots, Files.of(daily), day));
      case DATETREE ->
          Optional.of(
              inTree(
                  index,
                  roots,
                  daily.datetreeFile(),
                  file -> CreateDay.find(file, day),
                  new CreateDay(day)));
    };
  }

  /**
   * Returns the file of a note that is missing as it would be with it, to show what the note will
   * have. Nothing is written.
   *
   * @param missing what {@link #daily} or {@link #periodic} gave with this index
   */
  public OrgFile with(DailyNote.Missing missing, WorkspaceIndex index) {
    OrgFile before =
        index
            .file(missing.file())
            .map(file -> file.outline().file())
            .orElseGet(() -> read(missing.file(), ""));
    return missing.operation().plan(situation(before)) instanceof Outcome.Planned(EditPlan plan)
        ? read(missing.file(), plan.apply(before.document().source()).text().text())
        : before;
  }

  /**
   * Returns the days that have a note, those of which {@link #daily} says where it is.
   *
   * @param last the last day that is looked at, with the first one
   * @param roots the folders of the workspace, in the form of the paths of the index
   */
  public Set<LocalDate> days(
      WorkspaceIndex index, List<Path> roots, LocalDate first, LocalDate last) {
    NotePreferences.Daily daily = preferences.notes().daily();
    Predicate<LocalDate> hasNote =
        switch (daily.mode()) {
          case OFF -> _ -> false;
          case FILE_PER_DAY -> {
            Files files = Files.of(daily);
            yield day -> existing(index, roots, files, day).findFirst().isPresent();
          }
          case DATETREE -> {
            List<OrgFile> trees = trees(index, roots, daily.datetreeFile());
            yield day -> trees.stream().anyMatch(file -> CreateDay.find(file, day).isPresent());
          }
        };
    return first.datesUntil(last.plusDays(1)).filter(hasNote).collect(Collectors.toSet());
  }

  /**
   * Returns every day that has a note, with the note: what {@link #daily} says of each of them,
   * found in one pass over the files.
   *
   * @param roots the folders of the workspace, in the form of the paths of the index
   */
  public SortedMap<LocalDate, DailyNote> written(WorkspaceIndex index, List<Path> roots) {
    NotePreferences.Daily daily = preferences.notes().daily();
    SortedMap<LocalDate, DailyNote> written = new TreeMap<>();
    switch (daily.mode()) {
      case OFF -> {}
      case FILE_PER_DAY -> {
        DayNotes notes = DayNotes.of(preferences.notes(), roots);
        Files files = Files.of(daily);
        for (FileIndex file : index.files()) {
          notes
              .dayOf(file.outline().file().path())
              .ifPresent(day ->
                  existing(index, roots, files, day)
                      .findFirst()
                      .ifPresent(first -> written.put(day, new DailyNote.InFile(first))));
        }
      }
      case DATETREE -> {
        for (FileIndex file : treesOf(index, roots, daily.datetreeFile())) {
          List<EntryInfo> entries = file.outline().entries();
          CreateDay.all(file.outline().file())
              .forEach((day, entry) ->
                  written.putIfAbsent(day, new DailyNote.AtHeading(entries.get(entry))));
        }
      }
    }
    return written;
  }

  private static Stream<Path> existing(
      WorkspaceIndex index, List<Path> roots, Files files, LocalDate day) {
    try {
      return files.places(roots, day).stream().filter(file -> index.file(file).isPresent());
    } catch (InvalidPathException e) {
      return Stream.empty();
    }
  }

  private static List<OrgFile> trees(WorkspaceIndex index, List<Path> roots, String name) {
    return treesOf(index, roots, name).stream().map(file -> file.outline().file()).toList();
  }

  private static List<FileIndex> treesOf(WorkspaceIndex index, List<Path> roots, String name) {
    try {
      return roots.stream()
          .flatMap(root -> index.file(root.resolve(name).normalize()).stream())
          .toList();
    } catch (InvalidPathException e) {
      return List.of();
    }
  }

  /**
   * Does as {@link #daily} for the week, the month or the year of a day. The placeholders are those
   * of its first day, so that a period has one note.
   *
   * @return nothing if the mode of this period is {@code off}
   * @throws IllegalArgumentException if there is no folder
   */
  public Optional<DailyNote> periodic(
      NotePeriod period, WorkspaceIndex index, List<Path> roots, LocalDate day) {
    if (roots.isEmpty()) {
      throw new IllegalArgumentException("no folder");
    }
    NotePreferences.Periodic wanted = preferences.notes().of(period);
    LocalDate start = period.start(day);
    return switch (wanted.mode()) {
      case OFF -> Optional.empty();
      case FILE -> Optional.of(ofFile(index, roots, Files.of(wanted), start));
      case DATETREE ->
          Optional.of(
              inTree(
                  index,
                  roots,
                  wanted.datetreeFile(),
                  file -> CreatePeriod.find(file, period, start),
                  new CreatePeriod(period, start)));
    };
  }

  /**
   * Returns the other files that are notes of a day too, by their names: {@link #daily} gives the
   * first one only.
   */
  public List<Path> others(WorkspaceIndex index, List<Path> roots, LocalDate day) {
    NotePreferences.Daily daily = preferences.notes().daily();
    return daily.mode() == NotePreferences.DailyMode.FILE_PER_DAY
        ? others(index, roots, Files.of(daily), day)
        : List.of();
  }

  /** The same for the week, the month or the year of a day. */
  public List<Path> others(
      NotePeriod period, WorkspaceIndex index, List<Path> roots, LocalDate day) {
    NotePreferences.Periodic wanted = preferences.notes().of(period);
    return wanted.mode() == NotePreferences.PeriodMode.FILE
        ? others(index, roots, Files.of(wanted), period.start(day))
        : List.of();
  }

  private static List<Path> others(
      WorkspaceIndex index, List<Path> roots, Files files, LocalDate day) {
    return existing(index, roots, files, day).skip(1).toList();
  }

  /**
   * Returns what adds a line to the note of a day, as a heading made by {@code notes.daily.entry}.
   * It is for the file of the note, which must be there or have a date tree.
   *
   * <p>If the text begins with a keyword and has more, the entry is a task in that state; else, if
   * {@code notes.daily.entry} begins with one, it is a task in this state. With {@code
   * notes.daily.tasks = "schedule"} an open one is scheduled for the day of the note, as {@code
   * org-schedule} does (oracle {@code capture-then-schedule-*}).
   *
   * @param text one line that is not blank
   * @param keywords those of the file
   */
  public CaptureEntry entry(String text, LocalDate day, TodoKeywords keywords) {
    NotePreferences.Daily daily = preferences.notes().daily();
    String pattern = daily.entry().replaceFirst("^\\*+ +", "");
    int end = pattern.indexOf(' ');
    Optional<String> ofPattern =
        Optional.of(pattern.substring(0, Math.max(0, end))).filter(keywords::contains);
    String[] typed = text.strip().split("[ \t]+", 2);
    Optional<String> ofText =
        Optional.of(typed[0]).filter(word -> typed.length > 1 && keywords.contains(word));
    String words = ofText.isPresent() ? typed[1] : text.strip();
    Optional<String> keyword = ofText.or(() -> ofPattern);
    boolean scheduled =
        daily.tasks() == NotePreferences.DayTasks.SCHEDULE
            && keyword.filter(word -> !keywords.isDone(word)).isPresent();
    String title =
        Placeholders.fill(
            ofPattern.isPresent() ? pattern.substring(end + 1) : pattern,
            word -> word.equals("text") ? words : ofTemplate(word, day));
    List<Property> properties =
        preferences.ids().ensure() == IdPreferences.Ensure.NEVER
            ? List.of()
            : List.of(new Property("ID", ids.get()));
    NewEntry entry =
        new NewEntry(
            keyword,
            Optional.empty(),
            title,
            List.of(),
            scheduled ? Optional.of(NewEntry.PlannedDate.byCommand(day)) : Optional.empty(),
            Optional.empty(),
            properties,
            "");
    return new CaptureEntry(entryTarget(day), CaptureEntry.Position.LAST, entry);
  }

  /** Does the same for a file that has the keywords of the preferences. */
  public CaptureEntry entry(String text, LocalDate day) {
    return entry(text, day, read(Path.of("new.org"), "").settings().keywords());
  }

  /**
   * Returns under what an entry that is added to the note of a day goes, in the file of the note:
   * the last one there.
   */
  public CaptureEntry.Target entryTarget(LocalDate day) {
    NotePreferences.Daily daily = preferences.notes().daily();
    return daily.mode() == NotePreferences.DailyMode.DATETREE
        ? new CaptureEntry.Target.InDateTree(day, List.of())
        : switch (daily.entryUnder()) {
          case FILE -> new CaptureEntry.Target.TopLevel();
          case FIRST_HEADING -> new CaptureEntry.Target.UnderFirstHeading();
        };
  }

  private String ofTemplate(String word, LocalDate day) {
    return switch (word) {
      case "id" -> ids.get();
      case "now" -> new Stamps(preferences.format()).inactive(now).format();
      default -> Placeholders.inWords(word, day, now, names);
    };
  }

  /** How the files of a day or of a period are named and made. */
  private record Files(
      String directory, String name, List<String> alsoNamed, List<String> template) {
    static Files of(NotePreferences.Daily daily) {
      return new Files(daily.directory(), daily.fileName(), daily.alsoNamed(), daily.template());
    }

    static Files of(NotePreferences.Periodic period) {
      return new Files(
          period.directory(), period.fileName(), period.alsoNamed(), period.template());
    }

    /** Where the file may be; a new one goes to the first place. */
    List<Path> places(List<Path> roots, LocalDate day) {
      return Stream.concat(Stream.of(name), alsoNamed.stream())
          .map(text -> Placeholders.fill(text, word -> Placeholders.ofDay(word, day)))
          .flatMap(text -> roots.stream().map(root -> root.resolve(directory).resolve(text)))
          .map(Path::normalize)
          .distinct()
          .toList();
    }
  }

  private DailyNote ofFile(WorkspaceIndex index, List<Path> roots, Files files, LocalDate day) {
    List<Path> places;
    try {
      places = files.places(roots, day);
    } catch (InvalidPathException e) {
      return new DailyNote.Refused(Refusal.NAME_NOT_PORTABLE);
    }
    for (Path file : places) {
      if (index.file(file).isPresent()) {
        return new DailyNote.InFile(file);
      }
    }
    Path file = places.getFirst();
    return switch (create(file, files.template(), day, "")) {
      case Text.Made(CreateFile operation) -> new DailyNote.Missing(file, operation, true);
      case Text.Refused(Refusal reason) -> new DailyNote.Refused(reason);
    };
  }

  /**
   * @param find the heading in a file, if it is there
   * @param operation creates it
   */
  private DailyNote inTree(
      WorkspaceIndex index,
      List<Path> roots,
      String name,
      Function<OrgFile, OptionalInt> find,
      Operation operation) {
    List<Path> places;
    try {
      places = roots.stream().map(root -> root.resolve(name).normalize()).toList();
    } catch (InvalidPathException e) {
      return new DailyNote.Refused(Refusal.NAME_NOT_PORTABLE);
    }
    Optional<OrgFile> first = Optional.empty();
    for (Path place : places) {
      Optional<FileIndex> file = index.file(place);
      if (file.isPresent()) {
        OrgFile known = file.get().outline().file();
        OptionalInt entry = find.apply(known);
        if (entry.isPresent()) {
          return new DailyNote.AtHeading(file.get().outline().entries().get(entry.getAsInt()));
        }
        first = first.or(() -> Optional.of(known));
      }
    }
    OrgFile file = first.orElseGet(() -> read(places.getFirst(), ""));
    if (!file.path().toString().endsWith(EXTENSION)) {
      return new DailyNote.Refused(Refusal.NOT_AN_ORG_NAME);
    }
    if (first.isEmpty() && !isPortable(file.path())) {
      return new DailyNote.Refused(Refusal.NAME_NOT_PORTABLE);
    }
    return operation.plan(situation(file)) instanceof Outcome.Refused refused
        ? new DailyNote.Refused(refused.reason())
        : new DailyNote.Missing(file.path(), operation, first.isEmpty());
  }

  private static boolean isPortable(Path file) {
    return PortableName.problem(file.getFileName().toString()).isEmpty();
  }

  /** The first text of a file, or why there is none. */
  private sealed interface Text {
    record Made(CreateFile operation) implements Text {}

    record Refused(Refusal reason) implements Text {}
  }

  /**
   * Fills a template. If this gives no identifier to anything, the file gets one with the operation
   * that does so later.
   */
  private Text create(Path file, List<String> template, LocalDate day, String title) {
    if (!isPortable(file)) {
      return new Text.Refused(Refusal.NAME_NOT_PORTABLE);
    }
    if (!new Stamps(preferences.format()).canWriteDayNames()) {
      return new Text.Refused(Refusal.DAY_NAMES_MISSING);
    }
    String text =
        template.stream()
            .map(line ->
                Placeholders.fill(
                    line, word -> word.equals("title") ? title : ofTemplate(word, day)))
            .map(line -> line + "\n")
            .collect(Collectors.joining());
    OrgFile without = read(file, text);
    if (preferences.notes().fileId() && FileIndex.of(without).ids().isEmpty()) {
      if (text.isEmpty()) {
        // Org would write the drawer alone; an empty template is refused (plan/CONFIG.md §10).
        return new Text.Refused(Refusal.NO_TEXT_BEFORE_HEADLINES);
      }
      switch (new EnsureId(PropertyHolder.FILE, ids.get()).plan(situation(without))) {
        case Outcome.Planned(EditPlan plan) ->
            text = plan.apply(without.document().source()).text().text();
        case Outcome.Refused refused -> {
          return new Text.Refused(refused.reason());
        }
        // The template has an identifier of its own.
        case Outcome.NoChange _, Outcome.NeedsInput _ -> {}
      }
    }
    CreateFile operation = new CreateFile(text.isEmpty() ? "\n" : text);
    return operation.plan(situation(read(file, ""))) instanceof Outcome.Refused refused
        ? new Text.Refused(refused.reason())
        : new Text.Made(operation);
  }

  private OrgFile read(Path file, String text) {
    return new SettingsReader(preferences).read(file, SourceText.of(text));
  }

  /** None of these operations looks at the time. */
  private Situation situation(OrgFile file) {
    return new Situation(file, OptionalInt.empty(), preferences, LocalDate.EPOCH.atStartOfDay());
  }
}
