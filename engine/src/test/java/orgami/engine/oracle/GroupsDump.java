package orgami.engine.oracle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;

/**
 * What a search for a tag finds in Emacs: a dump {@code *.matches} of {@code oracle/cases/groups},
 * in the format of {@code oracle/README.md}.
 *
 * @param name the name of the run
 * @param sources the names of the Org files
 * @param settings the preferences of the run, a TOML text
 * @param found the places of the entries, {@code file:line}, by the tag that is searched for; a tag
 *     for which Emacs fails is not there
 */
public record GroupsDump(
    String name, List<String> sources, String settings, Map<String, List<String>> found) {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.oracle.directory")))
          .resolve("cases/groups");
  private static final Pattern TEXT = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
  private static final Pattern FINDS =
      Pattern.compile("(?m)^tag: (.*)\nfinds:(.*)$", Pattern.UNIX_LINES);

  /** Returns the dumps of the runs of {@code runs.el}. */
  public static List<GroupsDump> all() {
    return Arrays.stream(text("runs.el").split("(?m)^ \\((?=:name )"))
        .skip(1)
        .map(GroupsDump::read)
        .toList();
  }

  private static GroupsDump read(String run) {
    String[] parts = run.split(":settings ", 2);
    List<String> names = texts(parts[0]);
    Map<String, List<String>> found = new LinkedHashMap<>();
    Matcher block = FINDS.matcher(text(names.getFirst() + ".matches"));
    while (block.find()) {
      String places = block.group(2).strip();
      found.put(block.group(1), places.isEmpty() ? List.of() : List.of(places.split(" ")));
    }
    return new GroupsDump(
        names.getFirst(),
        names.subList(1, names.size()),
        parts.length == 1
            ? ""
            : texts(parts[1]).getFirst().replace("\\n", "\n").replace("\\\"", "\""),
        found);
  }

  private static List<String> texts(String run) {
    return TEXT.matcher(run).results().map(text -> text.group(1)).toList();
  }

  public List<FileOutline> files() {
    return sources.stream()
        .map(source -> FileOutline.of(orgami.engine.Files.file(source, settings, text(source))))
        .toList();
  }

  public Preferences preferences() {
    return orgami.engine.Files.preferences(settings);
  }

  @Override
  public String toString() {
    return name;
  }

  private static String text(String name) {
    try {
      return Files.readString(DIRECTORY.resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
