package orgami.engine.operations;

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
 * A case of the operations family (oracle/README.md): what Emacs did to a file.
 *
 * <p>The module of the oracle has a reader too, which its tests keep. This one is apart, as the
 * reader of the agenda family is: the module depends on the engine, and not the reverse. {@link
 * OracleReplayTest} compares the cases found here with {@code INDEX.md}, so that none is missed.
 *
 * @param feature the operation of plan/FIDELITY.md, such as {@code F01}
 * @param settings TOML on top of each profile
 * @param unchanged whether the finding is that Emacs writes nothing
 */
record OperationCase(
    String name,
    String feature,
    List<String> profiles,
    String settings,
    List<Step> steps,
    boolean unchanged) {
  private static final Path DIRECTORY = Path.of(System.getProperty("orgami.oracle.directory"));
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]", Locale.ROOT);

  /**
   * One command.
   *
   * @param target the title of the headline; empty for the start of the file
   * @param at a text of the entry in which one bar marks the cursor
   * @param arguments empty when the command asks for them
   * @param prefix a {@link Long}, or a list of one for C-u
   * @param input the keys typed at the prompts
   * @param note what is done with the note that the command asks for
   * @param fails the message of the error that ends the command
   */
  record Step(
      LocalDateTime time,
      Optional<String> target,
      Optional<String> at,
      String command,
      List<?> arguments,
      Optional<Object> prefix,
      Optional<String> input,
      NoteInput note,
      Optional<String> fails) {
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
    index().forEach((name, feature) -> cases.put(name, read(name, feature)));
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

  private static OperationCase read(String name, String feature) {
    List<?> form = CaseForm.read(text(DIRECTORY.resolve("cases").resolve(name).resolve("case.el")));
    List<?> calls = CaseForm.list(form, ":steps");
    LocalDateTime time = LocalDateTime.parse(CaseForm.string(form, ":time").orElseThrow(), TIME);
    List<Step> steps = new ArrayList<>();
    for (Object element : calls.isEmpty() ? List.of(form) : calls) {
      List<?> step = (List<?>) element;
      // The clock stays where a step sets it.
      time = CaseForm.string(step, ":time").map(own -> LocalDateTime.parse(own, TIME)).orElse(time);
      steps.add(
          new Step(
              time,
              CaseForm.string(
                  CaseForm.written(step, ":target").isPresent() ? step : form, ":target"),
              CaseForm.string(step, ":at"),
              ((Symbol) CaseForm.value(step, ":command").orElseThrow()).name(),
              CaseForm.list(step, ":arguments"),
              CaseForm.value(step, ":prefix"),
              CaseForm.string(step, ":input"),
              CaseForm.value(step, ":note")
                  .map(OperationCase::note)
                  .orElse(new NoteInput.Unasked()),
              CaseForm.string(step, ":fails")));
    }
    return new OperationCase(
        name,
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
    return text(directory().resolve("input.org"));
  }

  /** Returns the text that Emacs left under a profile. */
  String expected(String profile) {
    Path own = directory().resolve("expected." + profile + ".org");
    return text(Files.exists(own) ? own : directory().resolve("expected.org"));
  }

  private Path directory() {
    return DIRECTORY.resolve("cases").resolve(name);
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
