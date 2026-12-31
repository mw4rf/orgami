package orgami.cli.apply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.index.WrittenPath;

/**
 * Some cases of the oracle, one at least for each feature, made by the command: the bytes are those
 * of Emacs. The operations themselves are replayed on every case by the tests of the engine.
 */
class ApplyOracleTest {
  private static final Path CASES =
      Path.of(System.getProperty("orgami.oracle.directory")).resolve("cases");
  private static final Path SAMPLE =
      Path.of(System.getProperty("orgami.examples.directory")).resolve("preferences.toml");
  private static final String DEFAULTS = "org-defaults";

  @TempDir private Path directory;

  /**
   * A case and the words of the command. In these, {@code @TEXT} stands for the entry whose
   * headline is the first one with the text, {@code #TEXT} for the number of the first line with
   * it, and {@code FILE@TEXT} for an entry of another file.
   */
  record Row(String name, String profile, List<String> words) {
    @Override
    public String toString() {
      return name + " " + profile;
    }
  }

  private static Stream<Row> both(String name, String... words) {
    return Stream.of(DEFAULTS, "sample-preferences")
        .map(profile -> new Row(name, profile, List.of(words)));
  }

  private static Stream<Row> defaults(String name, String... words) {
    return Stream.of(new Row(name, DEFAULTS, List.of(words)));
  }

  /** What a preference says is not an argument. */
  static Stream<Row> preferred() {
    return Stream.of(
            both("todo-done-without-time", "set-state", "@Walk", "--state", "DONE"),
            both("todo-remove-keeps-closed", "set-state", "@Walk", "--no-state"),
            both("repeat-to-state-set", "set-state", "@Walk", "--state", "DONE"),
            both("refile-first-child", "refile-entry", "@Walk", "--to", "@Plan"),
            both("refile-log-time", "refile-entry", "@Walk", "--to", "@Plan"),
            both("archive-reversed", "archive-add", "@Walk"),
            both("archive-context-none", "archive-add", "@Walk"),
            both("clock-in-drawer-from-two", "clock-in", "@Walk"),
            both("clock-rounding-start-exact", "clock-in", "@Walk"),
            both("checkbox-not-hierarchical", "toggle-checkbox", "@Walk", "--item", "#Deep"))
        .flatMap(rows -> rows);
  }

  static Stream<Row> rows() {
    String id = "11111111-1111-4111-8111-000000000001";
    return Stream.of(
            defaults("todo-done-log-none", "set-state", "@Walk", "--state", "DONE"),
            both(
                "todo-mark-note",
                "set-state",
                "@Walk",
                "--state",
                "WAIT",
                "--note",
                "Rain is forecast."),
            defaults("repeat-ten-steps", "set-state", "@Walk", "--state", "DONE", "--continue-far"),
            both(
                "state-with-properties-note",
                "set-state-with-properties",
                "@Walk",
                "--state",
                "WAIT",
                "--property",
                "Effort=1:00",
                "--note",
                "Rain is forecast."),
            both("priority-add-comment-tags", "set-priority", "@Walk", "--priority", "A"),
            both("tags-add-keeps-order", "set-tags", "@Walk", "--tags", "b:a"),
            both(
                "tags-everywhere-merge",
                "rename-tag",
                "input.org",
                "--tag",
                "work",
                "--to",
                "home"),
            both("tags-everywhere-remove", "remove-tag", "input.org", "--tag", "work"),
            both(
                "schedule-add-range",
                "set-planning-date",
                "@Walk",
                "--kind",
                "scheduled",
                "--date",
                "2024-03-05 09:30-11:00"),
            both(
                "deadline-add",
                "set-planning-date",
                "@Walk",
                "--kind",
                "deadline",
                "--date",
                "2024-03-05"),
            both("schedule-remove", "remove-planning-date", "@Walk", "--kind", "scheduled"),
            both(
                "deadline-warning-prompt",
                "set-warning",
                "@Walk",
                "--kind",
                "deadline",
                "--days",
                "4"),
            both("move-day-body", "move-timestamp", "@Walk", "--at", "#Meet", "--days", "3"),
            both("title-accents-crlf", "set-title", "@Walk", "--title", "\u00C9t\u00E9"),
            both("property-append", "set-property", "@Walk", "--key", "C", "--value", "3"),
            both(
                "property-file-level",
                "set-property",
                "input.org",
                "--key",
                "Effort",
                "--value",
                "1:00"),
            both("property-delete-one", "delete-property", "@Walk", "--key", "effort"),
            both("id-create", "ensure-id", "@Walk", "--id", id),
            both("id-file-level", "ensure-id", "input.org", "--id", id),
            both(
                "heading-after-subtree-blank-lines",
                "insert-heading",
                "@Walk",
                "--after",
                "--title",
                "New"),
            both("heading-before-first-headline", "insert-heading", "input.org", "--title", "New"),
            both("heading-todo", "insert-heading", "@Walk", "--after", "--task", "--title", "New"),
            both(
                "capture-priority",
                "capture-entry",
                "target.org",
                "--under",
                "Plan",
                "--position",
                "first",
                "--keyword",
                "TODO",
                "--priority",
                "A",
                "--tags",
                "a",
                "--title",
                "New"),
            both("capture-by-id", "capture-entry", "id:p", "--position", "first", "--title", "New"),
            both(
                "capture-datetree-empty-file",
                "capture-entry",
                "target.org",
                "--date-tree",
                "2024-02-29",
                "--position",
                "last",
                "--title",
                "New"),
            both("move-subtree-down-prefix-two", "move-subtree", "@Walk", "--siblings", "2"),
            both("refile-crlf", "refile-entry", "@Walk", "--to", "@Plan"),
            both(
                "refile-log-note",
                "refile-entry",
                "@Walk",
                "--to",
                "@Plan",
                "--log",
                "note",
                "--note",
                "Belongs there."),
            both(
                "refile-file-first-child",
                "refile-entry",
                "id:x",
                "--to",
                "target.org@Plan",
                "--first"),
            both("refile-file-new", "refile-entry", "@Walk", "--to", "new.org", "--create"),
            both("promote-entry-only", "promote-entry", "@Walk", "--alone"),
            both("demote-subtree-block", "demote-entry", "@Walk"),
            both("archive-new-file", "archive-add", "@Walk"),
            both("archive-existing-file", "archive-remove", "@Walk"),
            both("archive-location-heading-same-file-created", "archive-in-file", "@Walk"),
            both("archive-sibling-created", "archive-to-sibling", "@Walk"),
            both("ordered-add", "toggle-ordered", "@Walk"),
            both("ordered-remove", "toggle-ordered", "@Walk"),
            both("archive-tag-add", "toggle-archive-tag", "@Walk"),
            both("note-before-other-drawer", "add-note", "@Walk", "--note", "Rain is forecast."),
            both("clock-in-bare", "clock-in", "@Walk"),
            both(
                "clock-in-dangling-kept",
                "clock-in",
                "@Walk",
                "--close-running",
                "--end",
                "2024-02-28T10:30"),
            both("clock-in-dangling-cancelled", "clock-in", "@Walk", "--cancel-running"),
            both("cookie-command", "update-cookies", "@Walk"),
            both("cookie-command-all", "update-cookies", "input.org"),
            both(
                "checkbox-add-box",
                "toggle-checkbox",
                "@Walk",
                "--item",
                "#One",
                "--change",
                "presence"),
            both("cut-blank-lines", "delete-subtree", "@Walk"))
        .flatMap(rows -> rows);
  }

  @ParameterizedTest
  @MethodSource({"rows", "preferred"})
  void theBytesAreThoseOfEmacs(Row row) throws IOException {
    Path from = CASES.resolve(row.name());
    ApplyFiles files = new ApplyFiles(directory);
    Files.copy(from.resolve("input.org"), files.org.resolve("input.org"));
    if (Files.isDirectory(from.resolve("files"))) {
      for (Map.Entry<String, String> file : ApplyFiles.texts(from.resolve("files")).entrySet()) {
        files.write(file.getKey(), withHome(file.getValue(), files));
      }
    }
    String[] words = words(row, files);

    files.assertDryRun(0, words);
    assertTrue(files.out.contains("outcome  would be written\n"), files.out);
    String planned = after(files.out);

    int status = files.runAndWrite(words);

    assertEquals(0, status, () -> files.out + files.err);
    assertEquals(planned, after(files.out), "the dry run gave the same hashes");
    assertEquals(expected(from, row.profile(), files), files.texts());
    assertTrue(Files.isDirectory(files.data.resolve("journal")));
    assertTrue(Files.isDirectory(files.data.resolve("backups")));
  }

  private static String after(String output) {
    return String.join("\n", output.lines().filter(line -> line.startsWith("  after")).toList());
  }

  /** Emacs writes slashes in the files on every system. */
  private static String withHome(String text, ApplyFiles files) {
    return text.replace("/home/oracle", WrittenPath.of(files.home));
  }

  private static Map<String, String> expected(Path from, String profile, ApplyFiles files)
      throws IOException {
    Map<String, String> expected = new TreeMap<>();
    for (String name : List.of("expected", "expected." + profile)) {
      if (Files.isDirectory(from.resolve(name))) {
        expected.putAll(ApplyFiles.texts(from.resolve(name)));
      }
      Path input = from.resolve(name + ".org");
      if (Files.exists(input)) {
        expected.put("input.org", Files.readString(input));
      }
    }
    expected.replaceAll((_, text) -> withHome(text, files));
    return expected;
  }

  private String[] words(Row row, ApplyFiles files) throws IOException {
    String settings = Files.readString(CASES.resolve(row.name()).resolve("case.el"));
    var own =
        Pattern.compile(":settings \"((?:[^\"\\\\]|\\\\.)*)\"", Pattern.DOTALL).matcher(settings);
    String text = own.find() ? own.group(1).replace("\\\"", "\"") : "";
    boolean sample = !row.profile().equals(DEFAULTS);
    Path preferences = files.place.resolve("preferences.toml");
    Files.writeString(preferences, sample ? sampleWith(text) : text);
    Stream<String> words =
        row.words().stream()
            .map(word -> {
              int entry = word.indexOf('@');
              if (entry >= 0) {
                String file = entry == 0 ? "input.org" : word.substring(0, entry);
                return file + ":" + line(files, file, "*", word.substring(entry + 1));
              }
              return word.startsWith("#")
                  ? String.valueOf(line(files, "input.org", "", word.substring(1)))
                  : word;
            });
    return ApplyFiles.with(words.toArray(String[]::new), "--preferences", preferences.toString());
  }

  /** Puts the settings, each {@code table.key = value}, in the tables of the sample. */
  private static String sampleWith(String settings) throws IOException {
    List<String> given = settings.lines().map(String::strip).toList();
    List<String> sample = Files.readAllLines(SAMPLE);
    StringBuilder text = new StringBuilder();
    // Those of a table that the sample does not have.
    given.stream()
        .filter(setting ->
            sample.stream().noneMatch(line -> line.startsWith("[" + setting.split("\\.")[0] + "]")))
        .forEach(setting -> text.append(setting).append('\n'));
    String table = "";
    for (String line : sample) {
      if (line.startsWith("[")) {
        table = line.replaceAll("[\\[\\]]|#.*", "").strip() + ".";
        text.append(line).append('\n');
        for (String setting : given) {
          if (setting.startsWith(table)) {
            text.append(setting.substring(table.length())).append('\n');
          }
        }
        continue;
      }
      String key = table + line.split("=")[0].strip() + " ";
      if (given.stream().noneMatch(setting -> setting.startsWith(key))) {
        text.append(line).append('\n');
      }
    }
    return text.toString();
  }

  private static int line(ApplyFiles files, String file, String start, String text) {
    try {
      String[] lines = files.read(file).split("\n");
      for (int i = 0; i < lines.length; i++) {
        if (lines[i].startsWith(start) && lines[i].contains(text)) {
          return i + 1;
        }
      }
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    throw new AssertionError("no such line in " + Arrays.asList(file));
  }
}
