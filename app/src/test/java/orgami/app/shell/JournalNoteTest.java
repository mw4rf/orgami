package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalLevel;
import orgami.app.journal.JournalPage;
import orgami.app.note.NewNoteSheet;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;

/** The note of the day in the middle of the Journal (plan/UI.md §3): it is there to be written. */
@ExtendWith(HeadlessFx.class)
class JournalNoteTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented. */
  private static final String NOTE =
      """
      #+title: 2026-12-02
      The ground was frozen this morning. See [[file:../plan.org][the plan]].

      * TODO Call the glazier
      SCHEDULED: <2026-12-02 Wed 14:00>
      About the small window.
      * Garden
      - [ ] Ask who lends a small digger
      - [X] Rake the leaves
      ** TODO Order the bulbs
      ** DONE Clean the feeder
      """;

  private static final String TREE =
      """
      * 2026
      ** 2026-12 December
      *** 2026-12-02 Wednesday
      Words of the day.
      """;

  private static final String DATETREE = "mode = \"datetree\"\ndatetree_file = \"tree.org\"\n";

  private static final String TEMPLATE =
      "template = [\"#+title: Day {yyyy}-{MM}-{dd}\", \"* Morning\", \"\"]\n";

  private static final String DIARY =
      """
      * Names
      %%(diary-anniversary 12 2 2000) Wedding (%d)
      * <2026-12-02 Wed> Visit
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private SettableClock clock;
  private FakeSystemCalendar calendar;
  private Path note;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    clock = new SettableClock("2026-12-02T09:40:00", ZoneOffset.UTC);
    files.clock = clock;
    calendar = new FakeSystemCalendar();
    note = files.write("days/2026-12-02.org", NOTE);
    files.write("plan.org", "#+title: Plan\nWords.\n");
    files.write("names.org", DIARY);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String before, String notes) {
    files.preferences(
        before
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + notes
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
  }

  private void open(double width, double height) {
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              calendar,
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void open(String before, String notes) {
    preferences(before, notes);
    open(1000, 760);
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private void awaitPage() {
    HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("page", () -> page().isReady());
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .forEach(letter ->
                Event.fireEvent(
                    scene.getFocusOwner(),
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        Character.toString(letter),
                        Character.toString(letter),
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
    HeadlessFx.awaitLayout(scene);
  }

  private boolean isEditing() {
    return fx(() ->
        page().pane().isEditor()
            && workbench.notes().isOpen()
            && workbench.notes().node().getScene() != null);
  }

  private void awaitEditor() {
    HeadlessFx.waitUntil("editor", this::isEditing);
    HeadlessFx.waitUntil(
        "keyboard", () -> fx(() -> workbench.notes().editor().focusedProperty().get()));
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitText(Path file, String text) {
    HeadlessFx.waitUntil("written", () -> Files.exists(file) && files.read(file).contains(text));
    awaitPage();
  }

  private void audit(String name, AccessibilityAudit audit) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readNames(name, scene.getRoot());
      audit.readSizes(name, scene.getRoot());
    });
    audit.measure(name, scene, scene::getRoot);
    audit.walk(name, scene, scene::getRoot);
  }

  private boolean isFocusIn(Node node) {
    return fx(() -> {
      for (Node one = scene.getFocusOwner(); one != null; one = one.getParent()) {
        if (one == node) {
          return true;
        }
      }
      return false;
    });
  }

  private Path day(int number) {
    return files.root().resolve("days/2026-12-%02d.org".formatted(number));
  }

  /** Goes to a day after today, or before it, and waits for what is shown of it. */
  private void go(int days) {
    HeadlessFx.run(() -> page().days().requestFocus());
    for (int i = 0; i < Math.abs(days); i++) {
      type(days > 0 ? KeyCode.RIGHT : KeyCode.LEFT);
    }
    awaitPage();
  }

  private void goToDraft(int days) {
    go(days);
    HeadlessFx.waitUntil("draft", () -> page().pane().isDraft() && page().isReady());
  }

  private void focusText() {
    HeadlessFx.run(page().pane()::focusPage);
    HeadlessFx.awaitLayout(scene);
  }

  private TextField field() {
    return (TextField) scene.lookup(".journal-add");
  }

  private void add(String text) {
    HeadlessFx.run(() -> {
      field().requestFocus();
      field().setText(text);
    });
    type(KeyCode.ENTER);
  }

  /** What the page of a draft shows. */
  private String pale() {
    return fx(() ->
        page().pane().lookupAll(".page-run").stream()
            .map(node -> ((Text) node).getText())
            .collect(Collectors.joining("|")));
  }

  private boolean says(String text) {
    return fx(() ->
        scene.getRoot().lookupAll(".label").stream()
            .filter(EntryWindow::isInSight)
            .anyMatch(node -> node instanceof Label label && label.getText().contains(text)));
  }

  /** The folder of the user; that of orgami may still be made after the window is there. */
  private Map<Path, String> disk() {
    return files.disk().entrySet().stream()
        .filter(one -> one.getKey().startsWith(files.root()))
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private static String name(Node node) {
    return String.valueOf(node.queryAccessibleAttribute(AccessibleAttribute.TEXT));
  }

  private Node mark(String title) {
    return scene.getRoot().lookupAll(".page-task").stream()
        .filter(EntryWindow::isInSight)
        .filter(node -> name(node).contains(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no mark of " + title));
  }

  // --- A day without a note ------------------------------------------------------------

  @Test
  void lookingAtTenDaysCreatesNothing() {
    open("", TEMPLATE);
    Map<Path, String> before = disk();
    for (int i = 0; i < 10; i++) {
      goToDraft(1);
      focusText();
      assertTrue(EntryWindow.isInSight(scene.lookup(".page-caret")));
    }
    assertEquals("Day 2026-12-12|Morning", pale());
    assertNull(page().pane().lookup(".button.primary-button"));
    assertEquals(before, disk());
  }

  @Test
  void theFirstCharacterCreatesTheNoteFromItsTemplate() {
    open("", TEMPLATE);
    goToDraft(1);
    focusText();
    write("R");
    write("ain");
    awaitEditor();
    HeadlessFx.waitUntil("written", () -> Files.exists(day(3)));
    awaitText(day(3), "Rain");
    assertEquals("#+title: Day 2026-12-03\n* Morning\n\nRain", files.read(day(3)).stripTrailing());
    type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("page", () -> !isEditing());
    awaitPage();
    assertFalse(fx(() -> page().pane().isDraft()));
    assertTrue(pale().contains("Rain"));
  }

  /** As in the other layouts, the first key is one of the normal mode, and it is not lost. */
  @Test
  void theFirstKeyOfVimIsForTheEditor() {
    open("[editor]\nkeymap = \"vim\"\n", TEMPLATE);
    goToDraft(1);
    focusText();
    write("iRain");
    awaitEditor();
    awaitText(day(3), "Rain");
    assertEquals("#+title: Day 2026-12-03\n* Morning\n\nRain", files.read(day(3)).stripTrailing());
  }

  /** The pale page, the field and what names the day are one below the other. */
  @Test
  void whatNamesADayWithoutANoteIsUnderItsPalePage() {
    nameThursday();
    open("", TEMPLATE);
    goToDraft(1);
    awaitUnder();
    double text = bottom(scene.lookup(".page-caret"));
    double field = bottom(field());
    double list = bottom(scene.lookup(".under-note-name"));
    assertTrue(text < field && field < list, text + ", " + field + ", " + list);
    focusText();
    write("Rain");
    awaitEditor();
    awaitText(day(3), "Rain");
    awaitUnder();
    assertTrue(bottom(field()) < bottom(scene.lookup(".under-note-name")));
  }

  private void nameThursday() {
    files.write(
        "plan.org",
        "#+title: Plan\nThe roof is lifted on [[file:days/2026-12-03.org][Thursday]].\n");
    files.write("days/2025-12-03.org", "#+title: 2025-12-03\nThe first snow.\n");
  }

  private void awaitUnder() {
    HeadlessFx.waitUntil(
        "under", () -> page().under().isReady() && scene.lookup(".under-note-name") != null);
    HeadlessFx.awaitLayout(scene);
  }

  private static double bottom(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()).getMaxY());
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, FRENCH"})
  void imagesOfWhatIsUnderThePalePage(int width, Language language) {
    messages = Messages.load(language);
    nameThursday();
    preferences("", TEMPLATE);
    open(width, 760);
    goToDraft(1);
    awaitUnder();
    focusText();
    Snapshots.save(
        "journal-note-empty-under-" + width + "-" + language.name().toLowerCase(Locale.ROOT),
        scene);
  }

  /** A click, or a space alone, only gives the text to be written. */
  @Test
  void openingTheTextCreatesNothing() {
    open("", TEMPLATE);
    Map<Path, String> before = disk();
    goToDraft(1);
    HeadlessFx.click(scene, () -> page().pane().lookup(".page-caret"));
    awaitEditor();
    type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("page", () -> !isEditing());
    awaitPage();
    assertTrue(fx(() -> page().pane().isDraft()));
    focusText();
    write(" ");
    awaitEditor();
    assertEquals(before, disk());
  }

  @Test
  void aDryRunCreatesNothingAndSaysSo() {
    open("[safety]\ndry_run = true\n", TEMPLATE);
    Map<Path, String> before = disk();
    goToDraft(1);
    focusText();
    write("Rain");
    awaitEditor();
    assertEquals("Rain", fx(() -> workbench.notes().editor().text()));
    HeadlessFx.waitUntil(
        "said",
        () ->
            scene.getRoot().lookupAll(".label").stream()
                .anyMatch(node ->
                    node instanceof Label label
                        && label.getText().contains(messages.text("note-editor.page.dry-run"))));
    assertEquals(before, disk());
  }

  @Test
  void aDayOfADateTreeWorksTheSame() {
    Path tree = files.write("tree.org", TREE);
    open("", DATETREE);
    assertTrue(pale().contains("Words of the day."));
    goToDraft(1);
    assertEquals(TREE, files.read(tree));
    assertEquals("2026-12-03 Thursday", pale());
    focusText();
    write("Rain");
    awaitEditor();
    awaitText(tree, "Rain");
    assertEquals(TREE + "*** 2026-12-03 Thursday\nRain", files.read(tree).stripTrailing());
  }

  @Test
  void withoutNotesOfDaysThePageLeadsToTheSetting() {
    open("", "mode = \"off\"\n");
    assertTrue(says(messages.text("journal.off")));
    assertFalse(fx(() -> EntryWindow.isInSight(field())));
    HeadlessFx.click(scene, () -> page().pane().lookup(".primary-button"));
    Stage preferences = workbench.preferencesWindow().stage();
    HeadlessFx.waitUntil("preferences", preferences::isShowing);
    String setting = messages.text("preferences.field.notes.daily.mode");
    HeadlessFx.waitUntil(
        "setting",
        () ->
            preferences.getScene().getFocusOwner() != null
                && String.valueOf(preferences.getScene().getFocusOwner().getAccessibleText())
                    .contains(setting));
    HeadlessFx.run(workbench.preferencesWindow()::close);
  }

  // --- Entries -------------------------------------------------------------------------

  @Test
  void anEntryOfAPastDayIsInTheNoteOfThatDay() {
    open("", "");
    go(-1);
    add("Rain on the lake");
    HeadlessFx.waitUntil("created", () -> Files.exists(day(1)));
    awaitText(day(1), "Rain on the lake");
    assertEquals("", fx(() -> field().getText()));
    assertTrue(isFocusIn(field()));
    add("TODO Call the plumber");
    awaitText(day(1), "Call the plumber");
    assertTrue(files.read(day(1)).contains("* TODO 09:40 Call the plumber\n"), files.read(day(1)));
    assertEquals(NOTE, files.read(note));
    type(KeyCode.ESCAPE);
    assertFalse(isFocusIn(field()));
    assertTrue(isFocusIn(page().pane()));
  }

  /** The names are those of the day that is shown, in the language of the window. */
  @ParameterizedTest
  @CsvSource({
    "ENGLISH, Tuesday 1 December 2026-W49",
    "FRENCH, mardi 1 décembre 2026-W49",
  })
  void anEntryNamesItsDayInTheLanguageOfTheWindow(Language language, String day) {
    messages = Messages.load(language);
    open("", "entry = \"* {EEEE} {d} {MMMM} {xxxx}-W{ww}: {text}\"\n");
    go(-1);
    add("Rain");
    HeadlessFx.waitUntil("created", () -> Files.exists(day(1)));
    awaitText(day(1), "Rain");
    assertTrue(files.read(day(1)).endsWith("* " + day + ": Rain\n"), files.read(day(1)));
  }

  /** Both are added, in their order, though the second one does not wait for the first. */
  @Test
  void entriesThatAreTypedFastAreAllAdded() {
    open("", "");
    goToDraft(1);
    HeadlessFx.run(() -> {
      for (String text : List.of("One", "Two", "Three")) {
        field().setText(text);
        field().fireEvent(new ActionEvent());
      }
    });
    awaitText(day(3), "Three");
    String text = files.read(day(3));
    assertTrue(text.indexOf("One") < text.indexOf("Two"), text);
    assertTrue(text.indexOf("Two") < text.indexOf("Three"), text);
  }

  @Test
  void theCommandTakesTheDayInSight() {
    open("", "");
    go(-1);
    run(CommandId.ADD_TO_DAILY_NOTE);
    assertTrue(isFocusIn(field()));
    run(CommandId.SHOW_AGENDA);
    run(CommandId.ADD_TO_DAILY_NOTE);
    HeadlessFx.waitUntil("sheet", () -> scene.lookup(".note-sheet") != null);
    HeadlessFx.run(() -> ((NewNoteSheet) scene.lookup(".note-sheet")).title().setText("Snow"));
    HeadlessFx.run(() -> ((NewNoteSheet) scene.lookup(".note-sheet")).title().requestFocus());
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("written", () -> files.read(note).contains("Snow"));
    assertFalse(Files.exists(day(1)));
  }

  @Test
  void whatIsTypedStaysIfItCannotBeAdded() {
    open("[safety]\ndry_run = true\n", "");
    Map<Path, String> before = disk();
    add("Rain");
    HeadlessFx.waitUntil("back", () -> field().getText().equals("Rain"));
    assertEquals(before, disk());
  }

  // --- The marks of headings -----------------------------------------------------------

  /** What Set State writes for a title of the note. */
  private String set(String title) {
    EntryInfo entry =
        session.stateProperty().get().content().outline(note).orElseThrow().entries().stream()
            .filter(one -> one.title().equals(title))
            .findFirst()
            .orElseThrow();
    HeadlessFx.run(() -> page().openEntry(entry));
    awaitPage();
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> !files.read(note).equals(NOTE));
    String written = files.read(note);
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(note).equals(NOTE));
    awaitSession(NOTE);
    go(1);
    go(-1);
    return written;
  }

  private void awaitSession(String text) {
    TestWorkspace.await(
        session,
        state ->
            state.content().outline(note).stream()
                .anyMatch(one -> one.file().document().text().equals(text)));
    awaitPage();
  }

  @Test
  void theMarkOfAHeadingDoesWhatSetStateDoes() {
    open("", "");
    for (String title : List.of("Call the glazier", "Order the bulbs", "Clean the feeder")) {
      String expected = set(title);
      HeadlessFx.click(scene, () -> mark(title));
      HeadlessFx.waitUntil("written", () -> !files.read(note).equals(NOTE));
      assertEquals(expected, files.read(note), title);
      run(CommandId.UNDO);
      HeadlessFx.waitUntil("undone", () -> files.read(note).equals(NOTE));
      awaitSession(NOTE);
    }
    assertTrue(mark("Call the glazier").getStyleClass().contains("day-mark-round"));
    assertTrue(mark("Order the bulbs").getStyleClass().contains("day-mark-box"));
  }

  @Test
  void theMarkOfAWrittenPageDoesTheSame() {
    open("", "");
    String expected = set("Order the bulbs");
    focusText();
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    HeadlessFx.click(scene, () -> mark("Order the bulbs"));
    HeadlessFx.waitUntil("written", () -> !files.read(note).equals(NOTE));
    assertEquals(expected, files.read(note));
    assertTrue(isEditing());
    HeadlessFx.waitUntil("followed", () -> workbench.notes().editor().text().equals(expected));
  }

  /** The text begins under the heading of the day: its first heading is not the first entry. */
  @Test
  void theMarksOfADayOfADateTreeAreThoseOfItsHeadings() {
    String before = TREE + "**** TODO Mend the fence\n**** TODO Feed the birds\n";
    Path tree = files.write("tree.org", before);
    open("", DATETREE);
    focusText();
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    HeadlessFx.click(scene, () -> mark("Feed the birds"));
    awaitText(tree, "**** DONE Feed the birds");
    assertTrue(files.read(tree).contains("**** TODO Mend the fence"));
  }

  @Test
  void theMarkOfAHeadingIsReachedWithTheKeyboard() {
    open("", "");
    focusText();
    type(KeyCode.HOME);
    for (int i = 0; i < 12 && files.read(note).equals(NOTE); i++) {
      type(KeyCode.DOWN);
      if (fx(
              () ->
                  name(
                      (Node)
                          scene
                              .getFocusOwner()
                              .queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM)))
          .equals(messages.text("page.task.mark", "Order the bulbs"))) {
        type(KeyCode.SPACE);
        awaitText(note, "** DONE Order the bulbs");
      }
    }
    assertTrue(files.read(note).contains("** DONE Order the bulbs"));
  }

  /** What was just typed is in the file before the state is written after it. */
  @Test
  void whatIsTypedIsSavedBeforeAMarkIsWritten() {
    open("", "");
    focusText();
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    write("Seeds too.");
    HeadlessFx.click(scene, () -> mark("Order the bulbs"));
    awaitText(note, "** DONE Order the bulbs");
    assertTrue(files.read(note).contains("Seeds too."));
  }

  // --- The head ------------------------------------------------------------------------

  private List<String> periods(String type) {
    return fx(() ->
        scene.getRoot().lookupAll(type).stream().map(node -> ((Labeled) node).getText()).toList());
  }

  @Test
  void theHeadSaysWhereTheDayIs() {
    open("", "");
    // A period has its figures without notes of its own too.
    assertEquals(List.of("Week 49", "December", "2026"), periods(".journal-period"));
    Hyperlink week = (Hyperlink) scene.lookup(".journal-period");
    assertEquals(messages.text("journal.period.open.weekly"), week.getTooltip().getText());
    Label dates = (Label) scene.lookup(".journal-dates");
    assertEquals("Wedding (26)", dates.getText());
    goToDraft(1);
    assertFalse(fx(() -> dates.isVisible()));
  }

  @Test
  void aPeriodLeadsToItsNote() {
    files.write("weeks/2026-W49.org", "#+title: The week\nWords.\n");
    preferences("", "");
    String text = files.read(files.preferencesFile());
    files.preferences(
        text.replace(
            "[workspace]", "[notes.weekly]\nmode = \"file\"\ndirectory = \"weeks\"\n[workspace]"));
    open(1000, 760);
    HeadlessFx.run(((Hyperlink) scene.lookup(".journal-period"))::fire);
    awaitPage();
    assertEquals(JournalLevel.WEEK, fx(() -> page().level()));
    HeadlessFx.waitUntil("note of the week", () -> pale().contains("Words."));
    run(CommandId.PLACE_BACK);
    awaitPage();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
  }

  @Test
  void theMenuIsThatOfTheNote() {
    open("", "");
    MenuButton menu = (MenuButton) scene.lookup(".journal-note-menu");
    HeadlessFx.run(menu::show);
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        List.of(
            messages.text("journal.menu.wiki"),
            messages.text("journal.menu.source"),
            fx(() -> window.commands().get(CommandId.REVEAL_FILE).title()),
            fx(() -> window.commands().get(CommandId.CARRY_OVER_OPEN_TASKS).title())
                + "\nThe notes of the 30 days before today have no open task without a date"),
        fx(() -> menu.getItems().stream().map(MenuItem::getText).toList()));
    HeadlessFx.run(menu::hide);
    assertTrue(fx(() -> menu.getItems().stream().limit(3).noneMatch(MenuItem::isDisable)));
    HeadlessFx.run(() -> menu.getItems().get(1).fire());
    HeadlessFx.waitUntil("source", () -> workbench.notes().isOpen());
    HeadlessFx.waitUntil("text", () -> workbench.notes().editor().text().equals(NOTE));
    assertFalse(fx(() -> workbench.notes().editor().isOnPage()));
  }

  @Test
  void theMenuOpensTheNoteInTheWiki() {
    open("", "");
    MenuButton menu = (MenuButton) scene.lookup(".journal-note-menu");
    HeadlessFx.run(() -> menu.getItems().getFirst().fire());
    HeadlessFx.waitUntil("wiki", () -> page().getScene() == null || !EntryWindow.isInSight(page()));
    goToDraftMenu();
  }

  private void goToDraftMenu() {
    run(CommandId.SHOW_JOURNAL);
    awaitPage();
    goToDraft(1);
    MenuButton menu = (MenuButton) scene.lookup(".journal-note-menu");
    assertTrue(
        fx(() ->
            menu.getItems().stream().filter(MenuItem::isVisible).allMatch(MenuItem::isDisable)));
  }

  // --- The keyboard --------------------------------------------------------------------

  @Test
  void theKeyboardGoesFromTheRowToTheEntries() {
    open("", "");
    HeadlessFx.run(() -> page().days().requestFocus());
    List<String> way = new ArrayList<>();
    for (int i = 0; i < 24 && !way.contains("add"); i++) {
      type(KeyCode.TAB);
      String here =
          fx(() -> {
            for (Node one = scene.getFocusOwner(); one != null; one = one.getParent()) {
              for (var name :
                  Map.of(
                          "journal-add", "add",
                          "page-view", "text",
                          "journal-head", "head",
                          "day-column", "column")
                      .entrySet()) {
                if (one.getStyleClass().contains(name.getKey())) {
                  return name.getValue();
                }
              }
            }
            return "";
          });
      if (!here.isEmpty() && !way.contains(here)) {
        way.add(here);
      }
    }
    assertEquals(List.of("column", "head", "text", "add"), way);
    assertTrue(fx(() -> field().getAccessibleText()).contains("December 2026"));
  }

  @Test
  void theNoteHasItsNamesItsKeysAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open("", TEMPLATE);
    audit("a rich note", audit);
    goToDraft(1);
    audit("a pale page", audit);
    AccessibilityBaseline.check("journal-note", audit);
    preferences("", "mode = \"off\"\n");
    session.refresh();
    HeadlessFx.waitUntil("off", () -> page().pane().lookup(".primary-button") != null);
    audit("no notes of days", audit);
    AccessibilityBaseline.check("journal-note", audit);
  }

  /** As a day that is gone to by its command: the pale page is what has the keyboard. */
  @ParameterizedTest
  @ValueSource(strings = {"", TEMPLATE})
  void aPalePageShowsThatItHasTheKeyboard(String template) throws IOException {
    Files.delete(note);
    open("", template);
    HeadlessFx.waitUntil("draft", () -> page().pane().isDraft());
    run(CommandId.SHOW_DAY_NOTE);
    awaitPage();
    AccessibilityAudit audit = new AccessibilityAudit();
    audit("a pale page", audit);
    focusText();
    audit("a pale page with the keyboard", audit);
    AccessibilityBaseline.check("journal-note-pale", audit);
  }

  // --- To be looked at -----------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    String name = width + "-" + language.name().toLowerCase(Locale.ROOT);
    preferences("", TEMPLATE + "[notes.weekly]\nmode = \"file\"\ndirectory = \"weeks\"\n");
    open(width, 760);
    Snapshots.save("journal-note-rich-" + name, scene);
    HeadlessFx.run(() -> field().requestFocus());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-note-field-" + name, scene);
    focusText();
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    Snapshots.save("journal-note-written-" + name, scene);
    type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("page", () -> !isEditing());
    goToDraft(1);
    focusText();
    Snapshots.save("journal-note-empty-" + name, scene);
    HeadlessFx.run(window.stage()::hide);
    files.write("tree.org", TREE);
    preferences("", DATETREE);
    open(width, 760);
    Snapshots.save("journal-note-datetree-" + name, scene);
    HeadlessFx.run(window.stage()::hide);
    preferences("", "mode = \"off\"\n");
    open(width, 760);
    Snapshots.save("journal-note-off-" + name, scene);
  }
}
