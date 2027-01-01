package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.calendar.GridDay;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.note.Passage;
import orgami.app.platform.FileSaver;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PreferencePages;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.When;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The demonstration of the preferences (plan/M13.md): the real window of the preferences beside the
 * real main window, in French, on a copy of the demonstration workspace. A setting is found by the
 * search, changed with its control, and seen in the main window while both are open. The file of
 * the preferences has the folder and the views at first, and nothing else.
 */
@ExtendWith(HeadlessFx.class)
class PreferencesScenarioTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 1, 14);
  private static final LocalDate DAY = LocalDate.of(2027, 1, 12);
  private static final LocalDateTime NOW = TODAY.atTime(9, 41);
  private static final String REPORT =
      "\n[[view]]\nname = \"Sums\"\n[[view.block]]\nquery = \"done or not done\"\n"
          + "group_by = \"category\"\nsum = \"CLOCKSUM\"\n";

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.FRENCH);
  private TestWorkspace files;
  private EntryWindow at;

  /** The file of the preferences before anything was chosen. */
  private String first;

  @BeforeEach
  void open() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse("2027-01-14T09:41:00Z"), ZoneOffset.UTC);
    files.withDemo();
    first =
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + EntryWindow.ALL
            + REPORT;
    files.preferences(first);
    at = EntryWindow.opened(files, messages);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- The window of the preferences -------------------------------------------

  private Optional<Stage> stage() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(Stage.class::isInstance)
            .map(Stage.class::cast)
            .filter(
                one -> one.isShowing() && messages.text("preferences.title").equals(one.getTitle()))
            .findFirst());
  }

  private Scene preferences() {
    if (stage().isEmpty()) {
      at.run(CommandId.PREFERENCES);
      HeadlessFx.waitUntil("preferences", () -> stage().filter(Stage::isFocused).isPresent());
    }
    Scene scene = fx(() -> stage().orElseThrow().getScene());
    HeadlessFx.awaitLayout(scene);
    return scene;
  }

  private void closePreferences() {
    preferences();
    HeadlessFx.typeShortcut(KeyCode.W);
    HeadlessFx.waitUntil("closed", () -> stage().isEmpty());
  }

  private <T extends Node> T find(Class<T> type, String style) {
    return fx(() -> type.cast(preferencesNow().lookup(style)));
  }

  /** The scene without a wait, for what is asked on the thread of JavaFX. */
  private Scene preferencesNow() {
    return stage().orElseThrow().getScene();
  }

  private Stream<Node> shown() {
    return EntryWindow.all(preferencesNow().getRoot()).filter(EntryWindow::isInSight);
  }

  /** Types words in the search field, as the user does after Cmd-F. */
  private void search(String words) {
    preferences();
    HeadlessFx.typeShortcut(KeyCode.F);
    TextField field = find(TextField.class, ".preference-search-field");
    assertTrue(fx(field::isFocused), "Cmd-F goes to the search");
    HeadlessFx.run(() -> field.setText(words));
    HeadlessFx.awaitLayout(preferences());
  }

  private ListView<?> results() {
    return find(ListView.class, ".preference-results");
  }

  /** The line of a setting among those found, once it is drawn. What is spoken ends in its key. */
  private Optional<Node> result(String key) {
    return fx(() ->
        shown()
            .filter(node -> node instanceof ListCell<?> cell && !cell.isEmpty())
            .filter(node -> String.valueOf(node.getAccessibleText()).endsWith(", " + key))
            .findFirst());
  }

  /** Searches for some words and clicks a setting among the results, which leads to its control. */
  private Node openBySearch(String words, String key) {
    search(words);
    int count = fx(() -> results().getItems().size());
    assertTrue(count > 0, "nothing found for: " + words);
    for (int i = 0; i < count && result(key).isEmpty(); i++) {
      int line = i;
      HeadlessFx.run(() -> results().scrollTo(line));
      HeadlessFx.awaitLayout(preferences());
    }
    HeadlessFx.click(
        preferences(),
        () -> result(key).orElseThrow(() -> new AssertionError(words + " does not find " + key)));
    return control(key);
  }

  /** The control that has the focus, which is that of the setting. */
  private Node control(String key) {
    HeadlessFx.awaitLayout(preferences());
    Node control = fx(() -> preferencesNow().getFocusOwner());
    assertEquals(title(key), fx(control::getAccessibleText));
    return control;
  }

  private String title(String key) {
    return messages.text("preferences.field." + key);
  }

  /** Chooses a value by its name, a number by its digits; turns a box over if there is no text. */
  private void change(Node control, String value) {
    switch (control) {
      case ComboBox<?> list -> HeadlessFx.run(() -> choose(list, value));
      case CheckBox box -> HeadlessFx.run(box::fire);
      case TextField field -> {
        HeadlessFx.run(() -> field.setText(value));
        HeadlessFx.type(KeyCode.ENTER);
      }
      default -> throw new AssertionError("no control for " + value + ": " + control.getClass());
    }
    HeadlessFx.awaitLayout(preferences());
  }

  private static <T> void choose(ComboBox<T> list, String name) {
    list.setValue(
        list.getItems().stream()
            .filter(item -> name.equals(item.toString()))
            .findFirst()
            .orElseThrow(() -> new AssertionError(name + " is not in " + list.getItems())));
  }

  private Optional<Button> resetButton(String key) {
    String name = messages.text("preferences.reset.field", title(key));
    return fx(() ->
        shown()
            .filter(node -> node instanceof Button && name.equals(node.getAccessibleText()))
            .map(Button.class::cast)
            .findFirst());
  }

  private void useDefault(String key) {
    HeadlessFx.waitUntil("a way back for " + key, () -> resetButton(key).isPresent());
    HeadlessFx.run(resetButton(key).orElseThrow()::fire);
    HeadlessFx.waitUntil("the default of " + key, () -> resetButton(key).isEmpty());
  }

  /** The pages in the tree. */
  private List<String> pages() {
    return fx(() -> {
      List<String> pages = new ArrayList<>();
      leaves(((TreeView<?>) preferencesNow().lookup(".preference-navigation")).getRoot(), pages);
      return pages;
    });
  }

  private static void leaves(TreeItem<?> item, List<String> pages) {
    if (item.isLeaf()) {
      pages.add(item.getValue().toString());
    }
    item.getChildren().forEach(child -> leaves(child, pages));
  }

  /** The names of the settings in sight on a page. */
  private List<String> settingsOf(String page) {
    HeadlessFx.run(() -> PreferencePages.show(preferencesNow(), page));
    HeadlessFx.awaitLayout(preferences());
    return fx(() ->
        shown()
            .filter(node -> node.getStyleClass().contains("preference-name"))
            .map(node -> ((Labeled) node).getText())
            .toList());
  }

  /** The preferences are those of the start with these lines more, each one once. */
  private void assertChosen(String... lines) {
    List<String> left = new ArrayList<>(files.read(files.preferencesFile()).lines().toList());
    left.removeIf(String::isBlank);
    first.lines().filter(line -> !line.isBlank()).forEach(line -> assertTrue(left.remove(line)));
    assertEquals(
        Stream.of(lines).sorted().toList(),
        left.stream().filter(line -> !line.startsWith("[")).sorted().toList());
  }

  // --- The main window -----------------------------------------------------------

  private CalendarPage calendar() {
    return at.workbench.calendar();
  }

  private void awaitCalendar() {
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  private Stream<Node> inSight(String style) {
    return at.scene.getRoot().lookupAll(style).stream().filter(EntryWindow::isInSight);
  }

  private LocalDate firstDay() {
    return fx(() ->
        calendar().hours().orElseThrow().modelProperty().get().days().stream()
            .map(GridDay::date)
            .findFirst()
            .orElseThrow());
  }

  private Node chip(EntryInfo entry) {
    return fx(() ->
        inSight(".entry-chip")
            .filter(node -> !node.getStyleClass().contains("chip-ghost"))
            .filter(node -> String.valueOf(node.getAccessibleText()).contains(entry.title()))
            .findFirst()
            .orElseThrow());
  }

  /** How far down the grid some hours are. */
  private double height(double hours) {
    return fx(() -> {
      List<Double> lines =
          calendar().grid().lookupAll(".hour-line").stream()
              .map(line -> line.localToScene(Point2D.ZERO).getY())
              .sorted()
              .toList();
      return (lines.get(2) - lines.get(1)) * hours;
    });
  }

  private String after(Operation operation, String text, int entry) {
    return Sample.after(
        operation, at.session.stateProperty().get().preferences(), files.demo(), text, entry, NOW);
  }

  private void awaitFile(String expected) {
    HeadlessFx.waitUntil("file", () -> files.read(files.demo()).equals(expected));
    HeadlessFx.waitUntil(
        "state",
        () ->
            at.session.stateProperty().get().content().outline(files.demo()).stream()
                .anyMatch(file -> file.file().document().text().equals(expected)));
    HeadlessFx.awaitLayout(at.scene);
  }

  private EntryInfo entry() {
    return Sample.only(at.session, one -> Sample.has(one, "SCHEDULED", DAY));
  }

  private String face() {
    return fx(() -> ((Labeled) at.scene.lookup(".view-title")).getFont().getFamily());
  }

  // --- The demonstration -----------------------------------------------------------

  @Test
  void theDemonstrationOfThePreferences() {
    at.run(CommandId.SHOW_WEEK);
    awaitCalendar();
    assertEquals(LocalDate.of(2027, 1, 11), firstDay());

    // The first day of the week, and the calendar beside.
    search("semaine");
    Snapshots.save("m13-week-search", preferences());
    HeadlessFx.type(KeyCode.ENTER);
    change(control("agenda.week_start"), "Dimanche");
    HeadlessFx.waitUntil("Sunday", () -> firstDay().equals(LocalDate.of(2027, 1, 10)));
    awaitCalendar();
    Snapshots.save("m13-week", at.scene);
    Snapshots.save("m13-week-preferences", preferences());

    // By the name that Org has for it: the first result, with the return key.
    search("org-log-done");
    Snapshots.save("m13-search", preferences());
    HeadlessFx.type(KeyCode.ENTER);
    change(control("log.done"), "Noter la date");
    HeadlessFx.waitUntil("a way back", () -> resetButton("log.done").isPresent());

    // What was changed, and nothing else.
    ToggleButton changedOnly =
        fx(() ->
            shown()
                .filter(ToggleButton.class::isInstance)
                .map(ToggleButton.class::cast)
                .filter(one ->
                    messages.text("preferences.changed-only").equals(one.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(changedOnly::fire);
    HeadlessFx.awaitLayout(preferences());
    assertEquals(
        List.of("files/folders", "agenda/views", "calendar/display", "org-text/logging"), pages());
    assertEquals(List.of(title("agenda.week_start")), settingsOf("calendar/display"));
    assertEquals(List.of(title("log.done")), settingsOf("org-text/logging"));
    Snapshots.save("m13-changed", preferences());

    // One goes back to its default, and out of the file.
    assertChosen("week_start = \"sunday\"", "done = \"time\"");
    HeadlessFx.run(resetButton("log.done").orElseThrow()::fire);
    HeadlessFx.waitUntil(
        "out of the file", () -> !files.read(files.preferencesFile()).contains("done = \"time\""));
    HeadlessFx.run(changedOnly::fire);
    HeadlessFx.awaitLayout(preferences());

    // Steps of half an hour: a third of an hour would have been a quarter.
    change(openBySearch("30 minutes", "calendar.gestures.drag_step_minutes"), "30 minutes");
    HeadlessFx.waitUntil(
        "step",
        () ->
            at.session.stateProperty().get().preferences().calendar().gestures().dragStepMinutes()
                == 30);
    awaitCalendar();
    EntryInfo entry = entry();
    String text = files.read(files.demo());
    HeadlessFx.drag(chip(entry), 0, height(0.33));
    When later =
        new When(
            OrgDate.of(DAY),
            Optional.of(new ClockTime(14, 30)),
            Optional.of(new ClockTime(18, 30)));
    String moved =
        after(
            new SetDate(
                PlanningKeyword.SCHEDULED,
                later,
                Optional.empty(),
                Optional.empty(),
                new NoteInput.Unasked()),
            text,
            Sample.index(entry));
    assertEquals(
        text.replace("<2027-01-12 Tue 14:00-18:00>", "<2027-01-12 Tue 14:30-18:30>"), moved);
    awaitFile(moved);
    awaitCalendar();
    Snapshots.save("m13-moved", at.scene);

    // Another face, which every system has.
    String before = face();
    change(openBySearch("police", "ui.fonts.interface"), "Serif");
    HeadlessFx.waitUntil("face", () -> !face().equals(before));
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("m13-face", at.scene);
    Snapshots.save("m13-face-preferences", preferences());

    closePreferences();
    assertChosen("week_start = \"sunday\"", "drag_step_minutes = 30", "interface = \"Serif\"");
    assertFalse(fx(at.workbench::hasFailed));
  }

  // --- One setting of each kind -------------------------------------------------------

  /**
   * Finds a setting, changes it, waits for what the main window shows then, and takes the change
   * back: the main window is as before, and so is the file.
   */
  private <T> void follows(String words, String key, String value, Supplier<T> look, T wanted) {
    HeadlessFx.awaitLayout(at.scene);
    T before = look.get();
    assertNotEquals(wanted, before, key);
    change(openBySearch(words, key), value);
    HeadlessFx.waitUntil(key + " in the main window", () -> look.get().equals(wanted));
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("m13-" + key.replaceAll("[._]", "-"), at.scene);
    useDefault(key);
    HeadlessFx.waitUntil(key + " as before", () -> look.get().equals(before));
    assertChosen();
  }

  /** The same for a setting that is seen in what a command writes. */
  private void governs(
      String words,
      String key,
      String value,
      Predicate<Preferences> isThere,
      Supplier<String> command,
      String wanted) {
    String before = command.get();
    assertFalse(before.contains(wanted), key);
    change(openBySearch(words, key), value);
    TestWorkspace.await(at.session, state -> isThere.test(state.preferences()));
    assertTrue(command.get().contains(wanted), key);
    useDefault(key);
    TestWorkspace.await(at.session, state -> !isThere.test(state.preferences()));
    assertEquals(before, command.get());
    assertChosen();
  }

  private List<String> texts(String style) {
    return fx(() ->
        inSight(style)
            .map(node -> node instanceof Text text ? text.getText() : ((Labeled) node).getText())
            .toList());
  }

  @Test
  void theCalendarFollowsItsSettings() {
    at.run(CommandId.SHOW_WEEK);
    awaitCalendar();
    follows(
        "12 heures",
        "dates.clock",
        "12 heures, 2:30 PM",
        () -> texts(".hour-name").contains("2:00 PM"),
        true);
    follows(
        "week-end",
        "calendar.shade_weekends",
        "",
        // Two days of the grid, and those of six weeks in the small month.
        () -> fx(() -> inSight(".weekend-shade").count()),
        14L);
    follows(
        "couleur calendrier",
        "agenda.color_by",
        "Aucune couleur",
        () -> fx(() -> chip(entry()).getStyleClass().contains("tint-neutral")),
        true);
    follows(
        "barre latérale droite",
        "ui.sidebar.side",
        "À droite",
        () -> fx(() -> x(".sidebar-pane") > x(".content-pane")),
        true);
    at.run(CommandId.SHOW_MONTH);
    awaitCalendar();
    follows(
        "numéros de semaine",
        "calendar.month.week_numbers",
        "",
        () -> texts(".week-number").size(),
        0);
  }

  private double x(String style) {
    return at.scene.lookup(style).localToScene(Point2D.ZERO).getX();
  }

  @Test
  void theListsTheEditorAndWhatIsWrittenFollowTheirSettings() {
    EntryInfo done =
        Sample.entries(at.session)
            .filter(PreferencesScenarioTest::isDone)
            .findFirst()
            .orElseThrow();
    Sample.select(at, done);
    follows(
        "tâches terminées",
        "lists.done_style",
        "Pâle et barré",
        () ->
            fx(() -> at.list().lookupAll(".done-strike").stream().anyMatch(EntryWindow::isInSight)),
        true);

    // The time of a clock, which is 9:41.
    EntryInfo entry = entry();
    String text = files.read(files.demo());
    governs(
        "arrondi",
        "clock.rounding_minutes",
        "30",
        now -> now.clock().roundingMinutes() == 30,
        () -> clockIn(entry, text),
        "CLOCK: [2027-01-14 Thu 09:30]");

    // The columns of an exported report.
    closePreferences();
    Sample.openView(at, "Sums");
    Path report = directory.resolve("report.csv");
    HeadlessFx.run(() ->
        at.workbench.setFileSaver(
            (_, _, _, chosen) -> chosen.accept(new FileSaver.Chosen(report, false))));
    governs(
        "point-virgule",
        "report.csv_separator",
        "Point-virgule",
        now -> now.report().csvSeparator() != Preferences.DEFAULTS.report().csvSeparator(),
        () -> export(report),
        ";");

    HeadlessFx.run(() ->
        at.workbench.edit(
            Passage.wholeFile(
                at.session.stateProperty().get().content().outline(files.demo()).orElseThrow())));
    HeadlessFx.waitUntil("editor", () -> fx(() -> at.scene.lookup(".org-editor")) != null);
    follows(
        "numéros de ligne",
        "editor.line_numbers",
        "Numéro dans le fichier",
        () -> texts(".line-number").contains("1"),
        true);
    follows("largeur du texte", "editor.text_width", "40", () -> caret() > 50, true);
    assertEquals(text, files.read(files.demo()));
    assertFalse(fx(at.workbench::hasFailed));
  }

  private static boolean isDone(EntryInfo entry) {
    return entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
  }

  /** Starts a clock, says what the file has then, which is what the engine makes, and undoes it. */
  private String clockIn(EntryInfo entry, String text) {
    Sample.select(at, entry);
    at.run(CommandId.CLOCK_IN);
    String running = after(new ClockIn(new ClockIn.Answer.Unasked()), text, Sample.index(entry));
    awaitFile(running);
    at.run(CommandId.UNDO);
    awaitFile(text);
    return running;
  }

  private String export(Path report) {
    assertFalse(Files.exists(report));
    // What is exported is the report in sight, which follows the preferences a moment after them.
    boolean semicolons =
        at.session.stateProperty().get().preferences().report().csvSeparator()
            != Preferences.DEFAULTS.report().csvSeparator();
    HeadlessFx.waitUntil(
        "the report follows",
        () ->
            fx(() ->
                at.workbench
                    .list()
                    .report()
                    .map(shown -> new String(shown.csv(), StandardCharsets.UTF_8))
                    .filter(text -> text.contains(";") == semicolons)
                    .isPresent()));
    at.run(CommandId.EXPORT_REPORT);
    HeadlessFx.waitUntil(
        "exported",
        () ->
            Files.exists(report)
                && !at.window.commands().get(CommandId.EXPORT_REPORT).disabled().get());
    String text = files.read(report);
    assertTrue(report.toFile().delete());
    return text;
  }

  /** How far the caret is from the edge of the editor, at the start of the text. */
  private double caret() {
    return fx(() -> {
      EditorControl editor = (EditorControl) at.scene.lookup(".org-editor");
      Node caret = editor.caretPlace();
      return caret.localToScene(caret.getLayoutBounds()).getMinX()
          - editor.localToScene(Point2D.ZERO).getX();
    });
  }
}
