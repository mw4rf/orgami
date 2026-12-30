package orgami.engine.oracle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/**
 * What Emacs says of the tasks of one file: a dump {@code *.stuck} or {@code *.blocked} of {@code
 * oracle/cases/tasks}, in the format of {@code oracle/README.md}.
 *
 * @param name the name of the dump
 * @param source the name of the Org file
 * @param settings the preferences of the run, a TOML text
 * @param lines the lines after the header, without the empty ones
 */
public record TasksDump(String name, String source, String settings, List<String> lines) {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.oracle.directory")))
          .resolve("cases/tasks");
  private static final Pattern FIELD =
      Pattern.compile("(:[a-z]+) (?:\"((?:[^\"\\\\]|\\\\.)*)\"|(\\w+))");

  /** Returns the dumps of a kind, one for each run of {@code runs.el}. */
  public static List<TasksDump> all(String kind) {
    List<TasksDump> dumps =
        Arrays.stream(text("runs.el").split("(?m)^ \\((?=:source )"))
            .skip(1)
            .filter(run -> field(run, ":dump").orElseThrow().equals(kind))
            .map(TasksDump::read)
            .toList();
    if (dumps.isEmpty()) {
      throw new IllegalStateException("no run gives " + kind);
    }
    return dumps;
  }

  private static TasksDump read(String run) {
    String source = field(run, ":source").orElseThrow();
    String name =
        Stream.of(Optional.of(source), field(run, ":name"), field(run, ":dump"))
            .flatMap(Optional::stream)
            .collect(Collectors.joining("."));
    List<String> lines =
        text(name)
            .lines()
            .filter(line -> !line.isEmpty() && !line.matches("(#|source:|setting:).*"))
            .toList();
    return new TasksDump(name, source, field(run, ":settings").orElse(""), lines);
  }

  public OrgFile file() {
    return orgami.engine.Files.file(source, settings, text(source));
  }

  public Preferences preferences() {
    return orgami.engine.Files.preferences(settings);
  }

  @Override
  public String toString() {
    return name;
  }

  private static Optional<String> field(String run, String key) {
    Matcher field = FIELD.matcher(run);
    while (field.find()) {
      if (field.group(1).equals(key)) {
        return Optional.of(
            field.group(3) != null
                ? field.group(3)
                : field.group(2).replace("\\n", "\n").replace("\\\"", "\""));
      }
    }
    return Optional.empty();
  }

  private static String text(String name) {
    try {
      return Files.readString(DIRECTORY.resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
