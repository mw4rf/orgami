package orgami.cli.settings;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.StateDocument;
import orgami.store.Log;

class SettingsCommandTest {
  private static final Instant NOW = Instant.parse("2030-01-02T03:04:05.678Z");

  private static final String FORMER = "imports/20300102T030405Z.toml";

  /** In every name and text of the user here, and in no output. */
  private static final String MARK = "zqxmark";

  @TempDir private Path temporary;

  private final ByteArrayOutputStream out = new ByteArrayOutputStream();
  private final ByteArrayOutputStream err = new ByteArrayOutputStream();

  /** What the store and the engine log meanwhile. */
  private final List<String> log = new ArrayList<>();

  private Path base;
  private Path data;
  private Path home;

  @BeforeEach
  void makeDirectories() throws IOException {
    base = Files.createDirectories(temporary.toRealPath().resolve("base-" + MARK));
    home = Files.createDirectories(base.resolve("home"));
    data = Files.createDirectories(base.resolve("data"));
    Log.sendTo(Optional.of((_, _, message) -> log.add(message)));
  }

  @AfterEach
  void noWordOfTheUserWasShown() {
    Log.sendTo(Optional.empty());
    assertFalse(shown().contains(MARK), this::shown);
  }

  // --- The sample configuration --------------------------------------------------------

  @Test
  void theSampleGoesToAnotherDirectoryAsItIs() throws IOException {
    configure(sample());

    assertEquals(0, run("export", "--data", "data", "out.toml"), this::shown);
    List<String> exported = lines();
    assertEquals(List.of("format: 1", "orgami: dev", "system: unknown"), exported.subList(0, 3));
    assertTrue(
        exported.containsAll(
            List.of("palettes: 2, bytes 42", "pinned files: 2", "arrangement: keys 3")),
        this::shown);
    assertEquals(0, run("check", "out.toml"), this::shown);
    assertEquals(exported.subList(0, 9), without(lines(), "unknown keys, left out: 0"));

    Path otherHome = Files.createDirectories(base.resolve("other"));
    assertEquals(
        0, runAt(otherHome, "import", "out.toml", "--data", "new/orgami", "--write"), this::shown);
    Map<String, byte[]> expected = files(data);
    expected.compute(
        "places.toml",
        (_, content) ->
            text(content).replace(home.toString(), otherHome.toString()).getBytes(UTF_8));
    Map<String, byte[]> found = files(base.resolve("new/orgami"));
    assertTrue(found.containsKey(FORMER));
    found.remove(FORMER);
    assertEquals(expected.keySet(), found.keySet());
    expected.forEach((name, content) -> assertArrayEquals(content, found.get(name), name));
    assertTrue(
        lines()
            .containsAll(
                List.of(
                    "written: imports/<instant>.toml: the settings in force",
                    "written: themes/<name>.css: palettes 2",
                    "written: <name>.css",
                    "written: preferences.toml",
                    "written: places.toml: pinned files 2",
                    "written: state.toml: keys 3")),
        this::shown);
  }

  @Test
  void anImportWithoutWriteLeavesEverythingAsItWas() throws IOException {
    configure(sample());
    assertEquals(0, run("export", "--data", "data", "out.toml"));
    Path other = Files.createDirectories(base.resolve("there"));
    Files.writeString(other.resolve("preferences.toml"), "[ui]\ntheme = \"dark\"\n");
    Files.writeString(other.resolve("state.toml"), "[window]\nwidth = 3.0\n");
    List<String> before = everything(other);

    assertEquals(0, run("import", "out.toml", "--data", "there"), this::shown);
    assertEquals("nothing was written; --write does it", lines().getLast());
    assertTrue(lines().contains("to write: places.toml: pinned files 2"), this::shown);
    assertTrue(
        lines().stream().anyMatch(line -> line.startsWith("at the next start of orgami: pinned")));
    assertEquals(before, everything(other));

    assertEquals(0, run("import", "out.toml", "--data", "absent"), this::shown);
    assertFalse(Files.exists(base.resolve("absent")));
  }

  // --- What an import says and does -----------------------------------------------------

  @Test
  void changesAreCounted() throws IOException {
    Files.writeString(
        data.resolve("preferences.toml"),
        "[ui]\ntheme = \"dark\"\nlanguage = \"fr\"\n[todo]\ndefault = \"TODO\"\n");
    write(settings("[ui]\ntheme = \"light\"\nlanguage = \"fr\"\ndensity = \"compact\"\n"));

    assertEquals(0, run("import", "in.toml", "--data", "data"), this::shown);
    assertTrue(lines().contains("settings: added 1, removed 1, changed 1"), this::shown);
  }

  @Test
  void aFolderIsPointedToItsPlace() throws IOException {
    Files.createDirectories(home.resolve("org"));
    String missing = "/srv/" + MARK + "/work";
    write(
        settings(
            "[workspace]\nroots = [\"~/org\", \""
                + missing
                + "\"]\n"
                + "[ical]\noutput = \""
                + missing
                + "/out.ics\"\n"));

    assertEquals(0, run("import", "in.toml", "--data", "data"), this::shown);
    assertTrue(lines().contains("root 2: not here"), this::shown);
    assertFalse(shown().contains("root 1:"), this::shown);
    assertTrue(lines().contains("paths: 3, not here 2"), this::shown);

    Path place = Files.createDirectories(home.resolve("place-" + MARK));
    assertEquals(
        0,
        run("import", "in.toml", "--data", "data", "--root", missing + "=" + place, "--write"),
        this::shown);
    assertFalse(shown().contains("root "), this::shown);
    assertEquals(
        "[workspace]\nroots = [\"~/org\", \"~/place-"
            + MARK
            + "\"]\n"
            + "[ical]\noutput = \"~/place-"
            + MARK
            + "/out.ics\"\n",
        Files.readString(data.resolve("preferences.toml")));
  }

  @Test
  void theHomeIsTheOneThatIsGiven() throws IOException {
    Path other = Files.createDirectories(base.resolve("given-" + MARK));
    Files.createDirectories(other.resolve("org"));
    write(
        settings("[workspace]\nroots = [\"~/org\", \"~/work\"]\n")
            + "[places]\npinned = [\"editor ~/org/a.org\"]\n");

    assertEquals(0, run("import", "in.toml", "--data", "data"), this::shown);
    assertTrue(lines().contains("root 1: not here"), this::shown);
    String given = other.getFileName().toString();
    assertEquals(0, run("import", "in.toml", "--data", "data", "--home", given), this::shown);
    assertFalse(shown().contains("root 1:"), this::shown);
    assertTrue(lines().contains("root 2: not here"), this::shown);

    assertEquals(
        0,
        run(
            "import",
            "in.toml",
            "--data",
            "data",
            "--home",
            other.toString(),
            "--root",
            "~/work=" + other.resolve("org"),
            "--write"),
        this::shown);
    assertEquals(
        "[workspace]\nroots = [\"~/org\", \"~/org\"]\n",
        Files.readString(data.resolve("preferences.toml")));
    assertEquals(
        List.of("editor " + other.resolve("org/a.org")),
        StateDocument.parse(Files.readString(data.resolve("places.toml")))
            .orElseThrow()
            .value(PreferencePath.of("sidebar", "pinned"))
            .orElseThrow());
  }

  @Test
  void anExportWritesTheGivenHomeAsATilde() throws IOException {
    Path other = Files.createDirectories(base.resolve("given-" + MARK));
    Files.writeString(
        data.resolve("preferences.toml"),
        "[workspace]\nroots = [\"~/org\"]\ninclude = [\"**/*.toml\"]\n");
    Files.writeString(
        data.resolve("places.toml"),
        StateDocument.EMPTY
            .with(
                PreferencePath.of("sidebar", "pinned"),
                List.of("editor " + other.resolve("org/a.org")))
            .text());

    assertEquals(
        0, run("export", "--data", "data", "out.toml", "--home", other.toString()), this::shown);
    assertTrue(
        Files.readString(base.resolve("out.toml")).contains("pinned = [\"editor ~/org/a.org\"]"));
    // The workspace, where no export goes, is found with the same home.
    Files.createDirectories(other.resolve("org"));
    assertEquals(
        1,
        run("export", "--data", "data", other + "/org/a.toml", "--home", other.toString()),
        this::shown);
  }

  @Test
  void aFolderOfAnotherSystemMustBeGivenAPlace() throws IOException {
    // Of Windows elsewhere, and of the others on Windows.
    boolean windows = base.getFileSystem().getSeparator().equals("\\");
    String foreign = windows ? "/srv/" + MARK : "C:/" + MARK;
    write(settings("[workspace]\nroots = [\"" + foreign + "\"]\n"));

    assertEquals(0, run("check", "in.toml"), this::shown);
    assertTrue(lines().getLast().startsWith("folders with the path of another system: 1"));
    assertEquals(0, run("import", "in.toml", "--data", "data"), this::shown);
    assertTrue(shown().contains("root 1: not here, and the path of another system"), this::shown);
    assertTrue(shown().contains("not ready: "), this::shown);
    assertEquals(1, run("import", "in.toml", "--data", "data", "--write"), this::shown);
    assertEquals(Map.of(), files(data));
    assertEquals(
        0,
        run("import", "in.toml", "--data", "data", "--root", foreign + "=~/here", "--write"),
        this::shown);
    assertTrue(Files.readString(data.resolve("preferences.toml")).contains("\"~/here\""));
  }

  @Test
  void someParts() throws IOException {
    configure(sample());
    assertEquals(0, run("export", "--data", "data", "out.toml"));
    assertEquals(
        0,
        run("import", "out.toml", "--data", "new", "--only", "palettes,arrangement", "--write"),
        this::shown);
    assertTrue(lines().contains("parts to import: palettes, arrangement"), this::shown);
    assertEquals(
        List.of(FORMER, "state.toml", "themes/autre-" + MARK + ".css", "themes/" + MARK + ".css"),
        List.copyOf(files(base.resolve("new")).keySet()));

    write(settings("[ui]\ntheme = \"dark\"\n"));
    assertEquals(1, run("import", "in.toml", "--data", "absent", "--only", "palettes", "--write"));
    assertFalse(Files.exists(base.resolve("absent")));
  }

  @Test
  void anImportThatStopsSaysWhere() throws IOException {
    write(settings("[ui]\ntheme = \"dark\"\n"));
    Files.writeString(data.resolve("imports"), "in the way");
    assertEquals(1, run("import", "in.toml", "--data", "data", "--write"), this::shown);
    assertTrue(
        text(err).startsWith("settings: stopped at imports/<instant>.toml: a file of the settings"),
        this::shown);
    assertEquals(List.of("imports"), List.copyOf(files(data).keySet()));
  }

  // --- Refusals ---------------------------------------------------------------------------

  @Test
  void aFileThatIsNoneIsRefusedWithItsPlace() throws IOException {
    for (String wrong :
        List.of(
            MARK,
            MARK + " = 1\n",
            "[ui]\ntheme = \"" + MARK + "\"\n",
            "[orgami_settings]\nformat = \"" + MARK + "\"\n",
            "[orgami_settings]\nformat = 2\n[preferences]\ntext = \"" + MARK + "\"\n",
            head() + "[preferences]\n" + MARK + " = 1\n",
            head() + "[preferences]\ntext = [\"" + MARK + "\"]\n",
            head() + "[[palette]]\nname = \"../" + MARK + "\"\ntext = \"\"\n",
            head() + "[stylesheet]\nname = \"" + MARK + "\"\ntext = \"\"\n",
            head() + "[places]\npinned = [\"" + MARK + "\", 1]\n",
            head() + "[arrangement]\nwindow = \"" + MARK + "\"\n")) {
      write(wrong);
      assertEquals(1, run("check", "in.toml"), this::shown);
      assertEquals(1, text(err).lines().count(), this::shown);
      assertEquals("", text(out));
      assertEquals(1, run("import", "in.toml", "--data", "data", "--write"), this::shown);
    }
    assertTrue(text(err).startsWith("settings: line 4, column 1: "), this::shown);
    assertEquals(Map.of(), files(data));
  }

  @Test
  void preferencesWithErrorsAreToldByTheirPlace() throws IOException {
    String wrong = "# " + MARK + "\n[ui]\ntheme = \"" + MARK + "\"\n";
    write(settings(wrong));
    assertEquals(1, run("check", "in.toml"), this::shown);
    assertTrue(
        lines().contains("problems of the preferences: errors 1, warnings 0, notes 0"),
        this::shown);
    assertTrue(text(err).contains("error at line 3, column "), this::shown);
    assertEquals(1, run("import", "in.toml", "--data", "data", "--write"), this::shown);
    assertTrue(text(err).contains("error at line 3, column "), this::shown);
    assertEquals(Map.of(), files(data));

    Files.writeString(data.resolve("preferences.toml"), wrong);
    assertEquals(1, run("export", "--data", "data", "out.toml"), this::shown);
    assertTrue(text(err).contains("error at line 3, column "), this::shown);
    assertFalse(Files.exists(base.resolve("out.toml")));
    write(settings("[ui]\ntheme = \"dark\"\n"));
    assertEquals(1, run("import", "in.toml", "--data", "data", "--write"), this::shown);
    assertEquals(List.of("preferences.toml"), List.copyOf(files(data).keySet()));
  }

  @Test
  void anExportTakesNoOtherPlace() throws IOException {
    Path org = Files.createDirectories(base.resolve("org-" + MARK));
    Files.writeString(
        data.resolve("preferences.toml"),
        "[workspace]\nroots = [\""
            + org.toString().replace('\\', '/')
            + "\"]\n"
            + "include = [\"**/*.toml\"]\n");
    Files.writeString(base.resolve("there-" + MARK), MARK);
    List<String> before = everything(base);
    String name = org.getFileName().toString();
    for (String file :
        List.of(
            MARK + ".org",
            name + "/a.toml",
            name,
            "absent-" + MARK + "/a.toml",
            "data/preferences.toml",
            "data/a.toml")) {
      assertEquals(1, run("export", "--data", "data", file, "--replace"), this::shown);
      assertTrue(text(err).startsWith("settings: "), this::shown);
    }
    assertEquals(1, run("export", "--data", "data", "there-" + MARK), this::shown);
    assertTrue(text(err).contains("--replace replaces it"), this::shown);
    assertEquals(before, everything(base));

    assertEquals(0, run("export", "--data", "data", "there-" + MARK, "--replace"), this::shown);
    assertTrue(Files.readString(base.resolve("there-" + MARK)).startsWith("# orgami settings"));
  }

  @Test
  void whatIsLeftOutIsTold() throws IOException {
    Files.writeString(
        data.resolve("preferences.toml"), "[ui]\nuser_stylesheet = \"" + MARK + ".css\"\n");
    Files.createDirectories(data.resolve("themes"));
    Files.write(data.resolve("themes/" + MARK + ".css"), new byte[] {(byte) 0xff});
    assertEquals(0, run("export", "--data", "data", "out.toml"), this::shown);
    assertTrue(
        lines()
            .containsAll(List.of("palettes left out: 1", "stylesheet left out: it is not there")),
        this::shown);
  }

  @Test
  void theVersionIsPrintedOnlyIfItLooksLikeOne() throws IOException {
    for (String version : List.of("1.1.0 " + MARK, "", "1".repeat(41))) {
      write("[orgami_settings]\nformat = 1\norgami = \"" + version + "\"\n");
      assertEquals(0, run("check", "in.toml"));
      assertTrue(lines().contains("orgami: unknown"), this::shown);
    }
    write("[orgami_settings]\nformat = 1\norgami = \"1.2.0-beta\"\nsystem = \"" + MARK + "\"\n");
    assertEquals(0, run("check", "in.toml"));
    assertEquals(
        List.of("format: 1", "orgami: 1.2.0-beta", "system: unknown"), lines().subList(0, 3));
    assertTrue(lines().contains("unknown keys, left out: 1"), this::shown);
    write("[orgami_settings]\nformat = 1\nsystem = \"macos\"\n");
    assertEquals(0, run("check", "in.toml"));
    assertTrue(lines().contains("system: macos"), this::shown);
  }

  // --- Arguments -----------------------------------------------------------------------------

  @Test
  void wrongArgumentsAreRefusedWithoutBeingRepeated() throws IOException {
    write(settings("[ui]\ntheme = \"dark\"\n"));
    for (List<String> wrong :
        List.of(
            List.<String>of(),
            List.of(MARK),
            List.of("check"),
            List.of("check", "in.toml", MARK),
            List.of("check", MARK),
            List.of("check", "data"),
            List.of("check", "in.toml", "--data", "data"),
            List.of("check", "in.toml", "--" + MARK),
            List.of("export", MARK),
            List.of("export", "--data", "data"),
            List.of("export", "--data", MARK, "out.toml"),
            List.of("export", "--data", "data", "out.toml", "--write"),
            List.of("export", "--data", "data", "out.toml", "--home", MARK),
            List.of("check", "in.toml", "--home", "home"),
            List.of("import", "in.toml", "--data", "data", "--home"),
            List.of("import", "in.toml", "--data", "data", "--home", MARK),
            List.of("import", "in.toml", "--data", "data", "--home", "in.toml"),
            List.of("import", "in.toml", "--data", "data", "--home", ""),
            List.of("import", "in.toml"),
            List.of("import", "in.toml", "--data"),
            List.of("import", "in.toml", "--data", "in.toml"),
            List.of("import", "in.toml", "--data", "data", "--data", "data"),
            List.of("import", "in.toml", "--data", "data", "--only", MARK),
            List.of("import", "in.toml", "--data", "data", "--only", ""),
            List.of("import", "in.toml", "--data", "data", "--root", MARK),
            List.of("import", "in.toml", "--data", "data", "--root", "=" + MARK),
            List.of("import", "in.toml", "--data", "data", "--root", "a=b", "--root", "a=c"),
            List.of("import", "in.toml", "--data", "data", "--root", MARK + "=/" + MARK),
            List.of("import", "in.toml", "--data", "data", "--replace"))) {
      assertEquals(2, run(wrong.toArray(String[]::new)), this::shown);
      assertTrue(text(err).contains(SettingsCommand.USAGE.lines().findFirst().orElseThrow()));
      assertEquals("", text(out));
    }
    assertEquals(Map.of(), files(data));
  }

  @Test
  void theHelpHasTheCommandsAndTheWarning() {
    assertEquals(0, run("--help"));
    for (String words :
        List.of(
            "settings check",
            "settings export",
            "settings import",
            "--home",
            "while orgami runs")) {
      assertTrue(text(out).contains(words), words);
    }
  }

  // --- Helpers ---------------------------------------------------------------------------------

  private static String sample() throws IOException {
    return Files.readString(
                Path.of(System.getProperty("orgami.examples.directory"), "preferences.toml"))
            .replace("user_stylesheet = \"\"", "user_stylesheet = \"" + MARK + ".css\"")
        + "\n# "
        + MARK
        + "\n[later]\n"
        + MARK
        + " = 1\n";
  }

  private void configure(String preferences) throws IOException {
    Files.writeString(data.resolve("preferences.toml"), preferences);
    Files.createDirectories(data.resolve("themes"));
    Files.writeString(data.resolve("themes/" + MARK + ".css"), "/* " + MARK + " ''' */\r\n");
    Files.writeString(
        data.resolve("themes/autre-" + MARK + ".css"), ".root { /* " + MARK + " */ }");
    Files.writeString(data.resolve(MARK + ".css"), "/* " + MARK + " */");
    // As the application writes them.
    Files.writeString(
        data.resolve("places.toml"),
        StateDocument.EMPTY
            .with(
                PreferencePath.of("sidebar", "pinned"),
                List.of(
                    "editor " + home.resolve("org/" + MARK + ".org"),
                    "outline /srv/" + MARK + ".org"))
            .text());
    Files.writeString(
        data.resolve("state.toml"),
        "[window]\nwidth = 1280.0\n\n[sidebar]\ngroups = [\""
            + MARK
            + "\"]\n\n"
            + "[journal]\nlevel = \"week\"\n");
  }

  private static String head() {
    return "[orgami_settings]\nformat = 1\n";
  }

  private static String settings(String preferences) {
    return head() + "[preferences]\ntext = '''\n" + preferences + "'''\n";
  }

  private void write(String text) throws IOException {
    Files.writeString(base.resolve("in.toml"), text);
  }

  private static Map<String, byte[]> files(Path directory) throws IOException {
    Map<String, byte[]> found = new TreeMap<>();
    try (Stream<Path> paths = Files.walk(directory)) {
      for (Path path : paths.filter(Files::isRegularFile).toList()) {
        found.put(
            directory.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
      }
    }
    return found;
  }

  /** Each name, directories included, with its time and its content. */
  private static List<String> everything(Path directory) throws IOException {
    List<String> found = new ArrayList<>();
    try (Stream<Path> paths = Files.walk(directory)) {
      for (Path path : paths.sorted().toList()) {
        found.add(
            path
                + " "
                + Files.getLastModifiedTime(path)
                + (Files.isRegularFile(path) ? " " + Files.readString(path) : ""));
      }
    }
    return found;
  }

  private static List<String> without(List<String> lines, String line) {
    return lines.stream().filter(one -> !one.equals(line)).toList();
  }

  private int run(String... arguments) {
    return runAt(home, arguments);
  }

  /** What was shown before is looked at, and forgotten. */
  private int runAt(Path userHome, String... arguments) {
    assertFalse(shown().contains(MARK), this::shown);
    out.reset();
    err.reset();
    return SettingsCommand.run(
        List.of(arguments),
        new SettingsCommand.Surroundings(base, userHome, () -> NOW),
        new PrintStream(out, true, UTF_8),
        new PrintStream(err, true, UTF_8));
  }

  private List<String> lines() {
    return text(out).lines().toList();
  }

  private String shown() {
    return text(out) + text(err) + String.join("\n", log);
  }

  private static String text(ByteArrayOutputStream stream) {
    return stream.toString(UTF_8);
  }

  private static String text(byte[] content) {
    return new String(content, UTF_8);
  }
}
