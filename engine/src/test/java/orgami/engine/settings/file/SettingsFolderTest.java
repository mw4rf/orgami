package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.StateDocument;
import orgami.engine.settings.file.ImportOutcome.Reason;
import orgami.engine.settings.file.ImportOutcome.Step;
import orgami.engine.settings.file.ImportOutcome.Stop;
import orgami.engine.settings.file.ImportOutcome.Written;
import orgami.engine.settings.file.ImportPlan.Planned;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFile.Platform;
import orgami.engine.settings.file.SettingsFolder.Former;
import orgami.engine.settings.file.SettingsFolder.Found;
import orgami.engine.settings.file.SettingsFolder.LeftOut;
import orgami.engine.settings.file.SettingsFolder.Missing;
import orgami.engine.settings.file.SettingsFolder.NotCollected;
import orgami.engine.settings.file.SettingsFolder.Sink;
import orgami.engine.settings.file.SettingsReader.Read;
import orgami.store.Log;

class SettingsFolderTest {
  private static final String MARK = "zqxmark";

  private static final Head HEAD = Samples.HEAD;

  private static final String FORMER = "imports/20270101T101500Z.toml";

  @TempDir private Path temporary;

  /** Two computers: an application directory and a home each. */
  private Path a;

  private Path homeA;
  private Path b;
  private Path homeB;
  private SettingsFolder folderA;
  private SettingsFolder folderB;

  @BeforeEach
  void twoComputers() throws IOException {
    homeA = Files.createDirectories(temporary.resolve("one/ada"));
    homeB = Files.createDirectories(temporary.resolve("two/bea"));
    a = homeA.resolve("Application/orgami");
    b = homeB.resolve("config/orgami");
    folderA = new SettingsFolder(a, homeA);
    folderB = new SettingsFolder(b, homeB);
  }

  private static void write(Path directory, String name, String text) throws IOException {
    Path file = directory.resolve(name);
    Files.createDirectories(file.getParent());
    Files.writeString(file, text);
  }

  private static String read(Path directory, String name) throws IOException {
    return Files.readString(directory.resolve(name));
  }

  /** Every file below a directory, with its content. */
  private static Map<String, String> files(Path directory) throws IOException {
    Map<String, String> found = new TreeMap<>();
    if (Files.exists(directory)) {
      try (Stream<Path> files = Files.walk(directory)) {
        for (Path file : files.filter(Files::isRegularFile).toList()) {
          found.put(
              directory.relativize(file).toString().replace('\\', '/'), Files.readString(file));
        }
      }
    }
    return found;
  }

  private static Head at(String instant) {
    return Head.of("1.1.0", Instant.parse(instant), Platform.LINUX);
  }

  private static SettingsFile collected(SettingsFolder folder) {
    return assertInstanceOf(Found.class, folder.collect(HEAD)).file();
  }

  /** As the file goes from one computer to the other: written and read. */
  private static Read carried(SettingsFile file) {
    return assertInstanceOf(
        Read.class, SettingsReader.read(Samples.written(file), Arrangement.PATHS));
  }

  private static ImportPlan plan(SettingsFolder folder, SettingsFile file) {
    return assertInstanceOf(
            Planned.class,
            ImportPlan.of(
                collected(folder),
                carried(file),
                SettingsPart.ALL,
                Map.of(),
                folder.home(),
                folder.exists()))
        .plan();
  }

  private static ImportOutcome restored(SettingsFolder folder, Head head) {
    Read former = assertInstanceOf(Read.class, folder.former().getFirst().content());
    ImportPlan plan =
        assertInstanceOf(
                Planned.class,
                ImportPlan.restoring(collected(folder), former, folder.home(), folder.exists()))
            .plan();
    return folder.apply(plan, folder.files(), head);
  }

  private void configureA() throws IOException {
    write(
        a,
        "preferences.toml",
        Samples.repositoryFile("plan/examples/preferences.toml")
                .replace("user_stylesheet = \"\"", "user_stylesheet = \"own.css\"")
            + "\n[later]\nkey = 1 # not known yet\n");
    write(a, "themes/mine.css", ".root { -og-accent: #7a1f3d; }\n");
    write(a, "themes/Été.css", ".root { -og-accent: '''; }\r\n");
    write(a, "own.css", "/* no line end */");
    write(
        a,
        "places.toml",
        // As the application writes it.
        StateDocument.EMPTY
            .with(
                PreferencePath.of("sidebar", "pinned"),
                List.of(
                    "editor " + homeA.resolve("org/notes/ideas.org"), "outline /srv/shared.org"))
            .text());
    write(
        a,
        "state.toml",
        """
        [window]
        width = 1280.0
        full_screen = false

        [sidebar]
        groups = ["notes", "views"]

        [journal]
        level = "week"
        """);
  }

  // --- From one computer to another ---------------------------------------------------

  @Test
  void theFilesAreTheSameOnAnotherComputerButForTheHome() throws IOException {
    configureA();

    ImportOutcome outcome = folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD);

    assertEquals(
        new ImportOutcome(
            List.of(
                new Written(Step.FORMER, 1),
                new Written(Step.PALETTES, 2),
                new Written(Step.STYLESHEET, 1),
                new Written(Step.PREFERENCES, 1),
                new Written(Step.PINNED, 2),
                new Written(Step.ARRANGEMENT, 4)),
            Optional.empty()),
        outcome);
    assertTrue(outcome.isComplete() && outcome.hasChanged());
    Map<String, String> expected = files(a);
    expected.computeIfPresent(
        "places.toml", (_, text) -> text.replace(homeA.toString(), homeB.toString()));
    Map<String, String> found = files(b);
    assertEquals(SettingsWriter.write(emptyAt(HEAD)), found.remove(FORMER));
    assertEquals(expected, found);
    for (String name : List.of("preferences.toml", "themes/Été.css", "own.css")) {
      assertArrayEquals(
          Files.readAllBytes(a.resolve(name)), Files.readAllBytes(b.resolve(name)), name);
    }
    assertFalse(SettingsWriter.write(collected(folderA)).contains(homeA.toString()));
  }

  private static SettingsFile emptyAt(Head head) {
    return new SettingsFile(
        head, Optional.empty(), List.of(), Optional.empty(), Optional.empty(), Map.of());
  }

  @Test
  void otherKeysOfTheStateAndOfThePlacesStay() throws IOException {
    configureA();
    write(
        b,
        "state.toml",
        "# b\n[window]\nx = 3.0\nwidth = 5\nheight = 7 # goes\n\n[reminders]\nseen = \"now\"\n");
    write(b, "places.toml", "[sidebar]\nrecent = [\"editor /r.org\"]\npinned = []\nother = 1\n");

    folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD);

    String state = read(b, "state.toml");
    assertTrue(state.startsWith("# b\n[window]\nx = 3.0\nwidth = 1280.0\n"), state);
    assertTrue(state.contains("seen = \"now\""), state);
    assertFalse(state.contains("height"), "it returns to its default");
    String places = read(b, "places.toml");
    assertTrue(places.contains("recent = [\"editor /r.org\"]"), places);
    assertTrue(places.contains("other = 1"), places);
    assertEquals(2, collected(folderB).pinned().orElseThrow().size());
  }

  @Test
  void anImportIsTakenBackByTheFormerSettings() throws IOException {
    configureA();
    write(b, "preferences.toml", "# b\n[ui]\ntheme = \"dark\"\n");
    write(b, "themes/mine.css", "/* b */");
    write(b, "own.css", "/* no preferences name it */");
    write(b, "state.toml", "[window]\nheight = 7\n");
    Map<String, String> before = files(b);

    assertTrue(
        folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD).isComplete());
    ImportOutcome outcome = restored(folderB, at("2027-01-02T00:00:00Z"));

    assertTrue(outcome.isComplete(), outcome.toString());
    Map<String, String> after = files(b);
    after.keySet().removeIf(name -> name.startsWith("imports/"));
    // What an import brought and nothing named before stays; no file is ever removed.
    assertEquals(".root { -og-accent: '''; }\r\n", after.remove("themes/Été.css"));
    assertEquals("[sidebar]\npinned = []\n", after.remove("places.toml"));
    assertEquals("7", after.remove("state.toml").replaceAll("(?s).*height = (\\d+)\\s.*", "$1"));
    before.remove("state.toml");
    assertEquals(before, after);
    assertEquals(
        Map.of(PreferencePath.of("window", "height"), 7L), collected(folderB).arrangement());

    // The restore can be taken back as well.
    assertTrue(restored(folderB, at("2027-01-03T00:00:00Z")).isComplete());
    assertEquals(read(a, "preferences.toml"), read(b, "preferences.toml"));
    assertEquals(read(a, "own.css"), read(b, "own.css"));
  }

  private static final PreferencePath GROUPS = PreferencePath.of("sidebar", "groups");

  private static String stateWith(String... groups) {
    return StateDocument.EMPTY.with(GROUPS, List.of(groups)).text();
  }

  private static Object groupsOnDisk(Path directory) throws IOException {
    return StateDocument.parse(read(directory, "state.toml")).orElseThrow().value(GROUPS).get();
  }

  @Test
  void thePlacesOfTheArrangementAreUnderTheHomeOfEachComputer() throws IOException {
    write(
        a,
        "state.toml",
        stateWith(
            "directory:" + homeA.resolve("a").resolve("b"),
            "folder:" + homeA,
            "notes:/srv/notes",
            "section:VIEWS"));

    SettingsFile file = collected(folderA);
    ImportOutcome outcome = folderB.apply(plan(folderB, file), folderB.files(), HEAD);

    assertEquals(
        List.of("directory:~/a/b", "folder:~", "notes:/srv/notes", "section:VIEWS"),
        file.arrangement().get(GROUPS));
    assertTrue(outcome.written().contains(new Written(Step.ARRANGEMENT, 1)));
    assertEquals(
        stateWith(
            "directory:" + homeB.resolve("a").resolve("b"),
            "folder:" + homeB,
            "notes:/srv/notes",
            "section:VIEWS"),
        read(b, "state.toml"));
  }

  @Test
  void aRestoreGivesBackThePlacesOfTheArrangement() throws IOException {
    write(a, "state.toml", stateWith("section:NOTES"));
    List<String> before =
        List.of("section:VIEWS", "notes:" + homeB.resolve("org/garden"), "directory:/srv/org");
    write(b, "state.toml", stateWith(before.toArray(String[]::new)));

    folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD);
    assertEquals(List.of("section:NOTES"), groupsOnDisk(b));
    assertTrue(read(b, FORMER).contains("notes:~/org/garden"));

    assertTrue(restored(folderB, at("2027-01-02T00:00:00Z")).isComplete());
    assertEquals(before, groupsOnDisk(b));
  }

  // --- Places in the folders of the workspace --------------------------------------------

  private static final PreferencePath PINNED = PreferencePath.of("sidebar", "pinned");

  private static String rootsAt(Object... folders) {
    return StateDocument.EMPTY
        .with(
            PreferencePath.of("workspace", "roots"),
            Stream.of(folders).map(Object::toString).toList())
        .text();
  }

  /** Writes each path as a pinned file and as a folder that is open in the sidebar. */
  private static void writePlaces(Path directory, Path... places) throws IOException {
    write(
        directory,
        "places.toml",
        StateDocument.EMPTY
            .with(PINNED, Stream.of(places).map(place -> "editor " + place).toList())
            .text());
    write(
        directory,
        "state.toml",
        stateWith(Stream.of(places).map(place -> "notes:" + place).toArray(String[]::new)));
  }

  private static void assertPlaces(SettingsFile file, String... places) {
    assertEquals(
        Optional.of(Stream.of(places).map(place -> "editor " + place).toList()), file.pinned());
    assertEquals(
        Stream.of(places).map(place -> "notes:" + place).toList(), file.arrangement().get(GROUPS));
  }

  @Test
  void aPlaceInAFolderOfTheWorkspaceBeginsAsTheFolderIsWritten() throws IOException {
    Path org = homeA.resolve("org");
    writePlaces(
        a, org.resolve("notes/a.org"), org, homeA.resolve("organ/b.org"), Path.of("/srv/c.org"));

    write(a, "preferences.toml", rootsAt(org));
    assertPlaces(
        collected(folderA), org + "/notes/a.org", org.toString(), "~/organ/b.org", "/srv/c.org");

    write(a, "preferences.toml", rootsAt(org + "/"));
    assertPlaces(
        collected(folderA), org + "/notes/a.org", org + "/", "~/organ/b.org", "/srv/c.org");

    for (String none : List.of(rootsAt("~/org"), rootsAt("/srv/other"), "[ui]\n")) {
      write(a, "preferences.toml", none);
      assertPlaces(collected(folderA), "~/org/notes/a.org", "~/org", "~/organ/b.org", "/srv/c.org");
    }
    Files.delete(a.resolve("preferences.toml"));
    assertPlaces(collected(folderA), "~/org/notes/a.org", "~/org", "~/organ/b.org", "/srv/c.org");
  }

  @Test
  void theInnermostFolderOfTheWorkspaceIsTheOneThatCounts() throws IOException {
    Path org = homeA.resolve("org");
    writePlaces(a, org.resolve("work/a.org"), org.resolve("b.org"));

    write(a, "preferences.toml", rootsAt(org, "~/org/work"));
    assertPlaces(collected(folderA), "~/org/work/a.org", org + "/b.org");

    write(a, "preferences.toml", rootsAt(org.resolve("work"), "~/org"));
    assertPlaces(collected(folderA), org + "/work/a.org", "~/org/b.org");
  }

  @Test
  void whatIsInAFolderWithAWholePathFollowsItToItsNewPlace() throws IOException {
    Path org = homeA.resolve("org");
    write(a, "preferences.toml", rootsAt(org));
    writePlaces(a, org.resolve("notes/a.org"), homeA.resolve("other/b.org"));
    Path there = homeB.resolve("work/org");

    ImportPlan plan =
        assertInstanceOf(
                Planned.class,
                ImportPlan.of(
                    collected(folderB),
                    carried(collected(folderA)),
                    SettingsPart.ALL,
                    Map.of(org.toString(), there.toString()),
                    folderB.home(),
                    folderB.exists()))
            .plan();
    assertTrue(folderB.apply(plan, folderB.files(), HEAD).isComplete());

    assertEquals(
        List.of("editor " + there.resolve("notes/a.org"), "editor " + homeB.resolve("other/b.org")),
        StateDocument.parse(read(b, "places.toml")).orElseThrow().value(PINNED).orElseThrow());
    assertEquals(
        List.of("notes:" + there.resolve("notes/a.org"), "notes:" + homeB.resolve("other/b.org")),
        groupsOnDisk(b));
  }

  /** The application has its places without the dots that a folder may be written with. */
  @Test
  void aRestoreGivesBackThePlacesHoweverTheFolderIsWritten() throws IOException {
    write(a, "preferences.toml", rootsAt("~/elsewhere"));
    writePlaces(a, homeA.resolve("elsewhere/x.org"));
    Path org = homeB.resolve("org");
    for (String folder :
        List.of(org.toString(), org + "/", homeB + "/x/../org", "~/org", "~/./org", "~")) {
      write(b, "preferences.toml", rootsAt(folder));
      writePlaces(b, org.resolve("notes/a.org"), org, Path.of("/srv/c.org"));
      final Map<String, String> before = files(b);

      folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD);
      assertFalse(read(b, "places.toml").contains("a.org"), folder);
      assertTrue(restored(folderB, at("2027-01-02T00:00:00Z")).isComplete(), folder);

      Map<String, String> after = files(b);
      after.keySet().removeIf(name -> name.startsWith("imports/"));
      before.keySet().removeIf(name -> name.startsWith("imports/"));
      assertEquals(before, after, folder);
    }
  }

  @Test
  void aRestoreOnAComputerThatHadNothingUndoesTheSettings() throws IOException {
    configureA();
    folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD);

    assertTrue(restored(folderB, at("2027-01-02T00:00:00Z")).isComplete());

    assertEquals("", read(b, "preferences.toml"));
    SettingsFile now = collected(folderB);
    assertEquals(Optional.of(List.of()), now.pinned());
    assertEquals(Map.of(), now.arrangement());
  }

  // --- Order and failures ----------------------------------------------------------------

  /** A sink that says what was there when it was called. */
  private final class Watching implements Sink {
    private final Sink files = folderB.files();
    private final List<String> calls = new ArrayList<>();

    private void note(String call) throws IOException {
      calls.add(call + " after " + files(b).keySet());
    }

    @Override
    public boolean preferences(String text, Optional<String> expected) throws IOException {
      note("preferences");
      return files.preferences(text, expected);
    }

    @Override
    public void pinned(List<String> places) throws IOException {
      note("pinned");
      files.pinned(places);
    }

    @Override
    public void arrangement(Map<PreferencePath, Object> values) throws IOException {
      note("arrangement");
      files.arrangement(values);
    }
  }

  @Test
  void theFormerSettingsAreWrittenFirstAndThePreferencesAfterWhatTheyName() throws IOException {
    configureA();
    Watching sink = new Watching();

    folderB.apply(plan(folderB, collected(folderA)), sink, HEAD);

    String sheets = FORMER + ", own.css, ";
    String themes = "themes/mine.css, themes/Été.css]";
    assertEquals(
        List.of(
            "preferences after [" + sheets + themes,
            "pinned after [" + sheets + "preferences.toml, " + themes,
            "arrangement after [" + sheets + "places.toml, preferences.toml, " + themes),
        sink.calls);
  }

  @Test
  void nothingIsChangedIfTheFormerSettingsCannotBeKept() throws IOException {
    configureA();
    write(b, "preferences.toml", "# b\n");
    // A file where the directory would be.
    write(b, "imports", "in the way");
    Map<String, String> before = files(b);

    ImportOutcome outcome = folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD);

    assertEquals(
        new ImportOutcome(List.of(), Optional.of(new Stop(Step.FORMER, Reason.NOT_WRITTEN))),
        outcome);
    assertFalse(outcome.isComplete() || outcome.hasChanged());
    assertEquals(before, files(b));
  }

  @Test
  void preferencesThatWereChangedSinceThePlanStopEverything() throws IOException {
    configureA();
    write(b, "preferences.toml", "# b\n");
    ImportPlan plan = plan(folderB, collected(folderA));
    write(b, "preferences.toml", "# of another\n");
    Map<String, String> before = files(b);

    ImportOutcome outcome = folderB.apply(plan, folderB.files(), HEAD);

    assertEquals(
        new ImportOutcome(
            List.of(), Optional.of(new Stop(Step.PREFERENCES, Reason.CHANGED_BY_ANOTHER))),
        outcome);
    assertEquals(before, files(b));
  }

  /** The other program writes after the first look, just before the preferences are replaced. */
  @Test
  void preferencesThatAreChangedDuringTheImportAreLeftAlone() throws IOException {
    configureA();
    for (boolean existed : List.of(true, false)) {
      Path data = temporary.resolve("data" + existed);
      if (existed) {
        write(data, "preferences.toml", "# b\n");
      }
      SettingsFolder folder = new SettingsFolder(data, homeB);
      Sink files = folder.files();
      Sink late =
          new Sink() {
            @Override
            public boolean preferences(String text, Optional<String> expected) throws IOException {
              write(data, "preferences.toml", "# of another\n");
              return files.preferences(text, expected);
            }

            @Override
            public void pinned(List<String> places) {
              throw new AssertionError();
            }

            @Override
            public void arrangement(Map<PreferencePath, Object> values) {
              throw new AssertionError();
            }
          };

      ImportOutcome outcome = folder.apply(plan(folder, collected(folderA)), late, HEAD);

      assertEquals(
          Optional.of(new Stop(Step.PREFERENCES, Reason.CHANGED_BY_ANOTHER)), outcome.stop());
      assertEquals(
          List.of(Step.FORMER, Step.PALETTES, Step.STYLESHEET),
          outcome.written().stream().map(Written::step).toList());
      assertEquals("# of another\n", read(data, "preferences.toml"));
    }
  }

  @Test
  void aFailureLaterSaysWhatWasWrittenBefore() throws IOException {
    configureA();
    Files.createDirectories(b.resolve("places.toml"));
    SettingsFile file = collected(folderA);
    ImportPlan plan =
        assertInstanceOf(
                Planned.class,
                ImportPlan.of(
                    Samples.EMPTY,
                    carried(file),
                    SettingsPart.ALL,
                    Map.of(),
                    folderB.home(),
                    folderB.exists()))
            .plan();
    assertEquals(
        Optional.of(new Stop(Step.FORMER, Reason.UNREADABLE_HERE)),
        folderB.apply(plan, folderB.files(), HEAD).stop());

    Files.delete(b.resolve("places.toml"));
    Sink files = folderB.files();
    ImportOutcome outcome =
        folderB.apply(
            plan,
            new Sink() {
              @Override
              public boolean preferences(String text, Optional<String> expected)
                  throws IOException {
                return files.preferences(text, expected);
              }

              @Override
              public void pinned(List<String> places) throws IOException {
                throw new IOException(MARK);
              }

              @Override
              public void arrangement(Map<PreferencePath, Object> values) {
                throw new AssertionError();
              }
            },
            HEAD);
    assertEquals(Optional.of(new Stop(Step.PINNED, Reason.NOT_WRITTEN)), outcome.stop());
    assertEquals(4, outcome.written().size());
  }

  @Test
  void aSheetThatTheCopyWouldNotHoldIsNotReplaced() throws IOException {
    configureA();
    // Not UTF-8: no settings file can carry it.
    Files.createDirectories(b.resolve("themes"));
    Files.write(b.resolve("themes/mine.css"), new byte[] {(byte) 0xe9});
    byte[] before = Files.readAllBytes(b.resolve("themes/mine.css"));

    ImportOutcome outcome = folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD);

    assertEquals(
        new ImportOutcome(List.of(), Optional.of(new Stop(Step.PALETTES, Reason.WOULD_BE_LOST))),
        outcome);
    assertArrayEquals(before, Files.readAllBytes(b.resolve("themes/mine.css")));
    assertFalse(Files.exists(b.resolve("imports")));

    // A second stylesheet, where the copy has room for the one that is named.
    Files.delete(b.resolve("themes/mine.css"));
    write(b, "preferences.toml", "ui.user_stylesheet = \"other.css\"\n");
    write(b, "other.css", "/* named */");
    write(b, "own.css", "/* not named */");
    assertEquals(
        Optional.of(new Stop(Step.STYLESHEET, Reason.WOULD_BE_LOST)),
        folderB.apply(plan(folderB, collected(folderA)), folderB.files(), HEAD).stop());
    assertEquals("/* not named */", read(b, "own.css"));
  }

  @Test
  void aPlanWithAFolderToChooseIsNotCarriedOut() throws IOException {
    SettingsFile file =
        new SettingsFile(
            HEAD,
            Optional.of("workspace.roots = ['C:\\org']\n"),
            List.of(),
            Optional.empty(),
            Optional.empty(),
            Map.of());

    ImportOutcome outcome = folderB.apply(plan(folderB, file), folderB.files(), HEAD);

    assertEquals(Optional.of(new Stop(Step.PREFERENCES, Reason.FOLDER_TO_CHOOSE)), outcome.stop());
    assertEquals(Map.of(), files(b));
  }

  @Test
  void aNameThatLeadsOutOfTheDirectoryIsNeverWritten() throws IOException {
    for (String name : List.of("../out", "..\\\\out", "a/../../out", "..", ".hidden", "/out")) {
      for (String part :
          List.of(
              "[[palette]]\nname = \"" + name + "\"\ntext = \"\"\n",
              "[stylesheet]\nname = \"" + name + ".css\"\ntext = \"\"\n")) {
        SettingsReader.Result result =
            SettingsReader.read(
                Samples.bytes("[orgami_settings]\nformat = 1\n" + part), Arrangement.PATHS);
        if (result instanceof Read read) {
          folderB.apply(plan(folderB, read.file()), folderB.files(), HEAD);
        }
        assertInstanceOf(SettingsReader.Refused.class, result, part);
      }
    }
    // Of a stylesheet, the preferences give a name as well: it is none that is written at.
    SettingsFile file =
        new SettingsFile(
            HEAD,
            Optional.of("ui.user_stylesheet = \"../out.css\"\n"),
            List.of(),
            Optional.of(new SettingsFile.Stylesheet("in.css", "a")),
            Optional.empty(),
            Map.of());
    assertTrue(folderB.apply(plan(folderB, file), folderB.files(), HEAD).isComplete());
    assertEquals("a", read(b, "in.css"));
    assertEquals("ui.user_stylesheet = \"in.css\"\n", read(b, "preferences.toml"));
    assertFalse(Files.exists(b.resolveSibling("out.css")));
  }

  // --- What is collected -------------------------------------------------------------------

  @Test
  void anEmptyDirectoryHasNoParts() throws IOException {
    assertEquals(new Found(emptyAt(HEAD), 0, Optional.empty()), folderB.collect(HEAD));
    write(b, "places.toml", "damaged = ");
    write(b, "state.toml", "[window]\nx = 1\nwidth = \"wide\"\n[sidebar]\ngroups = [1]\n");
    assertEquals(emptyAt(HEAD), collected(folderB));
    write(b, "preferences.toml", "");
    assertEquals(Optional.of(""), collected(folderB).preferences());
  }

  @Test
  void preferencesWithErrorsAreNotCollectedNorReplaced() throws IOException {
    write(b, "preferences.toml", "[ui]\n\ntheme = 3\n");

    NotCollected refused = assertInstanceOf(NotCollected.class, folderB.collect(HEAD));
    assertEquals(Missing.PREFERENCES_HAVE_ERRORS, refused.reason());
    assertEquals(3, refused.problems().getFirst().line());

    configureA();
    ImportPlan plan =
        assertInstanceOf(
                Planned.class,
                ImportPlan.of(
                    Samples.EMPTY,
                    carried(collected(folderA)),
                    SettingsPart.ALL,
                    Map.of(),
                    folderB.home(),
                    folderB.exists()))
            .plan();
    Map<String, String> before = files(b);
    assertEquals(
        Optional.of(new Stop(Step.FORMER, Reason.PREFERENCES_HERE_HAVE_ERRORS)),
        folderB.apply(plan, folderB.files(), HEAD).stop());
    assertEquals(before, files(b));

    // Not UTF-8, and a directory in the place of the file.
    Files.write(b.resolve("preferences.toml"), new byte[] {'#', (byte) 0xe9});
    assertEquals(
        Missing.PREFERENCES_HAVE_ERRORS,
        assertInstanceOf(NotCollected.class, folderB.collect(HEAD)).reason());
    Files.delete(b.resolve("preferences.toml"));
    Files.createDirectory(b.resolve("preferences.toml"));
    assertEquals(
        Missing.UNREADABLE, assertInstanceOf(NotCollected.class, folderB.collect(HEAD)).reason());
  }

  @Test
  void palettesThatCannotBeCarriedAreCounted() throws IOException {
    write(b, "themes/good.css", "a");
    write(b, "themes/largest.css", "a".repeat(SettingsFile.LARGEST_SHEET));
    write(b, "themes/large.css", "a".repeat(SettingsFile.LARGEST_SHEET + 1));
    write(b, "themes/con.css", "a");
    write(b, "themes/notes.txt", "no palette");
    write(b, "themes/.hidden.css", "no palette either");
    Files.createDirectories(b.resolve("themes/folder.css"));
    Files.write(b.resolve("themes/latin.css"), new byte[] {(byte) 0xe9});

    Found found = assertInstanceOf(Found.class, folderB.collect(HEAD));

    assertEquals(
        List.of("good", "largest"),
        found.file().palettes().stream().map(SettingsFile.Palette::name).toList());
    assertEquals(4, found.palettes());
  }

  @Test
  void atMostOneHundredPalettesAreCollectedAndNotMoreThanAFileHolds() throws IOException {
    for (int i = 0; i < 102; i++) {
      write(b, "themes/p%03d.css".formatted(i), "a");
    }
    Found found = assertInstanceOf(Found.class, folderB.collect(HEAD));
    assertEquals(100, found.file().palettes().size());
    assertEquals(2, found.palettes());

    for (int i = 0; i < 8; i++) {
      write(b, "themes/p%03d.css".formatted(i), "a".repeat(SettingsFile.LARGEST_SHEET));
    }
    assertEquals(
        Missing.TOO_LARGE, assertInstanceOf(NotCollected.class, folderB.collect(HEAD)).reason());
  }

  @Test
  void theStylesheetIsReadWhereThePreferencesNameIt() throws IOException {
    write(homeB, "styles/own.css", "home");
    write(b, "own.css", "beside");
    write(b, "styles/own.css", "below");
    for (Map.Entry<String, String> one :
        Map.of(
                "~/styles/own.css",
                "home",
                homeB.resolve("styles/own.css").toString(),
                "home",
                "own.css",
                "beside",
                "styles/own.css",
                "below")
            .entrySet()) {
      write(b, "preferences.toml", "ui.user_stylesheet = '" + one.getKey() + "'\n");
      assertEquals(
          Optional.of(new SettingsFile.Stylesheet("own.css", one.getValue())),
          collected(folderB).stylesheet());
    }
  }

  @Test
  void aStylesheetThatIsLeftOutHasItsReason() throws IOException {
    write(b, "large.css", "a".repeat(SettingsFile.LARGEST_SHEET + 1));
    write(b, "own.txt", "a");
    Files.createDirectories(b.resolve("folder.css"));
    for (Map.Entry<String, LeftOut> one :
        Map.of(
                "absent.css", LeftOut.MISSING,
                "absent", LeftOut.MISSING,
                "large.css", LeftOut.TOO_LARGE,
                "own.txt", LeftOut.NAME,
                "folder.css", LeftOut.UNREADABLE)
            .entrySet()) {
      write(b, "preferences.toml", "ui.user_stylesheet = \"" + one.getKey() + "\"\n");
      Found found = assertInstanceOf(Found.class, folderB.collect(HEAD));
      assertEquals(Optional.of(one.getValue()), found.stylesheet(), one.getKey());
      assertEquals(Optional.empty(), found.file().stylesheet());
    }
  }

  @Test
  void existsLooksWhereThePreferencesMean() throws IOException {
    write(homeB, "org/a.txt", "");
    write(b, "own.css", "");
    for (String here :
        List.of("~", "~/org", "~/org/a.txt", "own.css", homeB.toString(), "./themes/../own.css")) {
      assertTrue(folderB.exists().test(here), here);
    }
    for (String other : List.of("~/b", "org", "C:\\org", "a\0b", "~ada")) {
      assertFalse(folderB.exists().test(other), other);
    }
  }

  // --- The copies ----------------------------------------------------------------------------

  private List<String> copies() throws IOException {
    return files(b.resolve("imports")).keySet().stream().toList();
  }

  @Test
  void theSixthCopyRemovesTheOldest() throws IOException {
    assertFalse(folderB.hasFormer());
    assertEquals(List.of(), folderB.former());
    write(b, "imports/mine.toml", "not ours");
    for (int day = 1; day <= 6; day++) {
      write(b, "preferences.toml", "# " + day + "\n");
      assertTrue(folderB.keepFormer(at("2027-01-0" + day + "T10:15:00.5Z")).isComplete());
      assertEquals(Math.min(day, 5) + 1, copies().size());
    }
    assertFalse(copies().contains("20270101T101500Z.toml"));
    assertTrue(copies().contains("20270106T101500Z.toml"));
    assertTrue(copies().contains("mine.toml"));

    List<Former> former = folderB.former();
    assertTrue(folderB.hasFormer());
    assertEquals(5, former.size());
    assertEquals(Instant.parse("2027-01-06T10:15:00.5Z"), former.getFirst().instant());
    assertEquals(
        Optional.of("# 2\n"),
        assertInstanceOf(Read.class, former.getLast().content()).file().preferences());
  }

  /** A clock that stands still or goes back does not make the newest copy look older. */
  @Test
  void aCopyIsNeverOverwrittenAndTheLastOneIsTheNewest() throws IOException {
    for (String instant :
        List.of(
            "2027-01-01T10:15:00Z",
            "2027-01-01T10:15:00Z",
            "2026-01-01T00:00:00Z",
            "2026-01-01T00:00:00Z",
            "2026-01-01T00:00:00Z",
            "2026-01-01T00:00:00Z")) {
      write(b, "preferences.toml", "# " + folderB.former().size() + " " + instant + "\n");
      String now = read(b, "preferences.toml");
      assertTrue(folderB.keepFormer(at(instant)).isComplete());
      Former newest = folderB.former().getFirst();
      assertEquals(
          Optional.of(now), assertInstanceOf(Read.class, newest.content()).file().preferences());
      assertEquals(Instant.parse(instant), newest.instant());
    }
    assertEquals(
        Stream.of(2, 3, 4, 5, 6).map(i -> "20270101T101500Z-" + i + ".toml").toList(), copies());
  }

  @Test
  void aDamagedCopySaysWhy() throws IOException {
    write(b, FORMER, "damaged = ");
    Former former = folderB.former().getFirst();
    assertInstanceOf(SettingsReader.Refused.class, former.content());
    assertEquals(Instant.parse("2027-01-01T10:15:00Z"), former.instant());
  }

  @Test
  void aCopyHasAnInstant() {
    Head none = new Head(Optional.empty(), Optional.empty(), Optional.empty());
    assertThrows(IllegalArgumentException.class, () -> folderB.keepFormer(none));
    assertEquals(List.of(), folderB.former());
  }

  // --- What is not told ------------------------------------------------------------------------

  @Test
  void neitherTheLogNorADescriptionHasAPathOrAText() throws IOException {
    Path data = temporary.resolve(MARK + "/data");
    Path home = temporary.resolve(MARK);
    SettingsFolder folder = new SettingsFolder(data, home);
    String preferences = "workspace.roots = ['~/zqxmark']\nui.user_stylesheet = 'zqxmark.css'\n";
    write(data, "preferences.toml", preferences);
    write(data, "zqxmark.css", MARK);
    write(data, "themes/zqxmark.css", MARK);
    write(data, "places.toml", "sidebar.pinned = [\"editor " + home + "/zqxmark.org\"]\n");
    write(data, "state.toml", "journal.level = \"zqxmark\"\n");
    SettingsFile file = collected(folder);
    List<String> said = new ArrayList<>();
    Log.sendTo(Optional.of((_, source, message) -> said.add(source + ": " + message)));
    try {
      ImportPlan plan = plan(folder, file);
      said.add(folder.toString());
      said.add(folder.collect(HEAD).toString());
      said.add(plan.toString());
      said.add(folder.apply(plan, folder.files(), HEAD).toString());
      said.add(folder.former().toString());
      int fine = said.size();

      // Each way to fail.
      Files.createDirectory(data.resolve("imports/20280101T000000Z.toml"));
      said.add(folder.former().toString());
      said.add(folder.keepFormer(at("2027-02-01T00:00:00Z")).toString());
      Path places = data.resolve("places.toml");
      Files.delete(places);
      Files.createDirectory(places);
      said.add(folder.collect(HEAD).toString());
      said.add(folder.apply(plan, folder.files(), HEAD).toString());
      Files.delete(places);
      Sink failing =
          new Sink() {
            @Override
            public boolean preferences(String text, Optional<String> expected) throws IOException {
              throw new IOException(MARK, new IOException(data.toString()));
            }

            @Override
            public void pinned(List<String> all) {}

            @Override
            public void arrangement(Map<PreferencePath, Object> values) {}
          };
      said.add(folder.apply(plan, failing, HEAD).toString());
      write(data, "preferences.toml", "zqxmark = \n");
      said.add(folder.collect(HEAD).toString());
      assertTrue(said.size() > fine + 8, "the failures are logged");
    } finally {
      Log.sendTo(Optional.empty());
    }
    for (String text : said) {
      assertFalse(text.contains(MARK), text);
      assertFalse(text.contains(temporary.toString()), text);
    }
  }

  @Test
  void theCopyIsASettingsFileThatCanBeReadByHand() throws IOException {
    configureA();
    folderA.keepFormer(HEAD);
    byte[] content = Files.readAllBytes(a.resolve(FORMER));
    assertEquals(
        collected(folderA),
        assertInstanceOf(Read.class, SettingsReader.read(content, Arrangement.PATHS)).file());
    assertTrue(new String(content, StandardCharsets.UTF_8).startsWith("# orgami settings file."));
  }
}
