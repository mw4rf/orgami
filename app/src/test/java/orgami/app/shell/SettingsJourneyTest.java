package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.Screen;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.KeptPlaces.Place;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel;
import orgami.app.platform.FileSaver;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.settings.ImportReview;
import orgami.app.views.settings.RefusalSheet;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.file.Arrangement;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsPart;
import orgami.engine.settings.file.SettingsReader;

/**
 * The settings of one computer carried to another (plan/M17.md, the demo scenario): two homes, two
 * application directories, and a window on each as {@link Main} makes it, one after the other.
 */
@ExtendWith(HeadlessFx.class)
class SettingsJourneyTest {
  private static final PreferencePath WIDTH = PreferencePath.of("sidebar", "width");
  private static final PreferencePath GROUPS = PreferencePath.of("sidebar", "groups");
  private static final PreferencePath PARTS = PreferencePath.of("journal", "parts");

  /** Where the Org files are on the one computer and on the other, under the home of each. */
  private static final String PLACE_A = "zqxcabinet/org";

  private static final String PLACE_B = "zqxelsewhere/files/org";

  private static final String SHEET = "/* zqxsheet */ .entry-title { -fx-underline: true; }\n";
  private static final String MARKED = EventfulSession.MARKER;

  private final Messages messages = Messages.load(Language.ENGLISH);

  @TempDir private Path directory;
  private Computer a;
  private Computer b;
  private Path file;

  @BeforeEach
  void twoComputers() throws Exception {
    a = new Computer(directory.resolve("a"));
    b = new Computer(directory.resolve("b"));
    file = Files.createDirectories(directory.resolve("stick")).resolve("orgami-settings.toml");
  }

  @AfterEach
  void close() {
    a.stop();
    b.stop();
  }

  /** A home, an application directory, and the window on them while the application runs. */
  private final class Computer {
    final TestWorkspace files;

    /** What every run has logged, in the file of the log and on the console. */
    final StringBuilder logged = new StringBuilder();

    Session session;
    MainWindow window;
    Workbench workbench;
    Scene scene;
    private StateFile stateFile;
    private PlacesFile placesFile;
    private EventfulSession log;

    // What stands for the dialogs of the system: what each was asked, and what it answers.
    final List<String> asked = new ArrayList<>();
    Optional<FileSaver.Chosen> target = Optional.empty();
    Optional<Path> source = Optional.empty();
    Optional<Path> folder = Optional.empty();

    Computer(Path place) {
      files = new TestWorkspace(place);
      files.layout = Optional.empty();
    }

    Path data() {
      return files.data();
    }

    void put(Path at, String text) {
      files.write(at, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Copies the demonstration file, and two notes, to a place under the home. */
    void withOrgFiles(String place) {
      Path root = files.home().resolve(place);
      put(root.resolve("agenda/demo.org"), TestWorkspace.resource("/demo/demo.org"));
      put(root.resolve("notes/zqxnote.org"), "#+title: Zqx note\nWords.\n");
      put(root.resolve("notes/second.org"), "#+title: Second note\nWords.\n");
    }

    /** As {@link Main} starts the application. */
    void start() {
      log = new EventfulSession(files);
      stateFile = new StateFile(data());
      placesFile = new PlacesFile(data());
      files.lastSeen = stateFile.lastSeen();
      session = files.session(Optional.empty());
      WindowState before = stateFile.read();
      var places = placesFile.read();
      HeadlessFx.run(() ->
          session
              .stateProperty()
              .addListener(
                  new ChangeListener<SessionState>() {
                    @Override
                    public void changed(
                        ObservableValue<? extends SessionState> value,
                        SessionState old,
                        SessionState now) {
                      session.stateProperty().removeListener(this);
                      make(now.preferences(), before);
                      window.placesProperty().set(places);
                      window.placesProperty().addListener((_, _, kept) -> placesFile.save(kept));
                      fill();
                      window.onStateChange(stateFile::save);
                      window.stage().show();
                    }
                  }));
      session.start();
      HeadlessFx.waitUntil("window", () -> window != null && window.stage().isShowing());
      scene = HeadlessFx.call(() -> window.stage().getScene());
      TestWorkspace.await(
          session, state -> state.phase() instanceof Ready || state.phase() instanceof NoWorkspace);
      HeadlessFx.awaitLayout(scene);
    }

    private void make(Preferences preferences, WindowState before) {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              session.appearance(preferences),
              messages,
              new Commands(messages, preferences.shortcuts()),
              before.on(Screen.getScreens().stream().map(Screen::getVisualBounds).toList()));
    }

    private void fill() {
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, title, _, chosen) -> {
                asked.add(title);
                folder.ifPresent(chosen);
              });
      workbench.setFileSaver((_, title, name, chosen) -> {
        asked.add(title + "|" + name);
        target.ifPresent(chosen);
      });
      workbench.setFileOpener((_, title, chosen) -> {
        asked.add(title);
        source.ifPresent(chosen);
      });
      workbench.setKeeper(new WindowKeeper(stateFile, placesFile));
    }

    /** Closes the window and ends the application. */
    void stop() {
      if (window != null) {
        HeadlessFx.run(window.stage()::hide);
        window = null;
      }
      files.close();
      if (log != null) {
        stateFile.close();
        placesFile.close();
        logged.append(log.logged());
        log.close();
        log = null;
      }
    }

    // --- What the user does and sees -------------------------------------------------

    void run(CommandId id) {
      assertTrue(HeadlessFx.call(() -> window.commands().get(id).present().get()), id.name());
      assertFalse(HeadlessFx.call(() -> window.commands().get(id).disabled().get()), id.name());
      HeadlessFx.run(window.commands().get(id)::run);
      HeadlessFx.awaitLayout(scene);
    }

    <T extends Node> List<T> all(Class<T> type, String selector) {
      return HeadlessFx.call(() -> {
        scene.getRoot().applyCss();
        return scene.getRoot().lookupAll(selector).stream()
            .filter(type::isInstance)
            .filter(EntryWindow::isInSight)
            .map(type::cast)
            .toList();
      });
    }

    List<String> texts(String within) {
      return all(Labeled.class, within + " .label").stream()
          .map(label -> HeadlessFx.call(label::getText))
          .toList();
    }

    void press(String text) {
      Button button =
          all(Button.class, ".button").stream()
              .filter(one -> text.equals(HeadlessFx.call(one::getText)))
              .findFirst()
              .orElseThrow(() -> new AssertionError("no button " + text));
      assertFalse(HeadlessFx.call(button::isDisabled), text);
      HeadlessFx.run(button::fire);
      HeadlessFx.awaitLayout(scene);
    }

    void waitForSheet(Class<? extends Node> type) {
      HeadlessFx.waitUntil("sheet", () -> type.isInstance(scene.lookup(".settings-sheet")));
      HeadlessFx.awaitLayout(scene);
    }

    void waitForNoSheet() {
      HeadlessFx.waitUntil("no sheet", () -> !window.sheets().openProperty().get());
    }

    Optional<Banner> banner() {
      return HeadlessFx.call(() ->
          window.banners().banners().stream()
              .filter(one -> one.subject().kind() == Banner.Subject.Kind.SETTINGS_FILE)
              .findFirst());
    }

    Banner waitForBanner(String title) {
      HeadlessFx.waitUntil(
          title,
          () ->
              window.banners().banners().stream()
                  .anyMatch(one ->
                      one.subject().kind() == Banner.Subject.Kind.SETTINGS_FILE
                          && one.title().equals(title)));
      return banner().orElseThrow();
    }

    String exportTo(Path to) {
      target = Optional.of(new FileSaver.Chosen(to, false));
      run(CommandId.EXPORT_SETTINGS);
      Label status = (Label) HeadlessFx.call(() -> scene.lookup(".settings-status"));
      HeadlessFx.waitUntil("export", () -> !status.getText().isEmpty());
      return HeadlessFx.call(status::getText);
    }

    void review(Path from) {
      source = Optional.of(from);
      run(CommandId.IMPORT_SETTINGS);
      waitForSheet(ImportReview.class);
    }

    /** Waits until the review knows the folder that was chosen. */
    void waitForPlace() {
      HeadlessFx.waitUntil(
          "place",
          () ->
              scene.getRoot().lookupAll(".settings-folder .label").stream()
                  .anyMatch(node -> ((Labeled) node).getText().startsWith("On this computer: ")));
    }

    void restore() {
      run(CommandId.RESTORE_SETTINGS);
      assertTrue(
          texts(".sheet").stream().anyMatch(text -> text.startsWith("Put back the settings of ")),
          () -> texts(".sheet").toString());
      press("Restore");
      waitForBanner("Settings restored");
    }

    SessionState state() {
      return HeadlessFx.call(() -> session.stateProperty().get());
    }

    String palette() {
      return HeadlessFx.call(
          () -> session.appearance(session.stateProperty().get().preferences()).palette());
    }

    List<Path> pins() {
      return HeadlessFx.call(() -> window.placesProperty().get().pinned()).stream()
          .map(Place::file)
          .toList();
    }

    WindowState arranged() {
      return HeadlessFx.call(window::state);
    }

    // --- The files of the application --------------------------------------------------

    Map<PreferencePath, Object> arrangementOnDisk() {
      try (StateFile state = new StateFile(data())) {
        return state.arrangement();
      }
    }

    List<Path> pinsOnDisk() {
      try (PlacesFile places = new PlacesFile(data())) {
        return places.pinned().stream().map(Place::file).toList();
      }
    }

    /**
     * Every file and folder of the application directory with its content and its time, without the
     * log, which says that a file was refused. What the window has not written yet is written
     * first.
     */
    Map<String, String> directory() {
      stateFile.flush();
      placesFile.flush();
      Map<String, String> found = new TreeMap<>();
      files
          .disk()
          .forEach((path, content) -> {
            if (path.startsWith(data()) && !path.startsWith(data().resolve("logs"))) {
              found.put(data().relativize(path).toString(), content);
            }
          });
      return found;
    }
  }

  private static SettingsFile read(Path file) throws Exception {
    SettingsReader.Read read =
        assertInstanceOf(
            SettingsReader.Read.class,
            SettingsReader.read(Files.readAllBytes(file), Arrangement.PATHS));
    assertEquals(0, read.unknown());
    return read.file();
  }

  // --- The sample configuration ---------------------------------------------------------

  /** The preferences of the sample, whose folder is at another place, with all that they name. */
  private void configureA() {
    a.withOrgFiles(PLACE_A);
    a.files.preferences(
        "# zqxcomment of the user\n"
            + TestWorkspace.resource("/demo/preferences.toml")
                .replace("~/org", "~/" + PLACE_A)
                .replace("[git]\n", "[git]\ncommit = \"manual\"\nsync = \"manual\"\n")
                .replace(
                    "user_stylesheet = \"\"",
                    "user_stylesheet = \"own.css\"\npalette = \"zqxmine\"\nzqxlater = 1"));
    a.put(a.data().resolve("themes/zqxmine.css"), paletteText());
    a.put(a.data().resolve("own.css"), SHEET);
  }

  private static String paletteText() {
    return "/* zqxpalette */\n" + TestWorkspace.palette("green");
  }

  /** Two pins, a sidebar of another width with a closed group, and a folded part of the Journal. */
  private void arrangeA() {
    Path root = a.files.home().resolve(PLACE_A);
    for (String name : List.of("notes/zqxnote.org", "agenda/demo.org")) {
      HeadlessFx.run(() -> a.workbench.openFile(root.resolve(name)));
      HeadlessFx.awaitLayout(a.scene);
      a.run(CommandId.PIN);
    }
    a.run(CommandId.TOGGLE_SIDEBAR);
    Node divider = a.all(Node.class, ".pane-divider").getFirst();
    double before = a.arranged().panes().sidebarWidth();
    HeadlessFx.drag(divider, -40, 0);
    HeadlessFx.waitUntil("width", () -> a.window.state().panes().sidebarWidth() != before);
    HeadlessFx.click(
        a.scene,
        () ->
            a.scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(EntryWindow::isInSight)
                .filter(row ->
                    row.lookup(".sidebar-name") instanceof Labeled name
                        && name.getText().equals(messages.text("sidebar.views")))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil("group", () -> !a.window.state().sidebarGroups().isEmpty());
    a.run(CommandId.TOGGLE_SIDEBAR);

    a.run(CommandId.SHOW_JOURNAL);
    HeadlessFx.waitUntil("journal", () -> a.workbench.journalView().isReady());
    HeadlessFx.awaitLayout(a.scene);
    HeadlessFx.run(() -> a.workbench.journalView().focusLines());
    HeadlessFx.type(KeyCode.HOME, KeyCode.LEFT, KeyCode.SPACE);
    HeadlessFx.waitUntil("part", () -> !a.window.state().journal().parts().isEmpty());
  }

  @Test
  void theSampleConfigurationGoesToAnotherComputerAndBack() throws Exception {
    // 1. The first computer, as its user has it.
    configureA();
    a.start();
    arrangeA();
    WindowState arranged = a.arranged();
    SessionState ofA = a.state();
    String paletteOfA = a.palette();
    assertTrue(paletteOfA.startsWith("data:"));
    final String preferencesOfA = a.files.read(a.files.preferencesFile());

    // 2. The export.
    String said = a.exportTo(file);
    assertEquals(
        "Settings exported: preferences, 1 palette, a stylesheet, 2 pinned files, the arrangement",
        said);
    assertEquals(List.of("Export the settings|orgami-settings.toml"), a.asked);
    assertEquals(Optional.empty(), a.banner());
    SettingsFile exported = read(file);
    assertEquals(SettingsPart.ALL, SettingsPart.in(exported));
    assertEquals(Optional.of(preferencesOfA), exported.preferences());
    a.stop();

    // 3. The second computer has nothing yet, and its Org files are at another place.
    b.withOrgFiles(PLACE_B);
    b.start();
    assertInstanceOf(NoWorkspace.class, b.state().phase());
    assertFalse(Files.exists(b.files.preferencesFile()));
    b.stateFile.flush();
    final Map<PreferencePath, Object> arrangementBefore = b.stateFile.arrangement();
    final WindowState before = b.arranged();
    b.source = Optional.of(file);
    b.press(messages.text("command.import-settings"));
    b.waitForSheet(ImportReview.class);
    List<String> review = b.texts(".settings-sheet");
    assertTrue(
        review.stream()
            .anyMatch(text -> text.matches("Made by orgami .*on 2 December 2026, on .*")),
        review::toString);
    assertEquals(
        List.of(
            "Preferences", "Palettes", "Stylesheet", "Pinned files", "Arrangement of the window"),
        b.all(CheckBox.class, ".settings-sheet .check-box").stream()
            .map(box -> HeadlessFx.call(box::getText))
            .toList());
    assertTrue(review.contains("~/" + PLACE_A), review::toString);
    assertTrue(review.contains("Not on this computer"), review::toString);
    HeadlessFx.run(b.all(ToggleButton.class, ".settings-fold").getFirst()::fire);
    HeadlessFx.awaitLayout(b.scene);
    List<String> changes = b.texts(".settings-lines");
    for (String key : List.of("workspace.roots", "ui.palette", "git.repository", "ical.output")) {
      String title = messages.text("preferences.field." + key);
      assertTrue(changes.contains(title), () -> title + " in " + changes);
    }

    // 4. The folder is here: what is under it follows.
    Path rootOfB = b.files.home().resolve(PLACE_B);
    b.folder = Optional.of(rootOfB);
    b.press("Choose…");
    b.waitForPlace();
    assertFalse(b.texts(".settings-sheet").contains("Not on this computer"));
    b.press("Import");
    Banner done = b.waitForBanner("Settings imported");

    // 5. Without a restart.
    SessionState ofB =
        TestWorkspace.await(
            b.session,
            state ->
                state.phase() instanceof Ready && state.content().roots().equals(List.of(rootOfB)));
    assertEquals(ofA.content().entryCount(), ofB.content().entryCount());
    assertEquals(
        Set.of(
            rootOfB.resolve("agenda/demo.org"),
            rootOfB.resolve("notes/zqxnote.org"),
            rootOfB.resolve("notes/second.org")),
        ofB.content().files().keySet());
    assertEquals(ofA.preferences().todo(), ofB.preferences().todo());
    assertEquals(ofA.preferences().views(), ofB.preferences().views());
    assertFalse(ofB.preferences().views().isEmpty());
    assertEquals(paletteOfA, b.palette());
    HeadlessFx.waitUntil("colours", () -> b.scene.getStylesheets().contains(paletteOfA));
    // A notice that goes by itself is an information.
    assertEquals(Banner.Tone.WARNING, done.tone());
    assertEquals(List.of("Undo"), done.actions().stream().map(Banner.Action::name).toList());
    assertEquals("Settings imported", b.banner().orElseThrow().title());

    // 6. At the next start the window is that of the first computer.
    b.stop();
    b.start();
    assertEquals(
        List.of(rootOfB.resolve("notes/zqxnote.org"), rootOfB.resolve("agenda/demo.org")),
        b.pins());
    assertSameArrangement(arranged, b.arranged());
    assertEquals(
        List.of("Zqx note", "demo.org"),
        HeadlessFx.call(() ->
            b.workbench.sidebar().rows().stream()
                .dropWhile(row -> row.key() != Section.PINNED)
                .skip(1)
                .takeWhile(row -> !(row.key() instanceof Section))
                .map(row -> row.label())
                .toList()));

    // 7. The preferences are those of the first computer, but for the paths.
    assertOnlyThePathsDiffer(preferencesOfA, b.files.read(b.files.preferencesFile()));
    assertEquals(paletteText(), b.files.read(b.data().resolve("themes/zqxmine.css")));
    assertEquals(SHEET, b.files.read(b.data().resolve("own.css")));

    // 8. What cannot be imported changes nothing.
    assertRefusedFilesChangeNothing();

    // 9. Everything is again as it was.
    b.restore();
    assertEquals("", b.files.read(b.files.preferencesFile()));
    assertTrue(Files.exists(b.data().resolve("themes/zqxmine.css")));
    b.stop();
    assertEquals(List.of(), b.pinsOnDisk());
    assertEquals(arrangementBefore, b.arrangementOnDisk());
    b.start();
    assertInstanceOf(NoWorkspace.class, b.state().phase());
    assertEquals(List.of(), b.pins());
    assertSameArrangement(before, b.arranged());
    b.stop();

    // 10. Nobody can read in the logs whose settings these are.
    assertNothingIsInTheLogs();
  }

  /** A folder of the sidebar is remembered by its whole path, which is another one there. */
  @Test
  void aFolderThatIsOpenInTheSidebarIsOpenOnTheOtherComputer() {
    configureA();
    String garden = "notes/garden";
    Path rootOfA = a.files.home().resolve(PLACE_A);
    a.put(rootOfA.resolve(garden).resolve("rose.org"), "#+title: Rose\n");
    a.start();
    assertFalse(isOpen(a, rootOfA.resolve(garden)));
    String id = new SidebarItem.NoteFolder(rootOfA.resolve(garden)).id();
    HeadlessFx.run(() -> a.workbench.sidebar().setToggled(Set.of(id)));
    assertTrue(isOpen(a, rootOfA.resolve(garden)));
    a.exportTo(file);
    a.stop();

    Path rootOfB = importWithTheFolderAtPlaceB(garden);
    assertTrue(isOpen(b, rootOfB.resolve(garden)));
  }

  /** A folder that the user chooses is in the preferences by its whole path, without the home. */
  @Test
  void whatIsInAFolderThatWasChosenInTheWindowFollowsIt() throws Exception {
    String garden = "notes/garden";
    a.withOrgFiles(PLACE_A);
    Path rootOfA = a.files.home().resolve(PLACE_A);
    a.put(rootOfA.resolve(garden).resolve("rose.org"), "#+title: Rose\n");
    a.start();
    assertInstanceOf(NoWorkspace.class, a.state().phase());
    a.folder = Optional.of(rootOfA);
    a.run(CommandId.CHOOSE_WORKSPACE);
    awaitFolder(a, rootOfA);
    String written = a.files.read(a.files.preferencesFile());
    assertTrue(written.contains(TestWorkspace.quoted(rootOfA)), written);
    HeadlessFx.run(() -> a.workbench.openFile(rootOfA.resolve("notes/zqxnote.org")));
    HeadlessFx.awaitLayout(a.scene);
    a.run(CommandId.PIN);
    String id = new SidebarItem.NoteFolder(rootOfA.resolve(garden)).id();
    HeadlessFx.run(() -> a.workbench.sidebar().setToggled(Set.of(id)));
    assertTrue(isOpen(a, rootOfA.resolve(garden)));
    a.exportTo(file);
    a.stop();
    // Both computers of this test have one disk: the folder of the first is not on the second.
    Files.move(rootOfA, rootOfA.resolveSibling("moved"));

    Path rootOfB = importWithTheFolderAtPlaceB(garden);
    awaitFolder(b, rootOfB);
    assertEquals(List.of(rootOfB.resolve("notes/zqxnote.org")), b.pins());
    assertTrue(isOpen(b, rootOfB.resolve(garden)));
    String now = b.files.read(b.files.preferencesFile());
    assertTrue(now.contains(TestWorkspace.quoted("~/" + PLACE_B)), now);
  }

  private static void awaitFolder(Computer computer, Path root) {
    TestWorkspace.await(
        computer.session,
        state -> state.phase() instanceof Ready && state.content().roots().equals(List.of(root)));
  }

  /** Imports the file on the second computer, and starts orgami there again. */
  private Path importWithTheFolderAtPlaceB(String garden) {
    Path rootOfB = b.files.home().resolve(PLACE_B);
    b.withOrgFiles(PLACE_B);
    b.put(rootOfB.resolve(garden).resolve("rose.org"), "#+title: Rose\n");
    b.start();
    b.review(file);
    b.folder = Optional.of(rootOfB);
    b.press("Choose…");
    b.waitForPlace();
    b.press("Import");
    b.waitForBanner("Settings imported");
    b.stop();
    b.start();
    return rootOfB;
  }

  /** Whether a folder of notes shows what is in it. The lines are made in the background. */
  private static boolean isOpen(Computer computer, Path folder) {
    Supplier<Optional<SidebarModel.Row>> row =
        () ->
            computer.workbench.sidebar().rows().stream()
                .filter(one -> one.key().equals(new SidebarItem.NoteFolder(folder)))
                .findFirst();
    HeadlessFx.waitUntil("folder", () -> row.get().isPresent());
    return HeadlessFx.call(() -> row.get().orElseThrow().open());
  }

  private static void assertSameArrangement(WindowState expected, WindowState found) {
    assertEquals(expected.panes(), found.panes());
    assertEquals(expected.sidebarGroups(), found.sidebarGroups());
    assertEquals(expected.journal(), found.journal());
    assertEquals(expected.width(), found.width());
    assertEquals(expected.height(), found.height());
  }

  private static void assertOnlyThePathsDiffer(String ofA, String ofB) {
    assertEquals(ofA.replace("~/" + PLACE_A, "~/" + PLACE_B), ofB);
    List<String> before = ofA.lines().toList();
    List<String> after = ofB.lines().toList();
    assertEquals(before.size(), after.size());
    assertEquals(
        List.of("roots", "repository", "output"),
        IntStream.range(0, before.size())
            .filter(line -> !before.get(line).equals(after.get(line)))
            .mapToObj(line -> after.get(line).replaceFirst(" =.*", ""))
            .toList());
  }

  private void assertRefusedFilesChangeNothing() {
    String head = "[orgami_settings]\nformat = 1\n";
    Map<String, String> refused =
        Map.of(
            b.files.read(b.files.preferencesFile()),
            "This is a preferences file, not a settings file.",
            "[orgami_settings]\nformat = 2\n",
            "made by a newer orgami",
            head + "[preferences]\ntext = '''\n[agenda]\nweek_start = \"zqxday\"\n'''\n",
            "The preferences in the settings file have errors",
            head + "[[palette]]\nname = \"../x\"\ntext = \".root {}\"\n",
            "is not a file name that every system takes");
    Map<String, String> before = b.directory();
    refused.forEach((text, reason) -> {
      Path wrong = file.resolveSibling("wrong.toml");
      b.put(wrong, text);
      b.source = Optional.of(wrong);
      b.run(CommandId.IMPORT_SETTINGS);
      b.waitForSheet(RefusalSheet.class);
      List<String> said = b.texts(".settings-sheet");
      assertTrue(said.contains("This file cannot be imported"), said::toString);
      assertTrue(said.stream().anyMatch(line -> line.contains(reason)), said::toString);
      b.press(messages.text("sheet.close"));
      b.waitForNoSheet();
      assertEquals(before, b.directory(), reason);
      assertEquals(Optional.empty(), b.banner());
    });
    assertFalse(Files.exists(b.files.home().resolve("x.css")));
  }

  private void assertNothingIsInTheLogs() {
    assertTrue(a.logged.toString().contains("The settings were exported: "));
    for (String expected : List.of("Settings were imported: ", "A settings file is refused: ")) {
      assertTrue(b.logged.toString().contains(expected), expected);
    }
    for (String log : List.of(a.logged.toString(), b.logged.toString())) {
      assertFalse(log.toLowerCase(Locale.ROOT).contains(MARKED), log);
      assertFalse(log.contains(directory.toString()), log);
    }
  }

  // --- Default preferences --------------------------------------------------------------

  /** Whoever has never written a preference has palettes, pins and a window all the same. */
  @Test
  void whatIsThereWithoutPreferencesGoesToAnotherComputerAndBack() throws Exception {
    for (Computer computer : List.of(a, b)) {
      computer.withOrgFiles(PLACE_A);
    }
    a.put(a.data().resolve("themes/zqxmine.css"), paletteText());
    a.put(
        a.data().resolve("places.toml"),
        "[sidebar]\npinned = ["
            + String.join(
                ", ",
                Stream.of("notes/zqxnote.org", "notes/second.org")
                    .map(name -> a.files.home().resolve(PLACE_A).resolve(name))
                    .map(path -> TestWorkspace.quoted("editor " + path))
                    .toList())
            + "]\n");
    a.put(
        a.data().resolve("state.toml"),
        """
        [sidebar]
        width = 260.0
        groups = ["section:VIEWS"]

        [journal]
        parts = ["late"]
        """);
    a.start();
    assertInstanceOf(NoWorkspace.class, a.state().phase());
    WindowState arranged = a.arranged();
    assertEquals("Settings exported: 1 palette, 2 pinned files, the arrangement", a.exportTo(file));
    assertEquals(
        Set.of(SettingsPart.PALETTES, SettingsPart.PINNED, SettingsPart.ARRANGEMENT),
        SettingsPart.in(read(file)));
    a.stop();

    b.start();
    b.stateFile.flush();
    final Map<PreferencePath, Object> arrangementBefore = b.stateFile.arrangement();
    final WindowState before = b.arranged();
    b.review(file);
    assertEquals(
        List.of("Palettes", "Pinned files", "Arrangement of the window"),
        b.all(CheckBox.class, ".settings-sheet .check-box").stream()
            .map(box -> HeadlessFx.call(box::getText))
            .toList());
    assertFalse(b.texts(".settings-sheet").contains("Not on this computer"));
    b.press("Import");
    Banner done = b.waitForBanner("Settings imported");
    assertEquals(List.of("Undo"), done.actions().stream().map(Banner.Action::name).toList());
    assertFalse(Files.exists(b.files.preferencesFile()));
    b.stop();

    assertEquals(260.0, b.arrangementOnDisk().get(WIDTH));
    assertEquals(List.of("section:VIEWS"), b.arrangementOnDisk().get(GROUPS));
    assertEquals(List.of("late"), b.arrangementOnDisk().get(PARTS));
    b.start();
    Path root = b.files.home().resolve(PLACE_A);
    assertEquals(
        List.of(root.resolve("notes/zqxnote.org"), root.resolve("notes/second.org")), b.pins());
    assertSameArrangement(arranged, b.arranged());

    b.restore();
    b.stop();
    assertEquals(List.of(), b.pinsOnDisk());
    assertEquals(arrangementBefore, b.arrangementOnDisk());
    assertEquals(paletteText(), b.files.read(b.data().resolve("themes/zqxmine.css")));
    b.start();
    assertSameArrangement(before, b.arranged());
    b.stop();
    for (Computer computer : List.of(a, b)) {
      assertFalse(computer.logged.toString().toLowerCase(Locale.ROOT).contains(MARKED));
    }
  }
}
