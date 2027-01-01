package orgami.engine.settings.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.settings.file.ImportOutcome.Step;
import orgami.engine.settings.file.ImportPlan.AtNextStart;
import orgami.engine.settings.file.ImportPlan.Effect;
import orgami.engine.settings.file.ImportPlan.Place;
import orgami.engine.settings.file.ImportPlan.Planned;
import orgami.engine.settings.file.ImportPlan.Reason;
import orgami.engine.settings.file.ImportPlan.Refused;
import orgami.engine.settings.file.ImportPlan.Result;
import orgami.engine.settings.file.ImportPlan.SheetFate;
import orgami.engine.settings.file.ImportPlan.Write;
import orgami.engine.settings.file.SettingsFile.Palette;
import orgami.engine.settings.file.SettingsFile.Stylesheet;
import orgami.engine.settings.file.SettingsReader.Read;

class ImportPlanTest {
  private static final String HOME = "/home/bea";

  private static SettingsFile preferences(String text) {
    return new SettingsFile(
        Samples.HEAD, Optional.of(text), List.of(), Optional.empty(), Optional.empty(), Map.of());
  }

  private static SettingsFile with(String preferences, Stylesheet sheet) {
    return new SettingsFile(
        Samples.HEAD,
        Optional.of(preferences),
        List.of(),
        Optional.of(sheet),
        Optional.empty(),
        Map.of());
  }

  private static SettingsFile pinned(String preferences, String... places) {
    return new SettingsFile(
        Samples.HEAD,
        Optional.of(preferences),
        List.of(),
        Optional.empty(),
        Optional.of(List.of(places)),
        Map.of());
  }

  private static Result result(
      SettingsFile current, SettingsFile file, Map<String, String> roots, String... here) {
    return ImportPlan.of(
        current, new Read(file, 0), SettingsPart.ALL, roots, HOME, List.of(here)::contains);
  }

  private static ImportPlan plan(
      SettingsFile current, SettingsFile file, Map<String, String> roots, String... here) {
    return assertInstanceOf(Planned.class, result(current, file, roots, here)).plan();
  }

  private static String text(ImportPlan plan) {
    return plan.preferences().orElseThrow().text();
  }

  private static List<String> changes(String before, String after) {
    return plan(preferences(before), preferences(after), Map.of()).changes().stream()
        .map(change -> change.kind() + " " + change.key())
        .toList();
  }

  // --- What changes ----------------------------------------------------------------

  @Test
  void aKeyIsAddedATableRemovedAndAnotherOneChanged() {
    assertEquals(
        List.of(
            "ADDED ui.density",
            "CHANGED ui.theme",
            "ADDED ui.fonts.text_scale",
            "CHANGED workspace.roots",
            "REMOVED ui.language",
            "REMOVED git.enabled",
            "REMOVED git.repository"),
        changes(
            """
            [git]
            enabled = true
            repository = "~/org"
            [workspace]
            roots = ["~/a"]
            [ui]
            theme = "dark"
            language = "fr"
            fonts = { editor = "Serif" }
            """,
            """
            [ui]
            density = "compact"
            theme = "light"
            fonts = { editor = "Serif", text_scale = 2 }
            [workspace]
            roots = ["~/a", "~/b"]
            """));
  }

  @Test
  void anArrayOfTablesIsOneKey() {
    String one = "[[view]]\nname = \"A\"\n[[view.block]]\nquery = \"todo:A\"\n";
    String two = "[[view]]\nname = \"B\"\n[[view.block]]\nquery = \"todo:B\"\n";

    assertEquals(List.of("CHANGED view"), changes(one + two, one + two.replace("todo:B", "tag:b")));
    assertEquals(List.of("CHANGED view"), changes(one + two, one));
    assertEquals(List.of("ADDED view"), changes("", one + two));
    assertEquals(List.of("REMOVED view"), changes(one + two, ""));
    String sequence = "[[todo.sequence]]\nactive = [\"A\"]\ndone = [\"B\"]\n";
    assertEquals(List.of("ADDED todo.sequence"), changes("", sequence));
  }

  @Test
  void commentsAndOrderAreNoChangeAndTheTextIsReplacedAllTheSame() {
    String before = "[ui]\ntheme = \"dark\"\ndensity = \"compact\"\n";
    String after = "# Mine.\n[ui]\ndensity = 'compact' # small\ntheme = \"dark\"\n";

    ImportPlan plan = plan(preferences(before), preferences(after), Map.of());

    assertEquals(List.of(), plan.changes());
    assertEquals(after, text(plan));
    assertEquals(Optional.of(before), plan.preferences().orElseThrow().expected());
  }

  @Test
  void onANewComputerEveryKeyIsAdded() {
    String sample = Samples.repositoryFile("plan/examples/preferences.toml");
    ImportPlan plan = plan(Samples.EMPTY, preferences(sample), Map.of());

    assertTrue(plan.changes().size() > 50);
    assertTrue(plan.changes().stream().allMatch(one -> one.kind() == SettingsChange.Kind.ADDED));
    assertEquals(Optional.empty(), plan.preferences().orElseThrow().expected());
    assertEquals(sample, text(plan));
  }

  // --- Refusals --------------------------------------------------------------------

  @Test
  void preferencesWithAnErrorAreRefusedWithTheirLine() {
    String wrong = "[ui]\n\ntheme = 3\n";

    Refused ofFile =
        assertInstanceOf(Refused.class, result(Samples.EMPTY, preferences(wrong), Map.of()));
    assertEquals(Reason.PREFERENCES_OF_FILE_HAVE_ERRORS, ofFile.reason());
    assertEquals(3, ofFile.problems().getFirst().line());
    assertEquals("the preferences in the settings file have errors", ofFile.phrase().english());

    Refused here =
        assertInstanceOf(Refused.class, result(preferences(wrong), preferences(""), Map.of()));
    assertEquals(Reason.PREFERENCES_HERE_HAVE_ERRORS, here.reason());
    assertEquals(3, here.problems().getFirst().line());

    // It is so whatever is chosen: the file is refused as a whole.
    assertInstanceOf(
        Refused.class,
        ImportPlan.of(
            Samples.EMPTY,
            new Read(preferences(wrong), 0),
            Set.of(SettingsPart.PALETTES),
            Map.of(),
            HOME,
            _ -> false));
  }

  @Test
  void anAnswerIsAboutAFolderOfTheFileAndGivesAWholePath() {
    SettingsFile file = preferences("workspace.roots = [\"~/org\"]\n");
    for (Map<String, String> roots :
        List.of(
            Map.of("~/other", "/data"),
            Map.of("~/org", "data"),
            Map.of("~/org", ""),
            Map.of("", "/data"))) {
      Refused refused = assertInstanceOf(Refused.class, result(Samples.EMPTY, file, roots));
      assertEquals(Reason.NO_SUCH_FOLDER, refused.reason());
    }
    assertInstanceOf(Planned.class, result(Samples.EMPTY, file, Map.of("~/org/", "/data")));
  }

  // --- Folders ---------------------------------------------------------------------

  private static final String FOLDERS =
      """
      # Where it is.
      [workspace]
      roots = [
        "~/org", # all of it
        '/srv/shared',
      ]
      [notes]
      roots = ["notes"]
      [archive]
      location = "~/org/old/%s_archive::* Old"
      [git]
      repository = "~/org"
      executable = "/usr/bin/git"
      [ical]
      output = "~/org/out.ics"
      [calendar]
      ics = ["~/calendars", "~/org/club.ics", "own.ics"]
      [[view]]
      name = "~/org" # a name, and no path
      [[view.block]]
      query = "todo:A"
      [later]
      path = "~/org/later"
      """;

  @Test
  void thePathsUnderAFolderFollowItAndNothingElseChanges() {
    SettingsFile file =
        pinned(
            FOLDERS,
            "editor ~/org/notes/a b.org",
            "outline /srv/shared/b.org",
            "editor ~/c.org",
            "odd");

    ImportPlan plan =
        plan(
            Samples.EMPTY,
            file,
            Map.of("~/org", HOME + "/Documents/org"),
            "~/Documents/org",
            "/usr/bin/git",
            "~/c.org");

    String expected =
        FOLDERS
            .replace("  \"~/org\", #", "  \"~/Documents/org\", #")
            .replace("\"~/org/old/", "\"~/Documents/org/old/")
            .replace("repository = \"~/org\"", "repository = \"~/Documents/org\"")
            .replace("~/org/out.ics", "~/Documents/org/out.ics")
            .replace("~/org/club.ics", "~/Documents/org/club.ics");
    assertEquals(expected, text(plan));
    assertEquals(
        Optional.of(
            List.of(
                "editor ~/Documents/org/notes/a b.org",
                "outline /srv/shared/b.org",
                "editor ~/c.org",
                "odd")),
        plan.pinned());
    assertEquals(List.of("/srv/shared"), plan.missingRoots().stream().map(Place::written).toList());
    assertEquals(
        List.of(
            "workspace.roots ~/org ~/Documents/org true",
            "workspace.roots /srv/shared /srv/shared false",
            "git.repository ~/org ~/Documents/org true",
            "git.executable /usr/bin/git /usr/bin/git true",
            "ical.output ~/org/out.ics ~/Documents/org/out.ics false",
            "calendar.ics ~/calendars ~/calendars false",
            "calendar.ics ~/org/club.ics ~/Documents/org/club.ics false",
            "calendar.ics own.ics own.ics false",
            "- ~/org/notes/a b.org ~/Documents/org/notes/a b.org false",
            "- /srv/shared/b.org /srv/shared/b.org false",
            "- ~/c.org ~/c.org true"),
        plan.places().stream()
            .map(place ->
                place.key().map(PreferencePath::toString).orElse("-")
                    + " "
                    + place.written()
                    + " "
                    + place.now()
                    + " "
                    + place.here())
            .toList());
  }

  @Test
  void aPerCentSignIsDoubledInTheLocationOfAnArchiveAlone() {
    ImportPlan plan =
        plan(
            Samples.EMPTY,
            preferences(
                "workspace.roots = ['/a%b']\narchive.location = '/a%%b/%s_archive::'\n"
                    + "ical.output = '/a%b/c.ics'\n"),
            Map.of("/a%b", "/d%e"));

    assertEquals(
        "workspace.roots = [\"/d%e\"]\narchive.location = \"/d%%e/%s_archive::\"\n"
            + "ical.output = \"/d%e/c.ics\"\n",
        text(plan));
  }

  @Test
  void anArchiveCannotGoToAPlaceThatItsLocationCannotSay() {
    SettingsFile file =
        preferences("workspace.roots = ['/a']\narchive.location = '/a/%s_archive::'\n");
    Refused refused =
        assertInstanceOf(Refused.class, result(Samples.EMPTY, file, Map.of("/a", "/b::c")));
    assertEquals(Reason.NOT_REBASED, refused.reason());
  }

  /** Every key of {@link SettingsPaths}, with paths of both systems, in every order and layout. */
  @Test
  void onlyTheValuesUnderAFolderDifferAfterwards() {
    for (int seed = 0; seed < 400; seed++) {
      Random random = new Random(seed);
      StringBuilder before = new StringBuilder("# é start\n");
      StringBuilder after = new StringBuilder("# é start\n");
      String end = random.nextInt(4) == 0 ? "\r\n" : "\n";
      for (PreferencePath key : SettingsPaths.KEYS) {
        boolean list = List.of("workspace.roots", "calendar.ics").contains(key.toString());
        List<String> old = new ArrayList<>();
        List<String> now = new ArrayList<>();
        for (int i = list ? 1 + random.nextInt(3) : 1; i > 0; i--) {
          String rest = random.nextBoolean() ? "/sub é/x" + i + ".ics" : "/x#" + i;
          String tail = key.equals(SettingsPaths.ARCHIVE) ? "_%s::* A" : "";
          boolean follows = random.nextBoolean();
          old.add('"' + (follows ? "~/org" : "~/organ") + rest + tail + '"');
          now.add('"' + (follows ? "/srv/o" : "~/organ") + rest + tail + '"');
        }
        if (key.equals(SettingsPaths.ROOTS)) {
          old.addFirst("\"~/org\"");
          now.addFirst("\"/srv/o\"");
        }
        String gap = random.nextBoolean() ? " " : "  ";
        String comma = random.nextBoolean() || !list ? ", " : ", # ~/org/c" + end + "\t";
        String comment = random.nextBoolean() ? " # ~/org" : "";
        for (boolean isOld : List.of(true, false)) {
          List<String> values = isOld ? old : now;
          (isOld ? before : after)
              .append(key)
              .append(gap)
              .append("=")
              .append(gap)
              .append(list ? "[" + String.join(comma, values) + "]" : values.getFirst())
              .append(comment)
              .append(end);
        }
      }
      ImportPlan plan =
          plan(Samples.EMPTY, preferences(before.toString()), Map.of("~/org", "/srv/o"));
      assertEquals(after.toString(), text(plan), "seed " + seed);
    }
  }

  // --- Folders of another system -----------------------------------------------------

  private static final String FOREIGN = "C:\\Users\\ada\\org";

  private static final String FROM_ELSEWHERE =
      "\ufeff[workspace]\nroots = ['"
          + FOREIGN
          + "', '~/b'] # two\n[ical]\noutput = '"
          + FOREIGN
          + "\\out.ics'\n";

  /** A folder of the other system is an error of the preferences here, until it has a place. */
  @Test
  void aFolderOfAnotherSystemMustBeChosen() {
    ImportPlan asked = plan(Samples.EMPTY, preferences(FROM_ELSEWHERE), Map.of());
    assertFalse(asked.isReady());
    assertEquals(List.of(FOREIGN), asked.mustChoose());
    assertEquals(
        List.of(FOREIGN, "~/b"), asked.missingRoots().stream().map(Place::written).toList());

    ImportPlan chosen =
        plan(Samples.EMPTY, preferences(FROM_ELSEWHERE), Map.of(FOREIGN, HOME + "/org"));
    assertTrue(chosen.isReady());
    assertEquals(
        "\ufeff[workspace]\nroots = [\"~/org\", '~/b'] # two\n[ical]\noutput = \"~/org/out.ics\"\n",
        text(chosen));
    assertFalse(PreferencesDocument.of(Samples.bytes(text(chosen))).result().hasErrors());

    // Without the preferences nothing is to be chosen.
    Result others =
        ImportPlan.of(
            Samples.EMPTY,
            new Read(preferences(FROM_ELSEWHERE), 0),
            EnumSet.complementOf(EnumSet.of(SettingsPart.PREFERENCES)),
            Map.of(),
            HOME,
            _ -> false);
    assertTrue(assertInstanceOf(Planned.class, others).plan().isReady());
  }

  @Test
  void anotherErrorBesideAFolderOfAnotherSystemIsRefused() {
    for (String text :
        List.of(FROM_ELSEWHERE + "[ui]\ntheme = 3\n", "workspace.roots = ['org']\n")) {
      Refused refused =
          assertInstanceOf(Refused.class, result(Samples.EMPTY, preferences(text), Map.of()));
      assertEquals(Reason.PREFERENCES_OF_FILE_HAVE_ERRORS, refused.reason());
    }
  }

  // --- The stylesheet ------------------------------------------------------------------

  private static final PreferencePath GROUPS = PreferencePath.of("sidebar", "groups");

  private static ImportPlan withGroups(String root, String place, List<String> groups) {
    SettingsFile file =
        new SettingsFile(
            Samples.HEAD,
            Optional.of("[workspace]\nroots = ['" + root + "']\n"),
            List.of(),
            Optional.empty(),
            Optional.empty(),
            Map.of(GROUPS, groups, PreferencePath.of("journal", "parts"), groups));
    return plan(Samples.EMPTY, file, Map.of(root, place));
  }

  @Test
  void thePlacesOfTheArrangementFollowAFolderAndAreNotLookedFor() {
    List<String> groups =
        List.of(
            "section:VIEWS",
            "notes:~/org/notes/garden",
            "directory:~/org",
            "folder:/srv/org/a",
            "notes:~/organ",
            "any-word:~/org/a:b",
            "~/org/a",
            "odd word:~/org/a",
            "notes:org/a",
            "");

    ImportPlan plan = withGroups("~/org", "/data/org", groups);

    assertEquals(
        List.of(
            "section:VIEWS",
            "notes:/data/org/notes/garden",
            "directory:/data/org",
            "folder:/srv/org/a",
            "notes:~/organ",
            "any-word:/data/org/a:b",
            "~/org/a",
            "odd word:~/org/a",
            "notes:org/a",
            ""),
        plan.arrangement().orElseThrow().get(GROUPS));
    // A key that is not marked has words only.
    assertEquals(
        groups, plan.arrangement().orElseThrow().get(PreferencePath.of("journal", "parts")));
    assertEquals(List.of("~/org"), plan.places().stream().map(Place::written).toList());
    assertEquals(0, plan.unknown());
  }

  @Test
  void aPlaceOfTheArrangementFollowsAFolderOfAnotherSystem() {
    ImportPlan plan =
        withGroups(
            FOREIGN,
            HOME + "/files/org",
            List.of("directory:" + FOREIGN + "\\a\\b", "notes:C:\\Users\\ada\\other", "C:/a"));

    assertEquals(
        List.of("directory:~/files/org/a/b", "notes:C:\\Users\\ada\\other", "C:/a"),
        plan.arrangement().orElseThrow().get(GROUPS));
  }

  private static final Stylesheet SHEET = new Stylesheet("own.css", ".a { }\n");

  private static String naming(String stylesheet) {
    return "[ui]\n# mine\nuser_stylesheet = \"" + stylesheet + "\" # here\n";
  }

  @Test
  void aStylesheetWithARelativeNameIsWrittenAtThatName() {
    ImportPlan plan = plan(Samples.EMPTY, with(naming("own.css"), SHEET), Map.of());

    assertEquals(SheetFate.WRITTEN, plan.sheetFate());
    assertEquals(Optional.of(SHEET), plan.stylesheet());
    assertEquals(Effect.NEW, plan.sheetEffect());
    assertEquals(naming("own.css"), text(plan));
    assertTrue(plan.places().getFirst().here());
  }

  @ParameterizedTest
  @ValueSource(strings = {"/srv/styles/own.css", "~/own.css", "styles/own.css", "C:/x/own.css"})
  void aStylesheetElsewhereIsWrittenBesideThePreferencesIfNothingIsThere(String path) {
    ImportPlan absent = plan(Samples.EMPTY, with(naming(path), SHEET), Map.of());
    assertEquals(SheetFate.WRITTEN_BESIDE, absent.sheetFate());
    assertEquals(Optional.of(SHEET), absent.stylesheet());
    assertEquals(naming("own.css"), text(absent));
    Place place = absent.places().getFirst();
    assertEquals(
        List.of(path, "own.css", true), List.of(place.written(), place.now(), place.here()));

    ImportPlan there = plan(Samples.EMPTY, with(naming(path), SHEET), Map.of(), path);
    assertEquals(SheetFate.HERE, there.sheetFate());
    assertEquals(Optional.empty(), there.stylesheet());
    assertEquals(naming(path), text(there));

    ImportPlan alone =
        assertInstanceOf(
                Planned.class,
                ImportPlan.of(
                    Samples.EMPTY,
                    new Read(with(naming(path), SHEET), 0),
                    Set.of(SettingsPart.STYLESHEET),
                    Map.of(),
                    HOME,
                    _ -> false))
            .plan();
    assertEquals(SheetFate.NOT_WITHOUT_PREFERENCES, alone.sheetFate());
    assertEquals(Optional.empty(), alone.stylesheet());
    assertEquals(Optional.empty(), alone.preferences());
  }

  /** It is looked for where it will be, and not where it was. */
  @Test
  void aStylesheetUnderAFolderFollowsIt() {
    String text = "workspace.roots = [\"~/org\"]\nui.user_stylesheet = \"~/org/own.css\"\n";
    Map<String, String> roots = Map.of("~/org", "/srv/org");

    ImportPlan there =
        plan(Samples.EMPTY, with(text, SHEET), roots, "/srv/org", "/srv/org/own.css");
    assertEquals(SheetFate.HERE, there.sheetFate());
    assertEquals(text.replace("~/", "/srv/"), text(there));

    ImportPlan absent = plan(Samples.EMPTY, with(text, SHEET), roots, "/srv/org", "~/org/own.css");
    assertEquals(SheetFate.WRITTEN_BESIDE, absent.sheetFate());
    assertEquals(
        "workspace.roots = [\"/srv/org\"]\nui.user_stylesheet = \"own.css\"\n", text(absent));
  }

  @Test
  void anAddressIsNeverLookedFor() {
    List<String> asked = new ArrayList<>();
    SettingsFile file = with(naming("https://example.org/own.css"), SHEET);
    ImportPlan.of(
        Samples.EMPTY,
        new Read(file, 0),
        SettingsPart.ALL,
        Map.of(),
        HOME,
        path -> {
          asked.add(path);
          return true;
        });
    assertEquals(List.of("own.css"), asked);
  }

  // --- The other parts -----------------------------------------------------------------

  private static SettingsFile full() {
    Map<PreferencePath, Object> arrangement = new LinkedHashMap<>();
    arrangement.put(PreferencePath.of("window", "width"), 900.5);
    arrangement.put(PreferencePath.of("window", "height"), "high");
    arrangement.put(PreferencePath.of("sidebar", "groups"), List.of("views"));
    return new SettingsFile(
        Samples.HEAD,
        Optional.of(
            "[ui]\nlanguage = \"fr\"\nuser_stylesheet = \"own.css\"\n"
                + "[shortcuts]\n\"capture\" = \"Cmd-J\"\n"),
        List.of(new Palette("one", "a"), new Palette("Two", "é"), new Palette("three", "c")),
        Optional.of(SHEET),
        Optional.of(List.of("editor ~/a.org")),
        arrangement);
  }

  @Test
  void thePlanSaysWhatIsWrittenAndWhatItReplaces() {
    SettingsFile current =
        new SettingsFile(
            Samples.HEAD,
            Optional.empty(),
            List.of(new Palette("one", "a"), new Palette("two", "other")),
            Optional.empty(),
            Optional.empty(),
            Map.of());
    ImportPlan plan =
        assertInstanceOf(
                Planned.class,
                ImportPlan.of(
                    current,
                    new Read(full(), 4),
                    SettingsPart.ALL,
                    Map.of(),
                    HOME,
                    "own.css"::equals))
            .plan();

    assertEquals(
        List.of(Effect.SAME, Effect.NEW, Effect.REPLACES),
        plan.palettes().stream()
            .sorted((a, b) -> a.palette().name().compareToIgnoreCase(b.palette().name()))
            .map(ImportPlan.NewPalette::effect)
            .toList());
    assertEquals(Effect.REPLACES, plan.sheetEffect(), "a file that no preferences name");
    assertEquals(
        List.of(
            new Write(Step.FORMER, 1, OptionalLong.empty()),
            new Write(Step.PALETTES, 3, OptionalLong.of(4)),
            new Write(Step.STYLESHEET, 1, OptionalLong.of(7)),
            new Write(
                Step.PREFERENCES, 1, OptionalLong.of(full().preferences().orElseThrow().length())),
            new Write(Step.PINNED, 1, OptionalLong.empty()),
            new Write(Step.ARRANGEMENT, 2, OptionalLong.empty())),
        plan.writes());
    assertEquals(EnumSet.allOf(AtNextStart.class), plan.atNextStart());
    assertEquals(SettingsPart.ALL, plan.parts());
    assertEquals(Samples.HEAD, plan.head());
    // A height that is no number is left out, as a key that is not known is.
    assertEquals(5, plan.unknown());
    assertEquals(
        Set.of(PreferencePath.of("window", "width"), PreferencePath.of("sidebar", "groups")),
        plan.arrangement().orElseThrow().keySet());
  }

  @Test
  void onlyWhatIsChosenIsPlanned() {
    for (SettingsPart part : SettingsPart.values()) {
      ImportPlan plan =
          assertInstanceOf(
                  Planned.class,
                  ImportPlan.of(
                      Samples.EMPTY, new Read(full(), 0), Set.of(part), Map.of(), HOME, _ -> false))
              .plan();
      assertEquals(Set.of(part), plan.chosen());
      assertEquals(
          List.of(Step.FORMER, Step.valueOf(part.name())),
          plan.writes().stream().map(Write::step).toList());
      assertEquals(Optional.of(part), SettingsPart.of(part.word()));
    }
    assertEquals(Optional.empty(), SettingsPart.of("all"));
    assertEquals(
        Set.of(SettingsPart.PREFERENCES),
        plan(full(), preferences(""), Map.of()).chosen(),
        "what the file does not have is not taken");
  }

  @Test
  void aRestoreTakesBackWhatWasNotSetBefore() {
    ImportPlan plan =
        assertInstanceOf(
                Planned.class,
                ImportPlan.restoring(full(), new Read(Samples.EMPTY, 0), HOME, _ -> true))
            .plan();

    assertEquals("", text(plan));
    assertEquals(full().preferences(), plan.preferences().orElseThrow().expected());
    assertEquals(Optional.of(List.of()), plan.pinned());
    assertEquals(Optional.of(Map.of()), plan.arrangement());
    assertEquals(List.of(), plan.palettes());
    assertEquals(SheetFate.NONE, plan.sheetFate());

    ImportPlan nothing =
        assertInstanceOf(
                Planned.class,
                ImportPlan.restoring(Samples.EMPTY, new Read(Samples.EMPTY, 0), HOME, _ -> true))
            .plan();
    assertEquals(1, nothing.writes().size());
  }

  @Test
  void noDescriptionHoldsATextOfTheFile() {
    String mark = "zqxmark";
    String text =
        "[workspace]\nroots = ['~/zqxmark']\n[todo.keyword.zqxmark]\ncolor = 'blue'\n"
            + "[ui]\nuser_stylesheet = '/zqxmark/zqxmark.css'\n[zqxmark]\na = 1\n";
    SettingsFile file =
        new SettingsFile(
            Samples.HEAD,
            Optional.of(text),
            List.of(new Palette(mark, mark)),
            Optional.of(new Stylesheet(mark + ".css", mark)),
            Optional.of(List.of(mark + " /" + mark)),
            Map.of());
    ImportPlan plan = plan(preferences(text), file, Map.of("~/zqxmark", "/zqxmark2"));
    Result wrong =
        result(Samples.EMPTY, preferences("zqxmark = 1\nworkspace.roots = 'zqxmark'\n"), Map.of());
    assertInstanceOf(Refused.class, wrong);
    for (Object value :
        List.of(
            plan,
            new Planned(plan),
            plan.changes(),
            plan.places(),
            plan.palettes(),
            plan.preferences(),
            plan.writes(),
            SettingsPaths.in(PreferencesDocument.of(Samples.bytes(text))),
            wrong)) {
      assertFalse(value.toString().contains(mark), value.getClass().getName());
    }
  }
}
