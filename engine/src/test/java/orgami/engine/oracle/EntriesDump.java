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
import java.util.stream.Stream;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;

/**
 * What the entries of one file mean to Emacs: a dump {@code *.entries} of {@code
 * oracle/cases/agenda}, in the format of {@code oracle/README.md}. It is kept as lines: the tests
 * write the same lines from what the engine finds, so nothing in a dump can be overlooked.
 *
 * @param name path of the dump below that directory
 * @param source path of the Org file, which starts with {@code fixtures/} for a fixture
 * @param settings TOML that the run adds to the profile
 * @param properties the properties that the run asks for, if it names them
 * @param header the lines before the first entry, without the comment
 * @param entries the lines of each entry
 */
public record EntriesDump(
    String name,
    String source,
    String settings,
    Optional<List<String>> properties,
    List<String> header,
    List<List<String>> entries) {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.agenda.directory")));
  private static final String FIXTURES = "fixtures/";
  private static final String EXTENSION = ".entries";

  /** Emacs follows {@code #+SETUPFILE:} in this one; orgami does not (plan/ORG-FORMAT.md §7). */
  public static final String SETUP_FILE = "setup-file.org.entries";

  /** Returns the dump of each {@code *.entries} file, except {@link #SETUP_FILE}. */
  public static List<EntriesDump> all() {
    return names().stream()
        .filter(name -> !name.equals(SETUP_FILE))
        .map(EntriesDump::read)
        .toList();
  }

  /** Returns the names of the dumps that exist. */
  public static List<String> names() {
    try (Stream<Path> files = Files.walk(DIRECTORY)) {
      return files
          .map(file -> DIRECTORY.relativize(file).toString().replace('\\', '/'))
          .filter(file -> file.endsWith(EXTENSION))
          .sorted()
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static EntriesDump read(String name) {
    List<List<String>> blocks =
        Arrays.stream(text(DIRECTORY.resolve(name)).split("\n\n"))
            .map(block ->
                Arrays.stream(block.split("\n")).filter(line -> !line.startsWith("#")).toList())
            .toList();
    List<String> header = blocks.getFirst();
    String source = field(header, "source").orElseThrow();
    String run = run(source, name.substring(source.length(), name.length() - EXTENSION.length()));
    return new EntriesDump(
        name,
        source,
        lispString(run, ":settings\\s+").orElse(""),
        properties(run),
        header,
        blocks.subList(1, blocks.size()));
  }

  /** Returns the value of the first line of a name. */
  public static Optional<String> field(List<String> lines, String name) {
    return lines.stream()
        .filter(line -> line.startsWith(name + ":"))
        .map(line -> line.substring(name.length() + 1).strip())
        .findFirst();
  }

  public boolean isFixture() {
    return source.startsWith(FIXTURES);
  }

  public Preferences preferences() {
    String profile = field(header, "profile").orElseThrow();
    String text =
        switch (profile) {
          case "org-defaults" -> settings;
          case "sample-preferences" -> {
            if (!settings.isEmpty()) {
              throw new IllegalStateException(name + ": settings over a profile");
            }
            yield text(repository().resolve("fixtures/demo/preferences.toml"));
          }
          default -> throw new IllegalStateException(name + ": profile " + profile);
        };
    PreferencesResult result = new PreferencesReader().read(text);
    if (!orgami.engine.Files.problems(result).isEmpty()) {
      throw new IllegalStateException(name + ": " + result.problems());
    }
    return result.preferences();
  }

  /** Returns the file of the dump as the engine reads it. */
  public OrgFile file() {
    Path path = (isFixture() ? repository() : DIRECTORY).resolve(source);
    try {
      return switch (Utf8.decode(Files.readAllBytes(path))) {
        case Utf8.Decoded.Valid(SourceText text) ->
            new SettingsReader(preferences()).read(path, text);
        case Utf8.Decoded.Invalid(int offset) ->
            throw new IllegalStateException(source + ": invalid UTF-8 at byte " + offset);
      };
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Writes a line as Emacs does: a backslash is doubled, a control character is in hexadecimal. */
  public static String line(String name, String value) {
    StringBuilder out = new StringBuilder(name).append(':');
    if (!value.isEmpty()) {
      out.append(' ');
    }
    for (char c : value.toCharArray()) {
      if (c == '\\') {
        out.append("\\\\");
      } else if (Character.isISOControl(c)) {
        out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
      } else {
        out.append(c);
      }
    }
    return out.toString();
  }

  @Override
  public String toString() {
    return name;
  }

  /** Returns the form of {@code runs.el} that gives a dump, empty if the file declares none. */
  private static String run(String source, String suffix) {
    String name = suffix.isEmpty() ? "" : suffix.substring(1);
    return Arrays.stream(text(DIRECTORY.resolve("runs.el")).split("(?m)^ \\(:source "))
        .skip(1)
        .filter(form -> form.startsWith("\"" + source + "\""))
        .filter(form -> !form.contains(":now "))
        .filter(form -> lispString(form, ":name\\s+").orElse("").equals(name))
        .reduce((a, b) -> {
          throw new IllegalStateException("two runs for " + source);
        })
        .orElseGet(() -> {
          if (!name.isEmpty()) {
            throw new IllegalStateException("no run for " + source + suffix);
          }
          return "";
        });
  }

  private static Optional<List<String>> properties(String run) {
    Matcher list = Pattern.compile(":properties \\(([^)]*)\\)").matcher(run);
    return list.find()
        ? Optional.of(List.of(list.group(1).replace("\"", "").split(" ")))
        : Optional.empty();
  }

  private static Optional<String> lispString(String text, String before) {
    Matcher string = Pattern.compile(before + "\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(text);
    return string.find()
        ? Optional.of(string.group(1).replace("\\n", "\n").replace("\\\"", "\""))
        : Optional.empty();
  }

  private static Path repository() {
    return DIRECTORY.getParent().getParent().getParent();
  }

  private static String text(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
