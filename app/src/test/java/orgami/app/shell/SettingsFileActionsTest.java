package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.platform.FileSaver;
import orgami.app.session.Keeper;
import orgami.app.session.Session;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.settings.ImportReview;
import orgami.app.views.settings.RefusalSheet;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.Arrangement;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsReader;

/** The settings file in the window: exported, reviewed, imported and undone. */
@ExtendWith(HeadlessFx.class)
class SettingsFileActionsTest {
  private static final String SHEET = ".entry-title { -fx-font-weight: bold; }\n";

  /** What another computer has exported. Nothing that it names is here. */
  private static final String SAMPLE =
      """
      [orgami_settings]
      format = 1
      orgami = "1.1.0"
      exported = "2027-01-01T10:15:00Z"
      system = "macos"
      flavour = "zqx"

      [preferences]
      text = '''
      [workspace]
      roots = ["~/gone/org"]

      [agenda]
      week_start = "sunday"

      [dates]
      clock = "12h"

      [ui]
      theme = "dark"
      language = "fr"
      user_stylesheet = "own.css"

      [ical]
      output = "~/gone/out.ics"

      [todo.keyword.NEXT]
      color = "red"
      '''

      [[palette]]
      name = "moss"
      text = '''
      .root { -og-accent: #2f6b3a; }
      '''

      [stylesheet]
      name = "own.css"
      text = '''
      .entry-title { -fx-font-weight: bold; }
      '''

      [places]
      pinned = ["editor ~/gone/org/ideas.org", "editor ~/gone/org/plan.org"]

      [arrangement.sidebar]
      width = 222.0
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private Path file;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  // What stands for the dialogs of the system: what each was asked, and what it answers.
  private final List<String> asked = new ArrayList<>();
  private Optional<FileSaver.Chosen> target = Optional.empty();
  private Optional<Path> source = Optional.empty();
  private Optional<Path> folder = Optional.empty();

  @BeforeEach
  void prepare() throws IOException {
    files = new TestWorkspace(directory.resolve("here"));
    Files.createDirectories(files.data());
    file = directory.resolve("orgami-settings.toml");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void open(Language language) {
    messages = Messages.load(language);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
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
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(
        session, state -> state.phase() instanceof Ready || state.phase() instanceof NoWorkspace);
    HeadlessFx.awaitLayout(scene);
  }

  // --- The window ------------------------------------------------------------------

  private void run(CommandId id) {
    HeadlessFx.run(window.commands().get(id)::run);
  }

  private boolean present(CommandId id) {
    return HeadlessFx.call(() -> window.commands().get(id).present().get());
  }

  private <T extends Node> List<T> all(Class<T> type, String selector) {
    return HeadlessFx.call(() -> {
      scene.getRoot().applyCss();
      return scene.getRoot().lookupAll(selector).stream()
          .filter(type::isInstance)
          .map(type::cast)
          .filter(SettingsFileActionsTest::isInSight)
          .toList();
    });
  }

  private static boolean isInSight(Node node) {
    for (Node at = node; at != null; at = at.getParent()) {
      if (!at.isVisible()) {
        return false;
      }
    }
    return true;
  }

  private ButtonBase button(String text) {
    return Stream.concat(
            all(Button.class, ".button").stream(),
            all(ToggleButton.class, ".toggle-button").stream())
        .filter(button -> HeadlessFx.call(button::getText).equals(text))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no button " + text));
  }

  private void press(String text) {
    ButtonBase button = button(text);
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> texts(String within) {
    return all(Labeled.class, within + " .label").stream()
        .map(label -> HeadlessFx.call(label::getText))
        .toList();
  }

  private boolean isReady() {
    return !HeadlessFx.call(button("Import")::isDisabled);
  }

  private CheckBox box(String text) {
    return all(CheckBox.class, ".check-box").stream()
        .filter(box -> HeadlessFx.call(box::getText).equals(text))
        .findFirst()
        .orElseThrow();
  }

  /** The line that unfolds the settings that change. */
  private ToggleButton fold() {
    return all(ToggleButton.class, ".settings-fold").getFirst();
  }

  private Banner banner() {
    HeadlessFx.waitUntil("banner", () -> ours().isPresent());
    return HeadlessFx.call(this::ours).orElseThrow();
  }

  private Optional<Banner> ours() {
    return window.banners().banners().stream()
        .filter(banner -> banner.subject().kind() == Banner.Subject.Kind.SETTINGS_FILE)
        .findFirst();
  }

  private void waitForSheet(Class<? extends Node> type) {
    String selector = ".settings-sheet";
    HeadlessFx.waitUntil("sheet", () -> type.isInstance(scene.lookup(selector)));
    HeadlessFx.awaitLayout(scene);
  }

  private void waitForNoSheet() {
    HeadlessFx.waitUntil("no sheet", () -> !window.sheets().openProperty().get());
  }

  private void review(String text) throws Exception {
    Files.writeString(file, text);
    source = Optional.of(file);
    run(CommandId.IMPORT_SETTINGS);
    waitForSheet(ImportReview.class);
  }

  /** What an import may write, by its path. */
  private Map<String, String> settings() {
    Map<String, String> found = new TreeMap<>();
    files
        .disk()
        .forEach((path, state) -> {
          if (path.toString().matches(".*\\.(toml|css)|.*[/\\\\](themes|imports)")) {
            found.put(path.toString(), state);
          }
        });
    return found;
  }

  private SettingsFile read(Path written) throws Exception {
    return assertInstanceOf(
            SettingsReader.Read.class,
            SettingsReader.read(Files.readAllBytes(written), Arrangement.PATHS))
        .file();
  }

  // --- The commands --------------------------------------------------------------------

  @Test
  void theCommandsAreInTheFileMenuAndNeedNoFolder() {
    open(Language.ENGLISH);
    List<MenuItem> items =
        HeadlessFx.call(() ->
            ((MenuBar) scene.lookup(".menu-bar"))
                .getMenus().stream()
                    .filter(menu -> menu.getText().equals("File"))
                    .map(Menu::getItems)
                    .findFirst()
                    .orElseThrow());
    for (CommandId id : List.of(CommandId.EXPORT_SETTINGS, CommandId.IMPORT_SETTINGS)) {
      String title = messages.text(id.messageKey());
      assertTrue(
          items.stream().anyMatch(item -> title.equals(item.getText()) && item.isVisible()), title);
      assertTrue(
          HeadlessFx.call(window::paletteItems).stream()
              .anyMatch(item -> title.equals(item.title())),
          title);
      assertTrue(present(id));
      assertFalse(HeadlessFx.call(() -> window.commands().get(id).disabled().get()));
    }
    assertFalse(present(CommandId.RESTORE_SETTINGS));
  }

  // --- Export ----------------------------------------------------------------------------

  @Test
  void anExportWritesAFileThatCanBeReadAndSaysWhatItHas() throws Exception {
    files.withDemo();
    files.edit(files.preferencesFile(), "user_stylesheet = \"\"", "user_stylesheet = \"own.css\"");
    files.write(files.data().resolve("own.css"), SHEET.getBytes());
    files.write(files.data().resolve("themes/moss.css"), TestWorkspace.palette("green").getBytes());
    open(Language.ENGLISH);
    target = Optional.of(new FileSaver.Chosen(file, false));
    run(CommandId.EXPORT_SETTINGS);
    Label status = (Label) scene.lookup(".settings-status");
    HeadlessFx.waitUntil("end", () -> !status.getText().isEmpty());
    assertEquals(List.of("Export the settings|orgami-settings.toml"), asked);
    assertEquals(
        "Settings exported: preferences, 1 palette, a stylesheet",
        HeadlessFx.call(status::getText));
    assertEquals(Optional.empty(), HeadlessFx.call(this::ours));
    SettingsFile written = read(file);
    assertEquals(Optional.of(files.read(files.preferencesFile())), written.preferences());
    assertEquals(1, written.palettes().size());
  }

  @Test
  void anExportThatLeavesSomethingOutSaysSo() {
    files.withDemo();
    files.edit(files.preferencesFile(), "user_stylesheet = \"\"", "user_stylesheet = \"own.css\"");
    open(Language.ENGLISH);
    target = Optional.of(new FileSaver.Chosen(file, false));
    run(CommandId.EXPORT_SETTINGS);
    Banner banner = banner();
    assertEquals(Banner.Tone.WARNING, banner.tone());
    assertEquals(
        "The stylesheet is left out: the file that the preferences name does not exist.",
        banner.text());
  }

  @Test
  void anExportThatIsRefusedSaysWhy() {
    open(Language.ENGLISH);
    Path org = directory.resolve("a.org");
    target = Optional.of(new FileSaver.Chosen(org, false));
    run(CommandId.EXPORT_SETTINGS);
    Banner banner = banner();
    assertEquals(Banner.Tone.REFUSAL, banner.tone());
    assertEquals("Settings not exported: the file has the name of an Org file", banner.title());
    assertTrue(banner.text().contains(".toml"));
    assertFalse(Files.exists(org));
  }

  @Test
  void preferencesWithErrorsAreMendedBeforeAnExport() {
    files.preferences("[agenda]\nweek_start = 12\n");
    open(Language.ENGLISH);
    target = Optional.of(new FileSaver.Chosen(file, false));
    run(CommandId.EXPORT_SETTINGS);
    Banner banner = banner();
    assertEquals(Banner.Tone.REFUSAL, banner.tone());
    assertEquals(
        List.of(messages.text(CommandId.PREFERENCES.messageKey())),
        banner.actions().stream().map(Banner.Action::name).toList());
    assertFalse(Files.exists(file));
  }

  // --- The review --------------------------------------------------------------------------

  @Test
  void theReviewSaysWhatAnImportWouldChange() throws Exception {
    open(Language.ENGLISH);
    review(SAMPLE);
    List<String> said = texts(".settings-sheet");
    assertTrue(said.contains("Made by orgami 1.1.0 on 1 January 2027, on macOS"), said.toString());
    assertTrue(said.contains("1 key that this orgami does not know was left out"), said.toString());
    assertEquals(
        List.of(
            "Preferences", "Palettes", "Stylesheet", "Pinned files", "Arrangement of the window"),
        all(CheckBox.class, ".settings-sheet .check-box").stream()
            .map(box -> HeadlessFx.call(box::getText))
            .toList());
    assertTrue(said.contains("~/gone/org"), said.toString());
    assertTrue(said.contains("Not on this computer"), said.toString());
    assertTrue(said.contains("own.css is added"), said.toString());
    assertTrue(said.contains("2 files, in the place of those of this computer"), said.toString());
    assertTrue(
        said.contains("Applies when orgami is opened again: pinned files, arrangement, language."),
        said.toString());
    assertEquals("8 settings change", HeadlessFx.call(fold()::getText));
    assertFalse(said.contains("Week begins on"));

    HeadlessFx.run(fold()::fire);
    HeadlessFx.awaitLayout(scene);
    List<String> unfolded = texts(".settings-lines");
    for (String title :
        List.of(
            messages.text("preferences.field.agenda.week_start"),
            messages.text("preferences.field.dates.clock"),
            messages.text("preferences.field.ui.theme"))) {
      assertTrue(unfolded.contains(title), title + " in " + unfolded);
    }
    assertTrue(unfolded.stream().anyMatch(text -> text.endsWith("(NEXT)")), unfolded.toString());
    assertFalse(unfolded.contains(messages.text("settings.change.other")), unfolded.toString());
    // Folders may be missing: the import is possible all the same.
    assertTrue(isReady());
  }

  @Test
  void aFolderThatIsChosenMovesWhatIsInIt() throws Exception {
    Path here = Files.createDirectories(directory.resolve("moved"));
    open(Language.ENGLISH);
    review(SAMPLE);
    folder = Optional.of(here);
    press("Choose…");
    String shown = "On this computer: " + here;
    HeadlessFx.waitUntil(
        "answer",
        () ->
            scene.getRoot().lookupAll(".label").stream()
                .anyMatch(node -> ((Labeled) node).getText().equals(shown)));
    assertTrue(isReady());
    press("Import");
    assertEquals("Settings imported", banner().title());
    assertTrue(files.read(files.preferencesFile()).contains(here.toString().replace("\\", "\\\\")));
    assertTrue(files.read(files.data().resolve("places.toml")).contains("moved"));
  }

  @Test
  void aPartThatIsNotTickedIsNotWritten() throws Exception {
    open(Language.ENGLISH);
    review(SAMPLE);
    for (String part : List.of("Preferences", "Stylesheet", "Pinned files")) {
      HeadlessFx.run(box(part)::fire);
    }
    HeadlessFx.waitUntil(
        "answer", () -> !((Button) scene.lookup(".settings-sheet .primary-button")).isDisabled());
    // What the preferences would change is still said.
    assertEquals("8 settings change", HeadlessFx.call(fold()::getText));
    press("Import");
    assertEquals("Settings imported", banner().title());
    assertTrue(Files.exists(files.data().resolve("themes/moss.css")));
    assertFalse(Files.exists(files.data().resolve("own.css")));
    assertFalse(Files.exists(files.data().resolve("places.toml")));
    assertFalse(
        Files.exists(files.preferencesFile())
            && files.read(files.preferencesFile()).contains("sunday"));
  }

  @Test
  void nothingTickedIsNothingToImport() throws Exception {
    open(Language.ENGLISH);
    review(SAMPLE);
    for (String part :
        List.of(
            "Preferences", "Palettes", "Stylesheet", "Pinned files", "Arrangement of the window")) {
      HeadlessFx.run(box(part)::fire);
    }
    HeadlessFx.awaitLayout(scene);
    assertFalse(isReady());
    HeadlessFx.run(box("Palettes")::fire);
    HeadlessFx.waitUntil(
        "answer", () -> !((Button) scene.lookup(".settings-sheet .primary-button")).isDisabled());
  }

  @Test
  void cancelAndEscapeWriteNothing() throws Exception {
    open(Language.ENGLISH);
    Map<String, String> before = settings();
    review(SAMPLE);
    press("Cancel");
    waitForNoSheet();
    review(SAMPLE);
    HeadlessFx.type(KeyCode.ESCAPE);
    waitForNoSheet();
    assertEquals(before, settings());
    assertEquals(Optional.empty(), HeadlessFx.call(this::ours));
  }

  @Test
  void aFolderOfAnotherSystemMustBeChosen() throws Exception {
    // One that no system of the test takes for a whole path.
    String other = File.separatorChar == '/' ? "C:\\\\notes\\\\org" : "/zqx/notes/org";
    open(Language.ENGLISH);
    review(
        "[orgami_settings]\nformat = 1\n[preferences]\ntext = '''\n[workspace]\nroots = [\""
            + other
            + "\"]\n'''\n");
    assertFalse(isReady());
    assertTrue(
        texts(".settings-sheet").stream().anyMatch(text -> text.startsWith("Not a path")),
        texts(".settings-sheet").toString());
    folder = Optional.of(Files.createDirectories(directory.resolve("moved")));
    // The button has the focus: it is what there is to do.
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "answer", () -> !((Button) scene.lookup(".settings-sheet .primary-button")).isDisabled());
  }

  // --- Files that are refused ------------------------------------------------------------

  @Test
  void aRefusedFileShowsItsReasonAndNoReview() throws Exception {
    Files.writeString(file, "[agenda]\nweek_start = \"monday\"\n");
    source = Optional.of(file);
    open(Language.ENGLISH);
    Map<String, String> before = settings();
    run(CommandId.IMPORT_SETTINGS);
    waitForSheet(RefusalSheet.class);
    List<String> said = texts(".settings-sheet");
    assertTrue(said.contains("This is a preferences file, not a settings file."), said.toString());
    HeadlessFx.type(KeyCode.ESCAPE);
    waitForNoSheet();
    assertEquals(before, settings());
    assertFalse(
        HeadlessFx.call(() -> window.commands().get(CommandId.IMPORT_SETTINGS).disabled().get()));
  }

  // --- After the import --------------------------------------------------------------------

  @Test
  void undoAndRestoreBringTheSettingsBack() throws Exception {
    files.preferences("[agenda]\nweek_start = \"saturday\"\n");
    open(Language.ENGLISH);
    String before = files.read(files.preferencesFile());
    review(SAMPLE);
    HeadlessFx.type(KeyCode.ENTER);
    Banner done = banner();
    assertEquals("Settings imported", done.title());
    assertTrue(done.text().contains("pinned files"));
    assertTrue(files.read(files.preferencesFile()).contains("sunday"));
    HeadlessFx.waitUntil(
        "copy", () -> window.commands().get(CommandId.RESTORE_SETTINGS).present().get());

    assertEquals(List.of("Undo"), done.actions().stream().map(Banner.Action::name).toList());
    HeadlessFx.run(done.actions().getFirst().run()::run);
    HeadlessFx.waitUntil(
        "undone", () -> ours().filter(now -> now.title().equals("Settings restored")).isPresent());
    assertEquals(before, files.read(files.preferencesFile()));

    // The menu asks first, and puts back what the undoing has replaced.
    run(CommandId.RESTORE_SETTINGS);
    HeadlessFx.awaitLayout(scene);
    assertTrue(
        texts(".sheet").stream()
            .anyMatch(text -> text.startsWith("Put back the settings of 2 December 2026 at ")),
        texts(".sheet").toString());
    press("Cancel");
    waitForNoSheet();
    assertEquals(before, files.read(files.preferencesFile()));
    run(CommandId.RESTORE_SETTINGS);
    HeadlessFx.awaitLayout(scene);
    press("Restore");
    HeadlessFx.waitUntil(
        "restored",
        () -> ours().filter(now -> now.title().equals("Settings restored")).isPresent());
    assertTrue(files.read(files.preferencesFile()).contains("sunday"));
  }

  @Test
  void anImportThatStopsSaysWhatIsWrittenAndCanBeUndone() throws Exception {
    open(Language.ENGLISH);
    HeadlessFx.run(() ->
        workbench.setKeeper(
            new Keeper() {
              @Override
              public void pinned(List<String> places) throws IOException {
                throw new IOException("zqx");
              }

              @Override
              public void arrangement(Map<PreferencePath, Object> values) {}

              @Override
              public void writeWhatWaits() {}
            }));
    review(SAMPLE);
    press("Import");
    Banner banner = banner();
    assertEquals(Banner.Tone.UNCONFIRMED, banner.tone());
    assertTrue(banner.title().startsWith("Settings imported in part: "), banner.title());
    assertEquals("Written before that: palettes, stylesheet, preferences.", banner.text());
    assertEquals(List.of("Undo"), banner.actions().stream().map(Banner.Action::name).toList());
    waitForNoSheet();
  }

  // --- The first start -----------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theFirstStartOffersAnImport(Language language) {
    open(language);
    assertInstanceOf(
        NoWorkspace.class, HeadlessFx.call(() -> session.stateProperty().get().phase()));
    Snapshots.save("settings-first-start-" + name(language), scene);
    press(messages.text("command.import-settings"));
    assertEquals(List.of(messages.text("settings.open")), asked);
  }

  // --- Images ---------------------------------------------------------------------------------

  private static String name(Language language) {
    return language == Language.FRENCH ? "fr" : "en";
  }

  @ParameterizedTest
  @EnumSource
  void theReviewHasRoomForItsWords(Language language) throws Exception {
    open(language);
    review(SAMPLE);
    HeadlessFx.run(fold()::fire);
    // The whole of it.
    HeadlessFx.show(window.stage(), 1000, 960);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("settings-review-" + name(language), scene);
    assertInTheWindow();
    HeadlessFx.show(window.stage(), WindowState.MIN_WIDTH, WindowState.MIN_HEIGHT);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("settings-review-small-" + name(language), scene);
    assertInTheWindow();
  }

  @ParameterizedTest
  @EnumSource
  void theRefusalHasRoomForItsWords(Language language) throws Exception {
    open(language);
    Files.writeString(
        file,
        """
        [orgami_settings]
        format = 1
        [preferences]
        text = '''
        [agenda]
        week_start = "someday"
        [dates]
        clock = 25
        '''
        """);
    source = Optional.of(file);
    run(CommandId.IMPORT_SETTINGS);
    waitForSheet(RefusalSheet.class);
    assertEquals(2, texts(".settings-lines").size(), texts(".settings-sheet").toString());
    Snapshots.save("settings-refused-" + name(language), scene);
    assertInTheWindow();
  }

  /** The sheet is in the window with its buttons, and none of its words is cut. */
  private void assertInTheWindow() {
    HeadlessFx.run(() -> {
      var window = scene.getRoot().getLayoutBounds();
      Node sheet = scene.lookup(".settings-sheet");
      Node actions = scene.lookup(".settings-sheet > .sheet-actions");
      for (Node node : List.of(sheet, actions)) {
        var bounds = node.localToScene(node.getLayoutBounds());
        assertTrue(bounds.getMinY() >= 0 && bounds.getMaxY() <= window.getHeight(), "" + bounds);
        assertTrue(bounds.getMinX() >= 0 && bounds.getMaxX() <= window.getWidth(), "" + bounds);
      }
      Predicate<Node> cut =
          node ->
              node instanceof Labeled label
                  && label.lookup(".text") instanceof Text text
                  && !label.getText().equals(text.getText());
      List<String> wrong =
          sheet.lookupAll(".label").stream()
              .filter(SettingsFileActionsTest::isInSight)
              .filter(cut)
              .map(node -> ((Labeled) node).getText())
              .toList();
      assertEquals(List.of(), wrong);
    });
  }
}
