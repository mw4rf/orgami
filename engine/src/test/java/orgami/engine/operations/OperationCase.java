package orgami.engine.operations;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import orgami.engine.operations.CaseForm.Symbol;

/**
 * A case of the operations family (oracle/README.md): what Emacs did to a file, and to the ones
 * beside it.
 *
 * <p>The module of the oracle has a reader too, which its tests keep. This one is apart, as the
 * reader of the agenda family is: the module depends on the engine, and not the reverse. {@link
 * OracleReplayTest} compares the cases found here with {@code INDEX.md}, so that none is missed.
 *
 * @param directory where it is
 * @param feature the operation of plan/FIDELITY.md, such as {@code F01}
 * @param settings TOML on top of each profile
 * @param unchanged whether the finding is that Emacs writes nothing
 */
record OperationCase(
    Path directory,
    String name,
    String feature,
    List<String> profiles,
    String settings,
    List<Step> steps,
    boolean unchanged) {
  private static final Path DIRECTORY = Path.of(System.getProperty("orgami.oracle.directory"));
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]", Locale.ROOT);

  /** The file that every case has. */
  static final String INPUT = "input.org";

  /**
   * One command.
   *
   * @param file the name of the file in which it is called
   * @param target the title of the headline; empty for the start of the file
   * @param at a text of the entry in which one bar marks the cursor
   * @param arguments empty when the command asks for them
   * @param prefix a {@link Long}, or a list of one for C-u
   * @param input the keys typed at the prompts
   * @param note what is done with the note that the command asks for
   * @param type what is typed where the command leaves the cursor, such as a title
   * @param fails the message of the error that ends the command
   * @param ids the identifiers that {@code org-id} creates during the whole case, in turn
   * @param again whether the command before it was the same, which some commands look at
   */
  record Step(
      LocalDateTime time,
      String file,
      Optional<String> target,
      Optional<String> at,
      String command,
      List<?> arguments,
      Optional<Object> prefix,
      Optional<String> input,
      NoteInput note,
      Optional<String> type,
      Optional<String> fails,
      List<String> ids,
      boolean again) {
    /** Returns an argument that is a string; a symbol gives its name. */
    String text(int argument) {
      return switch (arguments.get(argument)) {
        case String text -> text;
        case Symbol symbol -> symbol.name();
        case Object other -> throw new IllegalArgumentException("not a text: " + other);
      };
    }

    /** Returns whether an argument is there and not {@code nil}. */
    boolean has(int argument) {
      return argument < arguments.size() && !arguments.get(argument).equals(new Symbol("nil"));
    }
  }

  /** Returns every case, by name. */
  static Map<String, OperationCase> all() {
    Map<String, OperationCase> cases = new TreeMap<>();
    index()
        .forEach((name, feature) ->
            cases.put(name, read(DIRECTORY.resolve("cases").resolve(name), feature)));
    return cases;
  }

  /** Returns the operation of each case, from the table {@code INDEX.md}. */
  static Map<String, String> index() {
    Map<String, String> index = new TreeMap<>();
    for (String line : text(DIRECTORY.resolve("cases/INDEX.md")).split("\n")) {
      if (line.startsWith("| `")) {
        String[] cells = line.split("\\|");
        index.put(cells[1].replace("`", "").strip(), cells[2].strip());
      }
    }
    return index;
  }

  /** Returns the names of the directories that hold a case of this family. */
  static List<String> directories() {
    try (var entries = Files.list(DIRECTORY.resolve("cases"))) {
      return entries
          .filter(entry -> Files.exists(entry.resolve("case.el")))
          .map(entry -> entry.getFileName().toString())
          .sorted()
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static OperationCase read(Path directory, String feature) {
    List<?> form = CaseForm.read(text(directory.resolve("case.el")));
    List<?> calls = CaseForm.list(form, ":steps");
    LocalDateTime time = LocalDateTime.parse(CaseForm.string(form, ":time").orElseThrow(), TIME);
    List<Step> steps = new ArrayList<>();
    for (Object element : calls.isEmpty() ? List.of(form) : calls) {
      List<?> step = (List<?>) element;
      // The clock stays where a step sets it.
      time = CaseForm.string(step, ":time").map(own -> LocalDateTime.parse(own, TIME)).orElse(time);
      String command = ((Symbol) CaseForm.value(step, ":command").orElseThrow()).name();
      steps.add(
          new Step(
              time,
              CaseForm.string(step, ":file").orElse(INPUT),
              CaseForm.string(
                  CaseForm.written(step, ":target").isPresent() ? step : form, ":target"),
              CaseForm.string(step, ":at"),
              command,
              CaseForm.list(step, ":arguments"),
              CaseForm.value(step, ":prefix"),
              CaseForm.string(step, ":input"),
              CaseForm.value(step, ":note")
                  .map(OperationCase::note)
                  .orElse(new NoteInput.Unasked()),
              CaseForm.string(step, ":type"),
              CaseForm.string(step, ":fails"),
              CaseForm.list(form, ":ids").stream().map(String.class::cast).toList(),
              !steps.isEmpty() && steps.getLast().command().equals(command)));
    }
    return new OperationCase(
        directory,
        directory.getFileName().toString(),
        feature,
        CaseForm.list(form, ":profiles").stream().map(one -> ((Symbol) one).name()).toList(),
        CaseForm.string(form, ":settings").orElse(""),
        steps,
        CaseForm.value(form, ":unchanged").isPresent());
  }

  private static NoteInput note(Object value) {
    return value instanceof String text ? new NoteInput.Text(text) : new NoteInput.Cancelled();
  }

  boolean fails() {
    return steps.stream().anyMatch(step -> step.fails().isPresent());
  }

  String input() {
    return text(directory.resolve(INPUT));
  }

  /** Returns the text that Emacs left under a profile. */
  String expected(String profile) {
    Path own = directory.resolve("expected." + profile + ".org");
    return text(Files.exists(own) ? own : directory.resolve("expected.org"));
  }

  /** Returns every file given to Emacs, by name; {@code sub/new.org} is in a directory. */
  Map<String, String> files() {
    Map<String, String> files = texts(directory.resolve("files"));
    files.put(INPUT, input());
    return files;
  }

  /** Returns every file that Emacs left under a profile, those it did not change included. */
  Map<String, String> expectedFiles(String profile) {
    Map<String, String> files = texts(directory.resolve("expected"));
    files.putAll(texts(directory.resolve("expected." + profile)));
    files.put(INPUT, expected(profile));
    return files;
  }

  /** Returns the variables of Org that no preference sets, with their values. */
  Map<String, Object> variables() {
    Map<String, Object> variables = new TreeMap<>();
    for (Object one :
        CaseForm.list(CaseForm.read(text(directory.resolve("case.el"))), ":variables")) {
      List<?> pair = (List<?>) one;
      variables.put(((Symbol) pair.get(0)).name(), pair.get(1));
    }
    return variables;
  }

  /** Returns the files under a directory, which may not exist. */
  static Map<String, String> texts(Path directory) {
    Map<String, String> texts = new TreeMap<>();
    if (Files.isDirectory(directory)) {
      try (var found = Files.walk(directory)) {
        for (Path file : found.filter(Files::isRegularFile).toList()) {
          texts.put(
              directory.relativize(file).toString().replace(File.separatorChar, '/'), text(file));
        }
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return texts;
  }

  private static String text(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public String toString() {
    return name;
  }
}
