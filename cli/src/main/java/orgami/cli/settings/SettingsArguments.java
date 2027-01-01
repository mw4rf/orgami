package orgami.cli.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.file.SettingsPart;

/**
 * What the command is asked. A wrong argument is an {@link IllegalArgumentException} whose message
 * is for the user and repeats no argument.
 *
 * @param file absolute
 * @param data the application directory, absolute; empty for {@code check} only. It need not exist.
 * @param home what {@code ~} stands for, absolute; empty for the home of the user
 * @param parts the parts to import; empty for those that the file has
 * @param roots the new place of folders, by their path as the file has it
 */
record SettingsArguments(
    Action action,
    Path file,
    Optional<Path> data,
    Optional<Path> home,
    boolean replace,
    Optional<Set<SettingsPart>> parts,
    Map<String, String> roots,
    boolean write) {
  enum Action {
    CHECK("check", Set.of()),
    EXPORT("export", Set.of(DATA, HOME, REPLACE)),
    IMPORT("import", Set.of(DATA, HOME, ONLY, ROOT, WRITE));

    private final String word;
    private final Set<String> options;

    Action(String word, Set<String> options) {
      this.word = word;
      this.options = options;
    }
  }

  static final String DATA = "--data";
  static final String HOME = "--home";
  static final String REPLACE = "--replace";
  static final String ONLY = "--only";
  static final String ROOT = "--root";
  static final String WRITE = "--write";

  private static final Set<String> FLAGS = Set.of(REPLACE, WRITE);

  /**
   * @param base where relative paths start
   */
  static SettingsArguments read(List<String> arguments, Path base) {
    Action action =
        Arrays.stream(Action.values())
            .filter(one -> !arguments.isEmpty() && one.word.equals(arguments.getFirst()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("check, export or import is expected"));
    List<String> files = new ArrayList<>();
    Map<String, String> options = new LinkedHashMap<>();
    Map<String, String> roots = new LinkedHashMap<>();
    for (int i = 1; i < arguments.size(); i++) {
      String argument = arguments.get(i);
      if (!argument.startsWith("--")) {
        files.add(argument);
        continue;
      }
      if (!action.options.contains(argument)) {
        throw new IllegalArgumentException("an unknown option for " + action.word);
      }
      String value = "";
      if (!FLAGS.contains(argument)) {
        i++;
        if (i == arguments.size()) {
          throw new IllegalArgumentException("a value is expected after " + argument);
        }
        value = arguments.get(i);
      }
      if (argument.equals(ROOT)) {
        addRoot(value, roots);
      } else if (options.put(argument, value) != null) {
        throw new IllegalArgumentException(argument + " is there twice");
      }
    }
    if (files.size() != 1) {
      throw new IllegalArgumentException("one file is expected");
    }
    if (action != Action.CHECK && !options.containsKey(DATA)) {
      throw new IllegalArgumentException(DATA + " is expected, with an application directory");
    }
    return new SettingsArguments(
        action,
        path(base, files.getFirst()),
        Optional.ofNullable(options.get(DATA)).map(name -> directory(base, name, action)),
        Optional.ofNullable(options.get(HOME)).map(name -> home(base, name)),
        options.containsKey(REPLACE),
        Optional.ofNullable(options.get(ONLY)).map(SettingsArguments::parts),
        roots,
        options.containsKey(WRITE));
  }

  private static void addRoot(String value, Map<String, String> roots) {
    int equals = value.indexOf('=');
    if (equals < 1 || equals == value.length() - 1) {
      throw new IllegalArgumentException("OLD=NEW is expected after " + ROOT);
    }
    if (roots.put(value.substring(0, equals), value.substring(equals + 1)) != null) {
      throw new IllegalArgumentException(ROOT + " is there twice for one folder");
    }
  }

  private static Set<SettingsPart> parts(String words) {
    Set<SettingsPart> parts = EnumSet.noneOf(SettingsPart.class);
    for (String word : words.split(",", -1)) {
      parts.add(
          SettingsPart.of(word)
              .orElseThrow(() ->
                  new IllegalArgumentException(
                      "after "
                          + ONLY
                          + ", expected some of "
                          + SettingsReport.words(SettingsPart.ALL))));
    }
    return parts;
  }

  private static Path path(Path base, String argument) {
    try {
      Path path = base.resolve(argument).normalize();
      if (!argument.isBlank() && path.getFileName() != null) {
        return path;
      }
    } catch (InvalidPathException e) {
      // Reported below.
    }
    throw new IllegalArgumentException("not a path of a file");
  }

  /** An import may make the directory; an export from one that is not there is a mistake. */
  private static Path directory(Path base, String argument, Action action) {
    Path path = path(base, argument);
    try {
      if (Files.isDirectory(path)) {
        return path.toRealPath();
      }
    } catch (IOException e) {
      throw new IllegalArgumentException("the application directory cannot be read");
    }
    if (action == Action.EXPORT || Files.exists(path)) {
      throw new IllegalArgumentException("the application directory is not a directory");
    }
    return path;
  }

  /** As it is given: the paths of the settings that start with it are written so too. */
  private static Path home(Path base, String argument) {
    Path path = path(base, argument);
    if (!Files.isDirectory(path)) {
      throw new IllegalArgumentException("the directory after " + HOME + " is not there");
    }
    return path;
  }

  /** Leaves out what the user wrote. */
  @Override
  public String toString() {
    return "SettingsArguments[" + action + "]";
  }
}
