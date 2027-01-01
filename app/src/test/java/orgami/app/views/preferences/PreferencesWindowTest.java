package orgami.app.views.preferences;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.Shortcuts;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.IconButtons;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.CalendarSubscription;
import orgami.engine.preferences.Holiday;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceWord;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.PreferencesEdit;
import orgami.engine.preferences.PreferencesReader;

@ExtendWith(HeadlessFx.class)
class PreferencesWindowTest {
  private static final PreferencePath SEQUENCES = PreferencePath.of("todo", "sequence");
  private static final PreferencePath VIEWS = PreferencePath.of("view");

  @TempDir private Path directory;

  private Place place = Place.MENU_BAR;
  private OperatingSystem system = OperatingSystem.MACOS;
  private final ReadOnlyStringWrapper calendarFiles = new ReadOnlyStringWrapper("");
  private final ReadOnlyStringWrapper notifications = new ReadOnlyStringWrapper("");
  private TestWorkspace files;
  private Session session;
  private Commands commands;
  private PreferencesWindow window;
  private Scene scene;
  private Path folderToChoose;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void show(Language language) {
    session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(
        session, state -> state.phase() instanceof Ready || state.phase() instanceof NoWorkspace);
    Messages messages = Messages.load(language);
    window =
        HeadlessFx.call(() ->
            new PreferencesWindow(
                session,
                messages,
                commands == null ? new Commands(messages, Map.of()) : commands,
                (_, _, _, chosen) -> chosen.accept(folderToChoose),
                CalendarSourcesOf.files(calendarFiles),
                notifications,
                () -> place,
                system));
    HeadlessFx.run(window::show);
    HeadlessFx.show(window.stage(), PreferencesWindow.WIDTH, PreferencesWindow.HEIGHT);
    scene = HeadlessFx.call(window.stage()::getScene);
  }

  private void show() {
    show(Language.ENGLISH);
  }

  private void page(String id) {
    page(Catalog.page(id));
  }

  private void page(Page page) {
    HeadlessFx.run(() -> window.select(page));
  }

  /** Waits until the changes asked for are in the file, or refused. */
  private void settle() {
    HeadlessFx.waitUntil("written", window::isIdle);
  }

  private String text() {
    return Files.exists(files.preferencesFile()) ? files.read(files.preferencesFile()) : "";
  }

  private Preferences written() {
    var result = new PreferencesReader().read(text());
    assertEquals(List.of(), result.errors());
    return result.preferences();
  }

  private static PreferencePath path(String keys) {
    return PreferencePath.of(keys.split("\\."));
  }

  @Test
  void hasTheStylesheetOfTheUserBelowTheHomeOfTheSession() {
    Path own =
        files.write(files.home().resolve("own.css"), ".root { }".getBytes(StandardCharsets.UTF_8));
    Path other =
        files.write(files.home().resolve("two.css"), ".root { }".getBytes(StandardCharsets.UTF_8));
    files.preferences("[ui]\nuser_stylesheet = \"~/own.css\"\n");
    show();
    assertEquals(own.toUri().toString(), lastStylesheet());

    files.preferences("[ui]\nuser_stylesheet = \"~/two.css\"\n");
    session.refresh();
    TestWorkspace.await(
        session,
        state -> state.preferences().ui().userStylesheet().equals(Optional.of("~/two.css")));
    assertEquals(other.toUri().toString(), lastStylesheet());
  }

  /** The sheet of the command is in the main window. */
  @Test
  void theCommandThatRenamesAKeywordRunsOnceTheWindowIsClosed() {
    commands = new Commands(Messages.load(Language.ENGLISH), Map.of());
    show();
    AtomicBoolean ran = new AtomicBoolean();
    page("tasks/states");
    HeadlessFx.awaitLayout(scene);
    Button rename =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".button").stream()
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .filter(button ->
                    commands.get(CommandId.RENAME_KEYWORD).title().equals(button.getText()))
                .findFirst()
                .orElseThrow());
    assertTrue(HeadlessFx.call(rename::isDisabled));
    HeadlessFx.run(() -> {
      commands.on(
          CommandId.RENAME_KEYWORD,
          () -> ran.set(!window.stage().isShowing()),
          new SimpleBooleanProperty(true),
          "");
      rename.fire();
    });
    HeadlessFx.waitUntil("run", ran::get);
  }

  /** The choosers and the review belong to the main window. */
  @Test
  void aCommandOfTheSettingsFileRunsOnceTheWindowIsClosed() {
    commands = new Commands(Messages.load(Language.ENGLISH), Map.of());
    AtomicReference<CommandId> ran = new AtomicReference<>();
    HeadlessFx.run(() ->
        List.of(CommandId.EXPORT_SETTINGS, CommandId.IMPORT_SETTINGS, CommandId.RESTORE_SETTINGS)
            .forEach(id ->
                commands.on(
                    id,
                    () -> {
                      assertFalse(window.stage().isShowing());
                      ran.set(id);
                    },
                    new SimpleBooleanProperty(true),
                    "")));
    show();
    page("files/settings-file");
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        List.of("Export Settings…", "Import Settings…"), HeadlessFx.call(this::settingsButtons));
    HeadlessFx.run(
        () -> commands.presentWhile(CommandId.RESTORE_SETTINGS, new SimpleBooleanProperty(true)));
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        List.of("Export Settings…", "Import Settings…", "Restore Settings Before Last Import"),
        HeadlessFx.call(this::settingsButtons));
    Snapshots.save("settings-page-en", scene);
    HeadlessFx.run(() ->
        scene.getRoot().lookupAll(".preference-commands > .button").stream()
            .map(Button.class::cast)
            .filter(button -> button.getText().equals("Import Settings…"))
            .forEach(Button::fire));
    HeadlessFx.waitUntil("run", () -> ran.get() == CommandId.IMPORT_SETTINGS);
  }

  private List<String> settingsButtons() {
    return scene.getRoot().lookupAll(".preference-commands > .button").stream()
        .filter(Node::isVisible)
        .map(button -> ((Button) button).getText())
        .toList();
  }

  /** Why there are no events is said beside the preference that asks for them. */
  @Test
  void saysWhatWasReadOfTheCalendarFiles() {
    show();
    page("calendar/others");
    assertFalse(isSaid("Refused"));
    HeadlessFx.run(() -> calendarFiles.set("Refused"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(isSaid("Refused"));
  }

  /** Where they are asked for: with the rules, not with the other presence of the application. */
  @ParameterizedTest
  @CsvSource({"MENU_BAR, hint", "TRAY, hint-tray", "NONE, hint-none"})
  void saysWhatBecomesOfTheNotifications(Place where, String hint) {
    place = where;
    show();
    page("reminders/notifications");
    Messages messages = Messages.load(Language.ENGLISH);
    String key = "preferences.field.ui.notifications";
    assertTrue(isSaid(".preference-hint", messages.text(key + "." + hint)));
    HeadlessFx.run(() -> notifications.set("Refused"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(isSaid("Refused"));

    CheckBox box =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".check-box").stream()
                .map(CheckBox.class::cast)
                .filter(check -> messages.text(key).equals(check.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    assertTrue(HeadlessFx.call(box::isSelected));
    HeadlessFx.run(box::fire);
    settle();
    assertFalse(written().ui().notifications());
  }

  /** Nothing is watched on Windows. */
  @ParameterizedTest
  @CsvSource({"MACOS, hint, false", "LINUX, hint, false", "WINDOWS, hint-none, true"})
  void saysWhetherThisSystemTellsOfChanges(OperatingSystem on, String hint, boolean disabled) {
    system = on;
    show();
    page("files/folders");
    Messages messages = Messages.load(Language.ENGLISH);
    String watch = "preferences.field.workspace.watch";

    assertTrue(isSaid(".preference-hint", messages.text(watch + "." + hint)));
    CheckBox box =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".check-box").stream()
                .map(CheckBox.class::cast)
                .filter(check -> messages.text(watch).equals(check.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    assertEquals(disabled, HeadlessFx.call(box::isDisabled));
  }

  /** Only macOS has a menu bar to take the menus from. */
  @ParameterizedTest
  @CsvSource({
    "MACOS, hint, hint-macos, false",
    "LINUX, hint-none, hint, true",
    "WINDOWS, hint-none, hint, true"
  })
  void saysWhereTheMenusCanBe(OperatingSystem on, String place, String form, boolean disabled) {
    system = on;
    show();
    page("appearance/layout");
    Messages messages = Messages.load(Language.ENGLISH);
    String inWindow = "preferences.field.ui.menu.in_window";

    assertTrue(isSaid(".preference-hint", messages.text(inWindow + "." + place)));
    assertTrue(isSaid(".preference-hint", messages.text("preferences.field.ui.menu.form." + form)));
    CheckBox box =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".check-box").stream()
                .map(CheckBox.class::cast)
                .filter(check -> messages.text(inWindow).equals(check.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    assertEquals(disabled, HeadlessFx.call(box::isDisabled));
  }

  /** Each system has its own text for the item, and the shortcut only where it can work. */
  @ParameterizedTest
  @CsvSource({
    "MENU_BAR, '', hint, hint, false",
    "TRAY, .tray, hint-tray, hint-none, true",
    "NONE, '', hint-none, hint-none, true"
  })
  void saysWhatThisSystemHasForTheItemAndTheShortcut(
      Place where, String name, String hint, String shortcutHint, boolean disabled) {
    place = where;
    files.globalShortcut = !disabled;
    files.preferences("[ui]\nglobal_capture_shortcut = \"F6\"\n");
    show();
    page("reminders/menu-bar");
    Messages messages = Messages.load(Language.ENGLISH);
    String item = "preferences.field.ui.menu_bar_item";
    String shortcut = "preferences.field.ui.global_capture_shortcut";
    assertTrue(isSaid(".preference-hint", messages.text(item + "." + hint)));
    assertTrue(isSaid(".preference-hint", messages.text(shortcut + "." + shortcutHint)));
    CheckBox box =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".check-box").stream()
                .map(CheckBox.class::cast)
                .filter(check -> messages.text(item + name).equals(check.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    assertFalse(HeadlessFx.call(box::isDisabled));
    TextField field =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".text-field").stream()
                .map(TextField.class::cast)
                .filter(text -> messages.text(shortcut).equals(text.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    assertEquals(disabled, HeadlessFx.call(field::isDisabled));
    assertEquals("F6", HeadlessFx.call(field::getText));

    // What cannot serve can still be taken out.
    click(
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".button").stream()
                .map(Button.class::cast)
                .filter(button ->
                    messages
                        .text("preferences.reset.field", messages.text(shortcut))
                        .equals(button.getAccessibleText()))
                .findFirst()
                .orElseThrow()));
    settle();
    assertEquals(Optional.empty(), written().ui().globalCaptureShortcut());
  }

  private boolean isSaid(String text) {
    return isSaid(".preference-text", text);
  }

  private boolean isSaid(String style, String text) {
    return HeadlessFx.call(() ->
        scene.getRoot().lookupAll(style).stream()
            .anyMatch(node -> node.isVisible() && text.equals(((Label) node).getText())));
  }

  private String lastStylesheet() {
    return HeadlessFx.call(() -> scene.getStylesheets().getLast());
  }

  // --- Acting as a user ------------------------------------------------------

  /** Writes a text in a field and leaves the field. */
  private void write(TextEditor editor, String text) {
    HeadlessFx.run(() -> {
      editor.input().requestFocus();
      editor.input().setText(text);
      window.page().requestFocus();
    });
    settle();
  }

  private void choose(ChoiceEditor editor, Object value) {
    boolean offered =
        HeadlessFx.call(() ->
            editor.options().stream()
                .anyMatch(option -> option.value().filter(value::equals).isPresent()));
    if (offered) {
      HeadlessFx.run(() -> editor.choose(value));
      settle();
    } else {
      HeadlessFx.run(editor::chooseOther);
      String text =
          value instanceof List<?> list ? asText(list).replace('\n', ' ') : value.toString();
      write(editor.other().orElseThrow(), text.replaceFirst("^property:", ""));
    }
  }

  private void click(Button button) {
    HeadlessFx.waitUntil("enabled", () -> !button.isDisabled());
    HeadlessFx.run(button::fire);
    settle();
  }

  /** Gives a value to the field of a path with its own control. */
  private void enter(PreferencePath path, Object value) {
    FieldEditor editor =
        HeadlessFx.call(() -> window.editor(path))
            .orElseThrow(() -> new AssertionError("no field for " + path));
    switch (editor) {
      case TextEditor field -> write(field, asText(value));
      case FoldersEditor folders -> write(folders.text(), asText(value));
      case ChoiceEditor choice -> choose(choice, value);
      case ChecksEditor checks -> {
        String set = value instanceof Boolean ? "" : setOf(path);
        for (CheckBox box : checks.boxes()) {
          boolean wanted =
              value instanceof Boolean flag
                  ? flag
                  : ((List<?>) value).stream().anyMatch(word -> isBoxOf(box, set, word.toString()));
          HeadlessFx.run(() -> {
            if (box.isSelected() != wanted) {
              box.fire();
            }
          });
          settle();
        }
      }
      case OrderEditor order -> {
        List<String> wanted = ((List<?>) value).stream().map(Object::toString).toList();
        for (String word : HeadlessFx.call(order::words)) {
          if (HeadlessFx.call(() -> order.box(word).isSelected()) != wanted.contains(word)) {
            HeadlessFx.run(order.box(word)::fire);
            settle();
          }
        }
        for (int at = 0; at < wanted.size(); at++) {
          String word = wanted.get(at);
          while (HeadlessFx.call(() -> order.words().indexOf(word)) > at) {
            HeadlessFx.run(order.upButton(word)::fire);
            settle();
          }
        }
      }
      case WeekdayEditor day -> {
        Map<?, ?> table = (Map<?, ?>) value;
        choose(day.rank(), table.get("rank"));
        choose(day.weekday(), table.get("weekday"));
        choose(day.month(), table.get("month"));
      }
      case TargetEditor target -> {
        Map<?, ?> table = (Map<?, ?>) value;
        Object kind =
            Stream.of("file", "datetree", "selected", "ask")
                .filter(table::containsKey)
                .findFirst()
                .orElseThrow();
        choose(target.kind(), kind);
        if (table.get(kind) instanceof String file) {
          write(target.file(), file);
        }
        if (table.get("outline") instanceof List<?> outline) {
          write(target.outline(), asText(outline));
        }
      }
      default -> throw new AssertionError(editor.getClass());
    }
    // The first are valid together only, and what the last two name is entered after them.
    if (!path.toString().startsWith("priorities.")
        && !path.toString().equals("todo.repeat_to_state")
        && !path.toString().equals("capture.default_template")) {
      assertEquals("", message(path), path.toString());
    }
  }

  /** Returns the name of the texts of the boxes of a field. */
  private static String setOf(PreferencePath path) {
    return Catalog.settings(new Host(Place.MENU_BAR, OperatingSystem.MACOS)).stream()
        .filter(setting -> setting.key().equals(path.toString().replaceAll("\\[\\d+]", "[]")))
        .map(setting -> ((Field.Checks) setting.field().orElseThrow().kind()).set())
        .findFirst()
        .orElseThrow();
  }

  private static boolean isBoxOf(CheckBox box, String set, String word) {
    return box.getText()
        .equals(Messages.load(Language.ENGLISH).text("preferences.choice." + set + "." + word));
  }

  private static String asText(Object value) {
    return switch (value) {
      case List<?> list -> list.stream().map(Object::toString).collect(Collectors.joining("\n"));
      case Map<?, ?> map ->
          map.entrySet().stream()
              .map(entry -> entry.getKey() + " " + entry.getValue())
              .collect(Collectors.joining("\n"));
      default -> value.toString();
    };
  }

  private String message(PreferencePath path) {
    return HeadlessFx.call(() ->
        window
            .sections()
            .filter(Form.class::isInstance)
            .flatMap(form -> ((Form) form).message(path).stream())
            .findFirst()
            .orElseThrow());
  }

  private void press(Node target, KeyCode code, boolean shift, boolean command) {
    HeadlessFx.run(() -> {
      // The key that Cmd stands for on the machine that runs the test.
      boolean mac =
          new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, true)
              .isShortcutDown();
      target.fireEvent(
          new KeyEvent(
              KeyEvent.KEY_PRESSED, "", "", code, shift, command && !mac, false, command && mac));
    });
    settle();
  }

  // --- The window and the file say the same ----------------------------------

  /** Every key of the configuration, as a hand would write it. */
  private static String everyKey() throws IOException {
    return Files.readString(
            Path.of("../engine/src/test/resources/orgami/engine/preferences/every-key.toml"))
        .replace("\"go to today\"", '"' + CommandId.GO_TODAY.action() + '"');
  }

  /**
   * Enters every value of a file through the controls, in an empty file, and compares what the two
   * files say. No key of the file is left out: a missing field would show in the comparison.
   */
  @Test
  void whatIsEnteredHereSaysTheSameAsWhatIsWrittenByHand() throws IOException {
    PreferencesDocument byHand =
        PreferencesDocument.of(everyKey().getBytes(StandardCharsets.UTF_8));
    assertEquals(List.of(), byHand.result().problems());
    files.write(files.home().resolve("my.css"), new byte[0]);
    files.write(
        files.data().resolve("themes/moss.css"), TestWorkspace.palette("green").getBytes(UTF_8));
    files.write(files.home().resolve("calendars/home.ics"), new byte[0]);
    files.write(files.data().resolve("work.ics"), new byte[0]);
    show();
    Map<?, ?> all = (Map<?, ?>) byHand.value(new PreferencePath(List.of())).orElseThrow();

    for (Page page : Catalog.pages()) {
      if (page.category() == Category.SHORTCUTS) {
        continue;
      }
      page(page);
      fill(new PreferencePath(List.of()), all);
    }
    for (List<String> named :
        List.of(
            List.of("tasks/tags", "tags", "key"),
            List.of("tasks/tags", "tags", "color"),
            List.of("calendar/display", "agenda", "category_color"))) {
      page(named.getFirst());
      PreferencePath table = PreferencePath.of(named.get(1), named.get(2));
      ((Map<?, ?>) byHand.value(table).orElseThrow())
          .forEach((tag, value) -> {
            NameList names = HeadlessFx.call(() -> window.section(NameList.class));
            HeadlessFx.run(() -> {
              names.newName().setText((String) tag);
              names.newName().fireEvent(new ActionEvent());
            });
            enter(table.key((String) tag), value);
          });
    }
    page("shortcuts");
    ShortcutsSection shortcuts = HeadlessFx.call(() -> window.section(ShortcutsSection.class));
    Map.of(CommandId.CAPTURE, KeyCode.J, CommandId.GO_TODAY, KeyCode.DIGIT0)
        .forEach((id, key) -> {
          ShortcutButton button = HeadlessFx.call(() -> shortcuts.button(id));
          HeadlessFx.run(button::fire);
          press(button, key, false, true);
        });

    assertEquals(byHand.result().preferences(), written());
    assertEquals(List.of(), new PreferencesReader().read(text()).problems());
  }

  /** Under the appearance: that of the layout, those of orgami, those of the folder. */
  @Test
  void thePalettesOfTheFolderAreOffered() {
    files.write(files.data().resolve("themes/moss.css"), new byte[0]);
    files.write(files.data().resolve("themes/garnet.css"), new byte[0]);
    files.write(files.data().resolve("themes/notes.txt"), new byte[0]);
    files.preferences("[ui]\ntheme = \"dark\"\npalette = \"gone\"\n");
    show();
    page("appearance/theme");
    assertEquals(
        List.of("Of the layout", "Garnet", "Slate", "Azure", "Lime", "Violet", "moss", "gone"),
        palettes());
    assertEquals(
        List.of("ui.theme", "ui.palette"),
        HeadlessFx.call(() ->
            window.form(path("ui.palette")).places().stream()
                .map(place -> place.path().toString())
                .toList()));
    assertEquals(
        "there is no palette \"gone\" and no file themes/gone.css, the colours of the layout are"
            + " used instead",
        paletteMessage());

    enter(path("ui.palette"), "azure");
    assertEquals("[ui]\ntheme = \"dark\"\npalette = \"azure\"\n", text());
    assertEquals("", paletteMessage());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("preferences-palette", scene);
    HeadlessFx.run(
        () -> ((ChoiceEditor) window.editor(path("ui.palette")).orElseThrow()).choose("moss"));
    settle();
    assertEquals(
        "the file themes/moss.css gives no colour for -og-window in the light appearance, the"
            + " colours of the layout are used instead",
        paletteMessage());

    // The file of the palette changes, and that of the preferences does not.
    files.write(
        files.data().resolve("themes/moss.css"), ".root { -og-window: red }".getBytes(UTF_8));
    files.write(files.data().resolve("themes/fern.css"), new byte[0]);
    HeadlessFx.run(session::refresh);
    HeadlessFx.waitUntil("palettes", () -> paletteMessageNow().contains("-og-surface"));
    assertEquals(List.of("fern", "moss"), palettes().subList(6, 8));

    enter(path("ui.palette"), "");
    assertEquals("[ui]\ntheme = \"dark\"\n", text());
  }

  private List<String> palettes() {
    return HeadlessFx.call(() ->
        ((ChoiceEditor) window.editor(path("ui.palette")).orElseThrow())
            .options().stream().map(Object::toString).toList());
  }

  private String paletteMessage() {
    return HeadlessFx.call(this::paletteMessageNow);
  }

  private String paletteMessageNow() {
    return window.form(path("ui.palette")).message(path("ui.palette")).orElseThrow();
  }

  /** It is in the file once it has an address; what is refused does not repeat the address. */
  @Test
  void calendarsAreAddedByTheirAddress() {
    show();
    page("calendar/others");
    PreferencePath rows = PreferencePath.of("calendar", "subscription");
    SubscriptionsSection list = HeadlessFx.call(() -> window.section(SubscriptionsSection.class));
    click(list.addButton());
    click(list.addButton());
    assertEquals(1, HeadlessFx.call(list::size));
    enter(rows.item(0).key("name"), "Garden club");
    enter(rows.item(0).key("color"), "#3366cc");
    assertEquals(List.of(), written().calendar().subscriptions());

    enter(rows.item(0).key("url"), "webcal://example.org/Zqx.ics");
    CalendarSubscription garden =
        new CalendarSubscription(
            "webcal://example.org/Zqx.ics",
            Optional.of("Garden club"),
            Optional.of("#3366cc"),
            60,
            false);
    assertEquals(List.of(garden), written().calendar().subscriptions());
    assertEquals("Garden club", HeadlessFx.call(() -> list.title(0)));

    TextEditor address =
        HeadlessFx.call(() -> (TextEditor) window.editor(rows.item(0).key("url")).orElseThrow());
    write(address, "http://example.org/Zqx.ics");
    String refused = message(rows.item(0).key("url"));
    assertTrue(refused.contains("http://"), refused);
    assertFalse(refused.contains("Zqx"), refused);
    assertEquals(List.of(garden), written().calendar().subscriptions());
  }

  /** Exactly one of three keys says when a holiday is: the one that is given takes the place. */
  @Test
  void aHolidayHasOneKindOfDay() {
    files.preferences("agenda.holiday = [{ name = \"H\", date = \"12-25\" }]\n");
    show();
    page("agenda/holidays");
    PreferencePath item = PreferencePath.of("agenda", "holiday").item(0);

    enter(item.key("easter"), 1L);
    assertEquals(new Holiday.FromEaster(1), written().agenda().holidays().getFirst().rule());
    enter(item.key("float"), Map.of("month", 11L, "weekday", "thursday", "rank", -1L));
    assertEquals(
        new Holiday.OnWeekday(11, DayOfWeek.THURSDAY, -1),
        written().agenda().holidays().getFirst().rule());
    HeadlessFx.run(() ->
        scene.getRoot().lookupAll(".scroll-pane").stream()
            .map(ScrollPane.class::cast)
            .forEach(pane -> pane.setVvalue(0.6)));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("preferences-holiday", scene);
    enter(item.key("date"), "02-29");
    assertEquals(
        new Holiday.OnDate(MonthDay.of(2, 29)), written().agenda().holidays().getFirst().rule());
  }

  /** Enters what the page that is shown has a field or a list for. */
  private void fill(PreferencePath path, Object value) {
    if (value instanceof Map<?, ?> table && !isEdited(path)) {
      table.forEach((key, part) -> {
        if (path.toString().equals("todo.keyword")) {
          NameList names =
              HeadlessFx.call(() ->
                  window
                      .sections()
                      .filter(NameList.class::isInstance)
                      .map(NameList.class::cast)
                      .findFirst()
                      .orElse(null));
          if (names == null) {
            return;
          }
          HeadlessFx.run(() -> names.select((String) key));
        }
        fill(path.key((String) key), part);
      });
    } else if (isEdited(path)) {
      enter(path, value);
    } else if (path.toString().equals("calendar.subscription") && isShown("calendar/others")) {
      List<?> items = (List<?>) value;
      for (int i = 0; i < items.size(); i++) {
        click(HeadlessFx.call(() -> window.section(SubscriptionsSection.class)).addButton());
        fill(path.item(i), items.get(i));
      }
    } else if (value instanceof List<?> items
        && !items.isEmpty()
        && items.getFirst() instanceof Map<?, ?>
        && isListed(path)) {
      ItemList list = HeadlessFx.call(() -> window.list(path));
      for (int i = 0; i < items.size(); i++) {
        int index = i;
        if (HeadlessFx.call(list::lines).size() <= i) {
          click(list.addButton());
        }
        HeadlessFx.run(() -> list.select(index));
        fill(path.item(i), items.get(i));
        // What a new item starts with and this one has not.
        for (String key : List.of("active", "query")) {
          PreferencePath start = path.item(i).key(key);
          if (isEdited(start) && !((Map<?, ?>) items.get(i)).containsKey(key)) {
            enter(start, "");
          }
        }
      }
    }
  }

  private boolean isShown(String page) {
    return HeadlessFx.call(() -> window.navigation().current().id().equals(page));
  }

  private boolean isEdited(PreferencePath path) {
    return HeadlessFx.call(() -> window.editor(path).isPresent());
  }

  private boolean isListed(PreferencePath path) {
    return HeadlessFx.call(() ->
        window
            .sections()
            .anyMatch(section -> section instanceof ItemList list && list.path().equals(path)));
  }

  @Test
  void anIconButtonIsAsHighAsItsIcon() {
    files.preferences(
        """
        [ui]
        font_scale = 1.0
        [shortcuts]
        capture = "Shortcut+K"
        [[view]]
        name = "All"
        [[view.block]]
        query = "todo"
        """);
    show();
    Set<String> found = new HashSet<>();
    for (Page page : Catalog.pages()) {
      page(page);
      for (double size : new double[] {11, 13, 14.5, 16.9, 20.8}) {
        HeadlessFx.run(() -> scene.getRoot().setStyle("-fx-font-size: " + size + "px"));
        IconButtons.check(scene.getRoot())
            .forEach(button -> found.add(HeadlessFx.call(button::getAccessibleText)));
      }
    }
    // The four makers of such a button: a list, the order of some choices, a field, a shortcut.
    for (String name :
        List.of(
            "Add",
            "Move up: ",
            "Use the default: Size of the text",
            "Use the default: New Entry…")) {
      assertTrue(found.stream().anyMatch(text -> text.startsWith(name)), () -> name + found);
    }
  }

  /** What a field shows without the file is what applies without the file. */
  @Test
  void theFieldsShowTheDefaultsOfOrg() {
    show();
    List<PreferencePath> shown = new ArrayList<>();
    for (Page page : Catalog.pages()) {
      page(page);
      HeadlessFx.run(() ->
          window
              .sections()
              .filter(Form.class::isInstance)
              .map(Form.class::cast)
              .flatMap(form -> form.places().stream())
              .forEach(place -> {
                PreferencePath path = place.path();
                Object fallback = place.field().fallback();
                // Those of an item cannot be without it.
                if (path.steps().getFirst().equals("todo")
                    || place.field().isAbsent(fallback)
                    || place.field().required()) {
                  return;
                }
                var edit =
                    PreferencesDocument.EMPTY.apply(
                        List.of(new PreferencesChange.Set(path, fallback)));
                assertTrue(
                    edit instanceof PreferencesEdit.Done done
                        && done.result().preferences().equals(Preferences.DEFAULTS),
                    path.toString());
                shown.add(path);
              }));
    }
    assertTrue(shown.size() > 50, "only " + shown.size());
  }

  private static List<Page> pages() {
    return Catalog.pages();
  }

  @ParameterizedTest
  @MethodSource("pages")
  void aChangeLeavesTheRestOfTheFileAsItIs(Page page) {
    files.withDemo();
    files.preferences("# mine\n" + text() + "\n[unknown]\nkey = 1 # kept\n");
    String before = text();
    show();
    page(page);
    assertEquals(before, text(), "nothing is written by looking");
  }

  @Test
  void oneChangeWritesItsOwnValueOnly() {
    files.withDemo();
    String before = text();
    show();

    page("org-text/logging");
    enter(path("log.done"), "note");
    assertEquals(before.replace("\ndone = \"time\"", "\ndone = \"note\""), text());

    enter(path("log.done"), "time");
    assertEquals(before, text());
  }

  @Test
  void aValueReturnsToItsDefaultByLeavingTheFile() {
    files.preferences("# mine\n[log]\ndone = \"time\"\nrepeat = \"none\" # own\n");
    show();
    page("org-text/logging");
    Form form = HeadlessFx.call(() -> window.form(path("log.done")));
    Button reset = form.resetButton(path("log.done")).orElseThrow();

    assertTrue(HeadlessFx.call(reset::isVisible));
    assertFalse(HeadlessFx.call(form.resetButton(path("log.reschedule")).orElseThrow()::isVisible));
    click(reset);
    assertEquals("# mine\n[log]\nrepeat = \"none\" # own\n", text());
    assertFalse(HeadlessFx.call(reset::isVisible));
    assertEquals(
        Optional.of("none"),
        HeadlessFx.call(
            () -> ((ChoiceEditor) form.editor(path("log.done")).orElseThrow()).chosen()));
  }

  @Test
  void aNumberOfClocksIsEnteredAsANumberAndADrawerAsAName() {
    files.preferences("");
    show();
    page("org-text/logging");

    enter(path("log.clock_into_drawer"), 3L);
    assertEquals(new LogPreferences.ClockDrawer.FromLine(3), written().log().clockIntoDrawer());
    enter(path("log.clock_into_drawer"), "TIMES");
    assertEquals(new LogPreferences.ClockDrawer.Named("TIMES"), written().log().clockIntoDrawer());
  }

  // --- Lists -----------------------------------------------------------------

  @Test
  void theItemsOfAListAreAddedMovedAndRemoved() {
    files.withDemo();
    show();
    page("agenda/views");
    ItemList list = HeadlessFx.call(() -> window.list(VIEWS));
    List<String> names = HeadlessFx.call(list::lines);
    assertEquals(List.of("Hearings", "Deadlines", "Waiting", "To bill"), names);
    assertTrue(HeadlessFx.call(list.upButton()::isDisabled));

    click(list.downButton());
    assertEquals(
        List.of("Deadlines", "Hearings", "Waiting", "To bill"), HeadlessFx.call(list::lines));
    // The form follows the item.
    assertEquals("Hearings", fieldText(VIEWS.item(1).key("name")));
    click(list.upButton());
    assertEquals(names, HeadlessFx.call(list::lines));

    click(list.addButton());
    assertEquals("New view", fieldText(VIEWS.item(4).key("name")));
    enter(VIEWS.item(4).key("name"), "Mine");
    assertEquals("Mine", HeadlessFx.call(list::lines).getLast());
    assertEquals("Mine", written().views().getLast().name());

    click(list.removeButton());
    assertEquals(names, written().views().stream().map(view -> view.name()).toList());
  }

  /** {@code ui.journal.parts} names the parts of the user, and may name none that is not there. */
  @Test
  void thePartsOfTheDayFollowThoseOfTheUser() {
    files.preferences(
        """
        [ui.journal]
        parts = ["late", "Phone", "to-do"]
        [[ui.journal.section]]
        name = "Phone"
        query = "tag:phone"
        """);
    show();
    page("notes/journal");
    PreferencePath sections = PreferencePath.of("ui", "journal", "section");
    ItemList list = HeadlessFx.call(() -> window.list(sections));
    assertEquals(List.of("late", "Phone", "to-do"), partsShown());
    OrderEditor parts = parts();
    assertTrue(HeadlessFx.call(() -> parts.box("Phone").isDisabled()));

    enter(sections.item(0).key("name"), "Calls");
    assertEquals(List.of("late", "Calls", "to-do"), partsOfFile());
    assertEquals(List.of("late", "Calls", "to-do"), partsShown());

    click(list.addButton());
    assertEquals(List.of("late", "Calls", "to-do", "New part"), partsShown());
    assertEquals(partsShown(), partsOfFile());
    HeadlessFx.run(parts.upButton("New part")::fire);
    settle();
    assertEquals(List.of("late", "Calls", "New part", "to-do"), partsOfFile());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("preferences-journal-own-parts", scene);

    // The last one is selected.
    click(list.removeButton());
    assertEquals(List.of("late", "Calls", "to-do"), partsOfFile());
    click(list.removeButton());
    assertEquals(List.of("late", "to-do"), partsOfFile());
    assertEquals(List.of("late", "to-do"), partsShown());

    click(list.addButton());
    TextEditor name =
        HeadlessFx.call(
            () -> (TextEditor) window.editor(sections.item(0).key("name")).orElseThrow());
    write(name, "late");
    assertEquals(List.of("late", "to-do", "New part"), partsOfFile());
    assertTrue(message(sections.item(0).key("name")).contains("is the name of a part of orgami"));
  }

  private OrderEditor parts() {
    return HeadlessFx.call(() -> (OrderEditor) editorNow("ui.journal.parts"));
  }

  private List<String> partsShown() {
    OrderEditor parts = parts();
    return HeadlessFx.call(
        () -> parts.words().stream().filter(word -> parts.box(word).isSelected()).toList());
  }

  private List<String> partsOfFile() {
    return written().ui().journal().parts().stream().map(PreferenceWord::word).toList();
  }

  /** {@code notes.daily.properties} may name none that is not declared. */
  @Test
  void thePropertiesOfTheDayFollowTheTypedOnes() {
    files.preferences(
        """
        [notes.daily]
        properties = ["mood", "Sleep"]
        [[property]]
        key = "Mood"
        [[property]]
        key = "Sleep"
        """);
    show();
    page("tasks/properties");
    PreferencePath properties = PreferencePath.of("property");
    enter(properties.item(0).key("key"), "Humour");
    assertEquals(List.of("Humour", "Sleep"), written().notes().daily().properties());
    ItemList list = HeadlessFx.call(() -> window.list(properties));
    HeadlessFx.run(() -> list.select(0));
    click(list.removeButton());
    click(list.removeButton());
    assertEquals(List.of(), written().properties());
    assertEquals(List.of(), written().notes().daily().properties());
  }

  @Test
  void whatTheFileNeedsCannotBeRemoved() {
    files.withDemo();
    String before = text();
    show();
    page("agenda/views");

    ItemList blocks = HeadlessFx.call(() -> window.list(VIEWS.item(0).key("block")));
    click(blocks.removeButton());

    assertEquals("Not saved: missing, expected at least one block", blocksMessage(blocks));
    assertEquals(before, text());
  }

  private String blocksMessage(ItemList list) {
    return HeadlessFx.call(list::message);
  }

  /** The states of Org are there without being written; a change beside them must not lose them. */
  @Test
  void theKeywordsOfOrgStayWhenOthersAreAdded() {
    files.write("a.org", "* TODO A\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    show();
    page("tasks/states");
    ItemList list = HeadlessFx.call(() -> window.list(SEQUENCES));
    assertEquals(List.of("TODO | DONE"), HeadlessFx.call(list::lines));

    click(list.addButton());

    assertEquals(
        List.of(List.of("TODO"), List.of("NEW_STATE")),
        written().todo().sequences().stream().map(sequence -> sequence.active()).toList());

    HeadlessFx.run(() -> list.select(0));
    enter(SEQUENCES.item(0).key("active"), List.of("TODO", "NEXT"));
    assertEquals(List.of("TODO", "NEXT"), written().todo().sequences().getFirst().active());
  }

  @Test
  void theFolderIsChosenWithTheDialogOfTheSystem() {
    files.withDemo();
    show();
    folderToChoose = files.root().resolve("agenda");
    FoldersEditor editor =
        (FoldersEditor) HeadlessFx.call(() -> window.editor(path("workspace.roots"))).orElseThrow();
    click(editor.addButton());

    assertEquals(
        List.of(files.root().toString(), folderToChoose.toString()), written().workspace().roots());
  }

  private String fieldText(PreferencePath path) {
    return HeadlessFx.call(
        () -> ((TextInputControl) window.editor(path).orElseThrow().control()).getText());
  }

  // --- What is refused -------------------------------------------------------

  @Test
  void anInvalidValueIsExplainedAtItsFieldAndNotWritten() {
    files.withDemo();
    String before = text();
    show();
    page("calendar/display");

    write((TextEditor) editor("agenda.day_end_hour"), "evening");
    assertEquals(
        "Not saved: expected a whole number from 1 to 24, found the text \"evening\"",
        message(path("agenda.day_end_hour")));
    assertEquals("evening", fieldText(path("agenda.day_end_hour")));
    assertEquals(before, text());

    // Another field can be written all the same, and the error stays in sight.
    enter(path("agenda.default_event_minutes"), 45);
    assertEquals(45, written().agenda().defaultEventMinutes());
    assertTrue(message(path("agenda.day_end_hour")).startsWith("Not saved"));

    write((TextEditor) editor("agenda.day_end_hour"), "20");
    assertEquals("", message(path("agenda.day_end_hour")));
  }

  private FieldEditor editor(String path) {
    return HeadlessFx.call(() -> window.editor(path(path))).orElseThrow();
  }

  /** None of the three is valid without the others: they are written together. */
  @Test
  void valuesThatNeedEachOtherAreWrittenTogether() {
    show();
    page("tasks/priorities");

    write((TextEditor) editor("priorities.highest"), "1");
    assertTrue(message(path("priorities.highest")).startsWith("Not saved"));
    write((TextEditor) editor("priorities.lowest"), "5");
    assertEquals("", text());
    write((TextEditor) editor("priorities.default"), "3");

    var priorities = written().priorities();
    assertEquals(
        "1 5 3", priorities.highest() + " " + priorities.lowest() + " " + priorities.standard());
    for (String key : List.of("highest", "lowest", "default")) {
      assertEquals("", message(PreferencePath.of("priorities", key)));
    }
  }

  @Test
  void aTypeTakesItsValuesAlong() {
    files.preferences(
        "[[property]]\nkey = \"P\"\ntype = \"enum\"\nvalues = [\"a\", \"b\"] # two\n");
    show();
    page("tasks/properties");
    PreferencePath property = PreferencePath.of("property").item(0);

    enter(property.key("type"), "integer");
    assertEquals("[[property]]\nkey = \"P\"\ntype = \"integer\"\n", text());

    HeadlessFx.run(
        () -> ((ChoiceEditor) window.editor(property.key("type")).orElseThrow()).choose("enum"));
    settle();
    assertEquals(
        "Not saved: missing, expected a list, each item a text that is not empty",
        message(property.key("values")));
    enter(property.key("values"), List.of("one word", "b"));
    assertEquals(List.of("one word", "b"), written().properties().getFirst().values());
  }

  @Test
  void aTargetChangesItsKind() {
    files.preferences(
        "[[capture.template]]\nname = \"N\"\n"
            + "target = { file = \"a.org\", outline = [\"X\"] } # there\n");
    show();
    page("capture/templates");
    PreferencePath target = PreferencePath.of("capture", "template").item(0).key("target");

    enter(target, Map.of("selected", true));
    assertEquals(
        "[[capture.template]]\nname = \"N\"\ntarget = { selected = true } # there\n", text());
    enter(target, Map.of("datetree", "j.org"));
    assertEquals(
        "[[capture.template]]\nname = \"N\"\ntarget = { datetree = \"j.org\" } # there\n", text());
    enter(target, Map.of("datetree", "j.org", "outline", List.of("Log")));
    assertEquals(
        "[[capture.template]]\nname = \"N\"\n"
            + "target = { datetree = \"j.org\", outline = [\"Log\"] } # there\n",
        text());
  }

  // --- Other programs --------------------------------------------------------

  @Test
  void aFileThatChangedMeanwhileIsReadAgainAndNotOverwritten() {
    files.preferences("[log]\ndone = \"none\"\n");
    show();
    page("org-text/logging");
    String other = "# edited elsewhere\n[log]\ndone = \"none\"\nrepeat = \"none\"\n";
    files.preferences(other); // The session has not looked yet.

    HeadlessFx.run(
        () -> ((ChoiceEditor) window.editor(path("log.done")).orElseThrow()).choose("note"));
    settle();

    assertEquals(other, text());
    assertTrue(HeadlessFx.call(window::notice).startsWith("The file preferences.toml was changed"));
    HeadlessFx.run(() -> {
      assertEquals(
          Optional.of("none"),
          ((ChoiceEditor) window.editor(path("log.repeat")).orElseThrow()).chosen());
      assertEquals(
          Optional.of("none"),
          ((ChoiceEditor) window.editor(path("log.done")).orElseThrow()).chosen());
    });

    enter(path("log.done"), "note");
    assertEquals(other.replaceFirst("\"none\"", "\"note\""), text());
  }

  /** The session has read the file and the window does not know yet. */
  @Test
  void aNameTypedForAnotherViewIsNotGivenToTheOneInItsPlace() {
    String one = "[[view]]\nname = \"One\"\nblock = [{ query = \"done\" }]\n";
    files.preferences(one);
    show();
    page("agenda/views");
    PreferencePath name = VIEWS.item(0).key("name");
    String byHand = one.replace("One", "Zero") + "\n" + one;

    HeadlessFx.run(() -> {
      PreferencesDocument seen = session.documentProperty().get().orElseThrow();
      files.preferences(byHand);
      // Has the session read the file. The window cannot follow before the end of this action.
      session.edit(seen, List.of(new PreferencesChange.Remove(VIEWS.item(0))), _ -> {});
      TextEditor field = (TextEditor) window.editor(name).orElseThrow();
      field.input().requestFocus();
      field.input().setText("First");
      window.page().requestFocus();
      assertFalse(window.isIdle());
    });
    settle();

    assertEquals(byHand, text());
    assertTrue(HeadlessFx.call(window::notice).startsWith("The file preferences.toml was changed"));
    assertEquals(
        "Zero",
        HeadlessFx.call(() -> ((TextEditor) window.editor(name).orElseThrow()).input().getText()));
  }

  @Test
  void theWindowFollowsAChangeByHand() {
    files.preferences("[log]\ndone = \"none\"\n");
    show();
    page("org-text/logging");

    files.preferences("[log]\ndone = \"time\"\n");
    session.refresh();
    HeadlessFx.waitUntil("notice", () -> !window.notice().isEmpty());

    assertEquals(
        Optional.of("time"),
        HeadlessFx.call(() -> ((ChoiceEditor) editorNow("log.done")).chosen()));
  }

  /** The words that are not in the list can be put in their place before they are checked. */
  @Test
  void theGroupsOfTheSidebarAreMovedWithTheKeys() {
    files.preferences("[ui.sidebar]\ngroups = [\"tags\", \"views\"]\n");
    show();
    page("appearance/sidebar");
    OrderEditor order = HeadlessFx.call(() -> (OrderEditor) editorNow("ui.sidebar.groups"));
    assertEquals(
        List.of("tags", "views", "pinned", "recent", "files", "notes", "categories", "calendars"),
        HeadlessFx.call(order::words));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> order.upButton("pinned").requestFocus());
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.awaitLayout(scene);
    assertEquals(1, HeadlessFx.call(() -> order.words().indexOf("pinned")));
    assertTrue(HeadlessFx.call(() -> order.upButton("pinned").isFocused()));
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.awaitLayout(scene);
    assertEquals("pinned", HeadlessFx.call(() -> order.words().getFirst()));
    assertTrue(HeadlessFx.call(() -> order.downButton("pinned").isFocused()));
    assertTrue(text().contains("[\"tags\", \"views\"]"), "nothing to write yet");
    HeadlessFx.run(order.box("pinned")::fire);
    settle();
    assertTrue(text().contains("[\"pinned\", \"tags\", \"views\"]"));
    Snapshots.save("preferences-sidebar-groups", scene);
  }

  private FieldEditor editorNow(String path) {
    return window.editor(path(path)).orElseThrow();
  }

  /** What is wrong with the file, and why a change is refused, are said in French as the rest. */
  @Test
  void problemsAreSaidInFrench() {
    files.preferences("[tags]\npersistent = [\"a b\"]\n[agenda]\nweek_start = 1\nlog_mode = 1\n");
    show(Language.FRENCH);
    HeadlessFx.awaitLayout(scene);
    String texts =
        String.join("\n", texts(HeadlessFx.call(window::page)))
            .replace('\u00a0', ' ')
            .replace('\u202f', ' ');
    assertTrue(
        texts.contains(
            "tags.persistent[0] : attendu : une étiquette : lettres, chiffres, _, @, # ou % ;"
                + " trouvé : le texte \"a b\""),
        texts);
    assertFalse(texts.contains("expected") || texts.contains("found"), texts);
    Snapshots.save("preferences-file-errors-fr", scene);

    files.preferences("");
    session.refresh();
    HeadlessFx.waitUntil("valid", () -> window.sections().findAny().isPresent());
    page("calendar/display");
    HeadlessFx.run(() -> {
      TextEditor editor = (TextEditor) editorNow("agenda.day_end_hour");
      editor.input().requestFocus();
      editor.input().setText("29");
      window.page().requestFocus();
    });
    settle();
    String refused = String.join("\n", texts(HeadlessFx.call(window::page)));
    assertTrue(refused.contains("attendu\u00a0: un nombre entier de 1 à 24"), refused);
  }

  @Test
  void aFileWithErrorsIsNotTouched() {
    files.preferences("[log]\ndone = \"later\"\n");
    show();

    List<String> texts = texts(HeadlessFx.call(window::page));
    assertTrue(texts.contains("The preferences have errors"), texts.toString());
    assertTrue(texts.stream().anyMatch(text -> text.contains("log.done")), texts.toString());
    assertEquals(0, HeadlessFx.call(() -> window.sections().count()));
    Snapshots.save("preferences-file-errors", scene);

    files.preferences("[log]\ndone = \"note\"\n");
    session.refresh();
    HeadlessFx.waitUntil("valid", () -> window.sections().findAny().isPresent());
  }

  // --- What the application does with it -------------------------------------

  @Test
  void aWordDeclaredHereIsAKeywordInTheOpenFiles() {
    files.withDemo();
    files.write("a.org", "* BLOCKED The delivery\n");
    show();
    assertEquals(Optional.empty(), keyword("a.org"));
    page("tasks/states");

    List<Object> active = new ArrayList<>(written().todo().sequences().getFirst().active());
    active.add("BLOCKED");
    enter(SEQUENCES.item(0).key("active"), active);

    SessionState state =
        TestWorkspace.await(session, now -> now.preferences().todo().equals(written().todo()));
    assertEquals(new Ready(), state.phase());
    assertEquals(Optional.of("BLOCKED"), keyword("a.org"));
    // Its settings are offered at once.
    assertTrue(HeadlessFx.call(() -> window.section(NameList.class).lines()).contains("BLOCKED"));
  }

  private Optional<String> keyword(String file) {
    return HeadlessFx.call(() ->
        session
            .stateProperty()
            .get()
            .content()
            .outline(files.root().resolve(file))
            .orElseThrow()
            .entries()
            .getFirst()
            .keyword());
  }

  @Test
  void theAppearanceAppliesAtOnceWithoutReadingTheFilesAgain() {
    files.withDemo();
    show();
    var content = HeadlessFx.call(() -> session.stateProperty().get().content());
    page("appearance/theme");

    enter(path("ui.theme"), "dark");

    HeadlessFx.waitUntil("dark", () -> scene.getPreferences().getColorScheme() == ColorScheme.DARK);
    assertTrue(content == HeadlessFx.call(() -> session.stateProperty().get().content()));
  }

  // --- Shortcuts -------------------------------------------------------------

  @Test
  void everyShortcutCanBeReplaced() {
    show();
    page("shortcuts");
    ShortcutsSection section = HeadlessFx.call(() -> window.section(ShortcutsSection.class));

    KeyCode[] keys = KeyCode.values();
    List<KeyCode> letters = Stream.of(keys).filter(KeyCode::isLetterKey).toList();
    List<KeyCode> digits =
        Stream.of(keys).filter(key -> key.isDigitKey() && !key.isKeypadKey()).toList();
    List<KeyCode> pool = new ArrayList<>(letters);
    pool.addAll(digits);
    // There are more commands than letters and digits.
    pool.addAll(Stream.of(keys).filter(KeyCode::isFunctionKey).toList());
    int next = 0;
    Set<String> chosen = new TreeSet<>();
    for (CommandId id : CommandId.values()) {
      ShortcutButton button = HeadlessFx.call(() -> section.button(id));
      HeadlessFx.run(button::fire);
      assertTrue(HeadlessFx.call(button::isWaiting));
      // There are more commands than keys too: the next ones have Ctrl in place of Shift, and the
      // rest have both.
      int round = next / pool.size();
      boolean shift = round != 1;
      boolean control = round != 0;
      KeyCode key = pool.get(next++ % pool.size());
      HeadlessFx.run(() ->
          button.fireEvent(
              new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, shift, control, true, false)));
      settle();
      assertEquals("", HeadlessFx.call(() -> section.message(id)), id.action());
      assertEquals(
          // The file has one name for the key of the shortcuts, on all systems.
          (control ? HostKeys.COMMAND ? "Ctrl-" : "Cmd-" : "")
              + "Alt-"
              + (shift ? "Shift-" : "")
              + key.getName(),
          written().shortcuts().get(id.action()));
      chosen.add(written().shortcuts().get(id.action()));
    }
    assertEquals(CommandId.values().length, chosen.size());

    Commands commands = new Commands(Messages.load(Language.ENGLISH), written().shortcuts());
    assertEquals(List.of(), commands.problems());
    assertEquals(
        chosen.size(),
        commands.all().stream()
            .map(command -> command.shortcut().orElseThrow())
            .distinct()
            .count());

    click(HeadlessFx.call(() -> section.resetButton(CommandId.UNDO)));
    assertFalse(written().shortcuts().containsKey("undo"));
  }

  @Test
  void keysThatAnotherCommandHasAreReportedThenTakenIfTheUserInsists() {
    show();
    page("shortcuts");
    ShortcutsSection section = HeadlessFx.call(() -> window.section(ShortcutsSection.class));
    ShortcutButton capture = HeadlessFx.call(() -> section.button(CommandId.CAPTURE));

    HeadlessFx.run(capture::fire);
    press(capture, KeyCode.Z, false, true);
    assertEquals(
        "Not saved: Undo has " + Shortcuts.parse("Cmd-Z").orElseThrow().getDisplayText() + ".",
        HeadlessFx.call(() -> section.message(CommandId.CAPTURE)));
    assertEquals("", text());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("preferences-shortcut-conflict", scene);

    click(HeadlessFx.call(() -> section.takeButton(CommandId.CAPTURE)));
    assertEquals(Map.of("undo", "", "capture", "Cmd-Z"), written().shortcuts());
    assertEquals("None", HeadlessFx.call(section.button(CommandId.UNDO)::getText));
  }

  @Test
  void aKeyWithoutModifierIsNoShortcut() {
    show();
    page("shortcuts");
    ShortcutsSection section = HeadlessFx.call(() -> window.section(ShortcutsSection.class));
    ShortcutButton search = HeadlessFx.call(() -> section.button(CommandId.SEARCH));

    HeadlessFx.run(search::fire);
    press(search, KeyCode.J, false, false);
    assertTrue(
        HeadlessFx.call(() -> section.message(CommandId.SEARCH))
            .startsWith("Not saved: a shortcut needs"));
    assertEquals("", text());

    HeadlessFx.run(search::fire);
    press(search, KeyCode.ESCAPE, false, false);
    assertEquals("", text());
    HeadlessFx.run(search::fire);
    // One that no command has on any system.
    press(search, KeyCode.F19, false, false);
    assertEquals(Map.of("search", "F19"), written().shortcuts());
    HeadlessFx.run(search::fire);
    press(search, KeyCode.BACK_SPACE, false, false);
    assertEquals(Map.of("search", ""), written().shortcuts());
  }

  @Test
  void mistakesOfTheFileAreShownWithTheirCommands() {
    files.preferences(
        "[shortcuts]\ncapture = \"Cmd-J\"\nsearch = \"Cmd-J\"\nredo = \"J\"\ndance = \"Cmd-D\"\n");
    show();
    page("shortcuts");
    ShortcutsSection section = HeadlessFx.call(() -> window.section(ShortcutsSection.class));

    HeadlessFx.run(() -> {
      assertEquals(
          "The file gives Cmd-J to this command too, but New Entry… has it.",
          section.message(CommandId.SEARCH));
      assertEquals("The file gives J, which is no shortcut.", section.message(CommandId.REDO));
    });
    assertTrue(
        texts(HeadlessFx.call(section::unknown))
            .contains("The file gives a shortcut to dance, which is no command."));
    click((Button) HeadlessFx.call(() -> section.unknown().lookup(".button")));
    assertFalse(written().shortcuts().containsKey("dance"));
  }

  // --- Images ----------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void images(Language language) {
    files.withDemo();
    show(language);
    String suffix = language == Language.FRENCH ? "-fr" : "-en";
    for (Page page : Catalog.pages()) {
      page(page);
      HeadlessFx.awaitLayout(scene);
      HeadlessFx.awaitLayout(scene);
      String name = "preferences-" + page.id().replace('/', '-') + suffix;
      assertNoTextIsCut(page);
      Snapshots.save(name, scene);
      if (Set.of("agenda/views", "capture/templates", "notes/journal", "tasks/states")
          .contains(page.id())) {
        HeadlessFx.run(() -> ((ScrollPane) scene.lookup(".page-scroll")).setVvalue(1));
        HeadlessFx.awaitLayout(scene);
        Snapshots.save(name + "-end", scene);
      }
    }
    page("calendar/display");
    HeadlessFx.run(() -> {
      TextEditor editor = (TextEditor) editorNow("agenda.day_end_hour");
      editor.input().requestFocus();
      editor.input().setText("29");
      window.page().requestFocus();
    });
    settle();
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("preferences-error" + suffix, scene);
  }

  /** A label or a button whose text does not fit ends with dots. */
  private void assertNoTextIsCut(Page page) {
    HeadlessFx.run(() ->
        all(scene.getRoot())
            .filter(node -> node instanceof Labeled && node.isVisible() && node.getScene() != null)
            .map(Labeled.class::cast)
            .filter(label -> label.getText() != null && !label.getText().isEmpty())
            .filter(label -> label.getStyleClass().stream().noneMatch("list-cell"::equals))
            .forEach(label ->
                label.lookupAll(".text").stream()
                    .filter(Text.class::isInstance)
                    .map(text -> ((Text) text).getText())
                    .filter(text -> !label.getText().equals(text))
                    .findFirst()
                    .ifPresent(text -> {
                      throw new AssertionError(page + ": " + label.getText() + " / " + text);
                    })));
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(PreferencesWindowTest::all))
        : Stream.of(node);
  }

  private static List<String> texts(Node node) {
    return HeadlessFx.call(() ->
        all(node)
            .filter(Labeled.class::isInstance)
            .map(child -> ((Labeled) child).getText())
            .toList());
  }
}
