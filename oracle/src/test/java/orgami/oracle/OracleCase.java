package orgami.oracle;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;
import orgami.oracle.LispReader.Symbol;

/** One case directory, as described in {@code oracle/README.md}. */
record OracleCase(Path directory) {
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]", Locale.ROOT);

  private static final Symbol NIL = new Symbol("nil");

  String name() {
    return directory.getFileName().toString();
  }

  /** The text given to Emacs. */
  String input() throws IOException {
    return Files.readString(directory.resolve("input.org"));
  }

  /** The files given to Emacs beside {@code input.org}: name relative to its directory, text. */
  SortedMap<String, String> files() throws IOException {
    return read(directory.resolve("files"));
  }

  /**
   * Every file but {@code input.org} as Emacs left it under {@code profile}. One that is not in
   * {@link #files()} was created by the commands.
   */
  SortedMap<String, String> expectedFiles(String profile) throws IOException {
    SortedMap<String, String> expected = read(directory.resolve("expected"));
    expected.putAll(read(directory.resolve("expected." + profile)));
    return expected;
  }

  private static SortedMap<String, String> read(Path directory) throws IOException {
    SortedMap<String, String> texts = new TreeMap<>();
    if (Files.isDirectory(directory)) {
      try (Stream<Path> paths = Files.walk(directory)) {
        for (Path path : paths.filter(Files::isRegularFile).toList()) {
          String name = directory.relativize(path).toString().replace(File.separatorChar, '/');
          texts.put(name, Files.readString(path));
        }
      }
    }
    return texts;
  }

  /** The text Emacs produced under {@code profile}. */
  String expected(String profile) throws IOException {
    Path own = directory.resolve("expected." + profile + ".org");
    return Files.readString(Files.exists(own) ? own : directory.resolve("expected.org"));
  }

  LocalDateTime time() throws IOException {
    return LocalDateTime.parse((String) property(":time"), TIME);
  }

  /** Title of the headline the command is called on; empty for the start of the file. */
  Optional<String> target() throws IOException {
    return property(":target") instanceof String title ? Optional.of(title) : Optional.empty();
  }

  /** The only command of a case without {@code :steps}; {@link #steps()} serves every case. */
  String command() throws IOException {
    return ((Symbol) property(":command")).name();
  }

  List<?> arguments() throws IOException {
    return (List<?>) property(":arguments");
  }

  List<String> profiles() throws IOException {
    return ((List<?>) property(":profiles")).stream().map(p -> ((Symbol) p).name()).toList();
  }

  /** TOML on top of each profile. */
  Optional<String> settings() throws IOException {
    return value(form(), ":settings").map(String.class::cast);
  }

  /** The identifiers that the commands create, in turn. */
  List<String> ids() throws IOException {
    return value(form(), ":ids").stream()
        .flatMap(ids -> ((List<?>) ids).stream())
        .map(String.class::cast)
        .toList();
  }

  /** Org variables that no preference sets, with their values. */
  Map<String, Object> variables() throws IOException {
    Map<String, Object> variables = new LinkedHashMap<>();
    for (Object element :
        value(form(), ":variables").<List<?>>map(List.class::cast).orElse(List.of())) {
      List<?> pair = (List<?>) element;
      variables.put(((Symbol) pair.get(0)).name(), pair.get(1));
    }
    return variables;
  }

  /** Whether the finding is that the commands write nothing. */
  boolean unchanged() throws IOException {
    return value(form(), ":unchanged").isPresent();
  }

  /**
   * The commands to call in turn on the same text, at least one. A case without {@code :steps} is
   * its own only step.
   */
  List<Step> steps() throws IOException {
    List<?> form = form();
    List<?> steps = value(form, ":steps").<List<?>>map(List.class::cast).orElse(List.of(form));
    LocalDateTime time = time();
    List<Step> result = new ArrayList<>();
    for (Object element : steps) {
      List<?> step = (List<?>) element;
      // The clock stays where a step sets it.
      time = value(step, ":time").map(own -> LocalDateTime.parse((String) own, TIME)).orElse(time);
      result.add(
          new Step(
              time,
              value(step, ":file").map(String.class::cast).orElse("input.org"),
              step.contains(new Symbol(":target"))
                  ? value(step, ":target").map(String.class::cast)
                  : target(),
              value(step, ":at").map(String.class::cast),
              value(step, ":command").map(command -> ((Symbol) command).name()).orElseThrow(),
              argumentsOf(step),
              value(step, ":prefix"),
              value(step, ":input").map(String.class::cast),
              value(step, ":note").map(Note::of),
              value(step, ":type").map(String.class::cast),
              value(step, ":fails").map(String.class::cast)));
    }
    return List.copyOf(result);
  }

  /**
   * One call of a command.
   *
   * @param time the frozen time
   * @param file name of the file in which the command is called
   * @param target title of the headline; empty for the start of the file
   * @param at text of the entry in which one bar marks the cursor; empty for the headline itself
   * @param arguments empty when the command asks for them itself
   * @param prefix prefix argument as Emacs gets it: a {@link Long}, or a list of one for C-u
   * @param input keys typed at the prompts, in the notation of {@code kbd}
   * @param note what is done with the note the command asks for
   * @param type text inserted where the command leaves the cursor
   * @param fails message of the error that ends the command; what it wrote before remains
   */
  record Step(
      LocalDateTime time,
      String file,
      Optional<String> target,
      Optional<String> at,
      String command,
      Optional<List<?>> arguments,
      Optional<Object> prefix,
      Optional<String> input,
      Optional<Note> note,
      Optional<String> type,
      Optional<String> fails) {}

  /**
   * The end of a note.
   *
   * @param text the text stored, which may be the empty string; empty when the note is cancelled
   */
  record Note(Optional<String> text) {
    private static Note of(Object value) {
      return new Note(value instanceof String text ? Optional.of(text) : Optional.empty());
    }
  }

  private static Optional<List<?>> argumentsOf(List<?> step) {
    if (!step.contains(new Symbol(":arguments"))) {
      return Optional.empty();
    }
    return Optional.of(value(step, ":arguments").<List<?>>map(List.class::cast).orElse(List.of()));
  }

  private List<?> form() throws IOException {
    return (List<?>) LispReader.read(Files.readString(directory.resolve("case.el")));
  }

  /** The value of {@code key} in a property list; empty when it is absent or {@code nil}. */
  private static Optional<Object> value(List<?> form, String key) {
    int index = form.indexOf(new Symbol(key));
    return index < 0
        ? Optional.empty()
        : Optional.<Object>of(form.get(index + 1)).filter(value -> !value.equals(NIL));
  }

  private Object property(String key) throws IOException {
    List<?> form = form();
    int index = form.indexOf(new Symbol(key));
    if (index < 0) {
      throw new IllegalStateException(name() + ": no " + key);
    }
    return form.get(index + 1);
  }

  @Override
  public String toString() {
    return name();
  }
}
