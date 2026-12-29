package orgami.engine.notes;

import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import orgami.engine.index.FileIndex;
import orgami.engine.index.PlainText;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Placeholders;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.text.SourceText;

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

  /**
   * @param ids gives the identifiers of new files, such as {@code NewIdentifiers}
   */
  public NoteWriter(Preferences preferences, Supplier<String> ids) {
    this.preferences = Objects.requireNonNull(preferences);
    this.ids = Objects.requireNonNull(ids);
  }

  /**
   * Plans a new note.
   *
   * @param title one line that is not blank; the blanks around it are left out
   * @param folder one of {@link Notes#folders}, or one below
   * @param taken the files that are known: those of the workspace, and those that the store said
   *     exist. Another name is made if one of them has it, whatever the letter case.
   * @param today for the placeholders of the template
   */
  public NewNote note(String title, Path folder, Collection<Path> taken, LocalDate today) {
    String stripped = title.strip();
    Optional<Refusal> obstacle = obstacle(stripped);
    if (obstacle.isPresent()) {
      return new NewNote.Refused(obstacle.get());
    }
    Path file = file(folder, stripped, taken);
    List<String> template = preferences.notes().newNoteTemplate();
    return switch (create(file, template, today, Optional.of(stripped))) {
      case Text.Made(CreateFile operation) -> new NewNote.Planned(file, operation);
      case Text.Refused(Refusal reason) -> new NewNote.Refused(reason);
    };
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
  private static Path file(Path folder, String title, Collection<Path> taken) {
    Set<String> used = taken.stream().map(NoteWriter::key).collect(Collectors.toSet());
    String name = name(title);
    Path file = folder.resolve(name + EXTENSION);
    for (int number = 2; used.contains(key(file)); number++) {
      file = folder.resolve(name + "-" + number + EXTENSION);
    }
    return file;
  }

  /** Two paths with one key may be one file for the system. */
  private static String key(Path file) {
    return Normalizer.normalize(file.normalize().toString(), Normalizer.Form.NFC)
        .toLowerCase(Locale.ROOT);
  }

  /**
   * Returns the name of the file of a title: its letters and digits in lower case, without the
   * accents of Latin letters, and one hyphen for whatever is between them.
   */
  static String name(String title) {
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
    return name.isEmpty() ? UNNAMED : name.toString();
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
    try {
      return switch (daily.mode()) {
        case OFF -> Optional.empty();
        case FILE_PER_DAY -> {
          String name = Placeholders.fill(daily.fileName(), day, Optional.empty());
          yield Optional.of(
              ofFile(
                  index,
                  roots.stream()
                      .map(root -> root.resolve(daily.directory()).resolve(name).normalize())
                      .toList(),
                  day));
        }
        case DATETREE ->
            Optional.of(
                inTree(
                    index,
                    roots.stream()
                        .map(root -> root.resolve(daily.datetreeFile()).normalize())
                        .toList(),
                    day));
      };
    } catch (InvalidPathException e) {
      return Optional.of(new DailyNote.Refused(Refusal.NOT_AN_ORG_NAME));
    }
  }

  private DailyNote ofFile(WorkspaceIndex index, List<Path> places, LocalDate day) {
    for (Path file : places) {
      if (index.file(file).isPresent()) {
        return new DailyNote.InFile(file);
      }
    }
    Path file = places.getFirst();
    return switch (create(
        file, preferences.notes().daily().template(), day, Optional.<String>empty())) {
      case Text.Made(CreateFile operation) -> new DailyNote.Missing(file, operation, true);
      case Text.Refused(Refusal reason) -> new DailyNote.Refused(reason);
    };
  }

  private DailyNote inTree(WorkspaceIndex index, List<Path> places, LocalDate day) {
    Optional<OrgFile> first = Optional.empty();
    for (Path place : places) {
      Optional<FileIndex> file = index.file(place);
      if (file.isPresent()) {
        OrgFile known = file.get().outline().file();
        OptionalInt entry = CreateDay.find(known, day);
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
    Operation operation = new CreateDay(day);
    return operation.plan(situation(file)) instanceof Outcome.Refused refused
        ? new DailyNote.Refused(refused.reason())
        : new DailyNote.Missing(file.path(), operation, first.isEmpty());
  }

  /** The first text of a file, or why there is none. */
  private sealed interface Text {
    record Made(CreateFile operation) implements Text {}

    record Refused(Refusal reason) implements Text {}
  }

  /** Fills a template, and gives the file its identifier with the operation that does so later. */
  private Text create(Path file, List<String> template, LocalDate day, Optional<String> title) {
    String text =
        template.stream()
            .map(line -> Placeholders.fill(line, day, title) + "\n")
            .collect(Collectors.joining());
    if (preferences.notes().fileId()) {
      OrgFile without = read(file, text);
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
