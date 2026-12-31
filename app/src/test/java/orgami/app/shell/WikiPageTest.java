package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ConfirmSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.PageSubject;
import orgami.app.journal.WikiPage;
import orgami.app.model.Banner;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel.Row;
import orgami.app.note.NewNoteSheet;
import orgami.app.platform.SystemCalendar;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.notes.NoteTree;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.store.FileLook;
import orgami.store.WritePolicy;

/** The page of the tab Wiki in the window (plan/UI.md §3, Wiki). */
@ExtendWith(HeadlessFx.class)
class WikiPageTest {
  /** Invented. */
  private static final String POND =
      """
      #+title: The pond
      It is deepest under the willow. The herons come from
      [[file:birds.org::*Herons][the north side]], and the plan is in
      [[file:../house.org::*Dig a hole][the list of the house]].

      * To do before the winter
      - [ ] Cut the reeds
      - [X] Clean the pump
      - [ ] Net against the leaves
      * What the water was like
      Clear until June, green in July. The /barley straw/ helped.
      """;

  private static final String BIRDS =
      """
      #+title: Birds of the garden
      * Tits
      They nest in the box on the shed, every year since it was put there.
      * Sparrows
      They are the first at the feeder, and the last to leave it.
      * Herons
      One comes at dawn to [[file:pond.org][the pond]] and stands there.
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path pond;
  private Path birds;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = LocalDate.of(2026, 12, 2);
    files.write("house.org", "* House\n** TODO Dig a hole\nSee [[file:notes/pond.org]].\n");
  }

  private void writeNotes() {
    pond = files.write("notes/pond.org", POND);
    birds =
        files.write(
            "notes/birds.org", BIRDS + "* A day like the others\nNothing new.\n".repeat(20));
    files.write(
        "notes/garden/tools.org", "#+title: Tools\nThe long net is the one for The pond.\n");
    files.write("notes/garden/seeds/beans.org", "#+title: Beans\nSow them in May.\n");
    files.write("notes/Zebra finch.org", "#+title: Élan and finch\n");
    files.write("notes/reading.org", "#+title: Reading list\n- [[file:birds.org][Birds]]\n");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(double width, double height, String settings) {
    files.preferences(
        settings
            + "[notes]\nfile_id = false\nroots = [\"notes\"]\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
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
              SystemCalendar.NONE,
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> fx(workbench::isComplete));
    HeadlessFx.awaitLayout(scene);
  }

  /** Opens the window on the tab. */
  private void openWiki() {
    writeNotes();
    open(1000, 700, "");
    run(CommandId.SHOW_WIKI);
    awaitPage();
  }

  private WikiPage page() {
    return workbench.wikiView();
  }

  private void awaitPage() {
    HeadlessFx.waitUntil("page", () -> fx(() -> page().getScene() != null && page().isReady()));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("page", () -> fx(() -> page().isReady()));
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> isEnabled(id));
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private boolean isEnabled(CommandId id) {
    return fx(() -> !window.commands().get(id).disabled().get());
  }

  private void type(KeyCode key) {
    HeadlessFx.type(key);
    HeadlessFx.awaitLayout(scene);
  }

  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .mapToObj(Character::toString)
            .forEach(letter ->
                Event.fireEvent(
                    scene.getFocusOwner(),
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        letter,
                        letter,
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
    HeadlessFx.awaitLayout(scene);
  }

  private List<Row> rows() {
    return fx(() -> page().lines().rows());
  }

  private List<String> labels() {
    return rows().stream().map(Row::label).toList();
  }

  private ListView<?> list() {
    return (ListView<?>) fx(() -> page().lookup(".sidebar-list"));
  }

  /** Clicks a line of the group of the notes. */
  private void choose(Path note) {
    clickLine(new SidebarItem.Note(note));
    awaitShown(note);
  }

  private void clickLine(SidebarItem.Key key) {
    int index = rows().stream().map(Row::key).toList().indexOf(key);
    assertTrue(index >= 0, "no line");
    HeadlessFx.run(() -> list().scrollTo(index));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        scene,
        () ->
            list().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell && !cell.isEmpty() && cell.getIndex() == index)
                .findFirst()
                .orElseThrow()
                .lookup(".sidebar-name"));
    HeadlessFx.awaitLayout(scene);
  }

  private Optional<Path> shown() {
    return fx(() ->
        page().getScene() == null
            ? Optional.<Path>empty()
            : page().pane().shownProperty().get().map(PageSubject::file));
  }

  private void awaitShown(Path file) {
    HeadlessFx.waitUntil("shown", () -> shown().equals(Optional.of(file)));
    awaitPage();
  }

  private void awaitOutline() {
    HeadlessFx.waitUntil(
        "outline",
        () ->
            fx(() ->
                workbench.outline().node().getScene() != null
                    && EntryWindow.isInSight(workbench.outline().node())));
    HeadlessFx.awaitLayout(scene);
  }

  private void followLink(String text) {
    HeadlessFx.click(
        scene,
        () ->
            page().pane().page().lookupAll(".page-run").stream()
                .filter(node -> node instanceof Text run && run.getText().contains(text))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no link " + text)));
    HeadlessFx.awaitLayout(scene);
  }

  private String text(String type) {
    return fx(() ->
        scene.lookup(type) instanceof Label label && EntryWindow.isInSight(label)
            ? label.getText()
            : "");
  }

  private String tab() {
    return fx(() ->
        scene.getRoot().lookupAll(".top-bar-tab").stream()
            .filter(node -> ((ToggleButton) node).isSelected())
            .map(node -> ((ToggleButton) node).getText())
            .findFirst()
            .orElse(""));
  }

  private boolean isEditing() {
    return fx(() ->
        page().pane().isEditor()
            && workbench.notes().isOpen()
            && workbench.notes().node().getScene() != null);
  }

  /** Takes another layout; the parts of the old one are in the window until the session has it. */
  private void layout(CommandId id, Layout layout) {
    run(id);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == layout);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitEditor() {
    HeadlessFx.waitUntil("editor", this::isEditing);
    HeadlessFx.waitUntil(
        "keyboard", () -> fx(() -> workbench.notes().editor().focusedProperty().get()));
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitText(Path file, String text) {
    HeadlessFx.waitUntil("written", () -> files.read(file).contains(text));
    awaitPage();
  }

  /** Where the row of a heading is from the top of the page. */
  private double heading(String title) {
    return fx(() -> {
      Node view = page().pane().page();
      return view.lookupAll(".page-run").stream()
          .filter(node -> node instanceof Text run && run.getText().contains(title))
          .map(node -> view.sceneToLocal(node.localToScene(node.getLayoutBounds())).getMinY())
          .findFirst()
          .orElse(Double.MAX_VALUE);
    });
  }

  // --- The column --------------------------------------------------------------------------

  /** Every group is opened in both, so that all the notes are compared. */
  @Test
  void theColumnHasTheNotesOfTheSidebarInTheSameOrder() {
    openWiki();
    for (Path folder : List.of(Path.of("notes/garden"), Path.of("notes/garden/seeds"))) {
      SidebarItem.Key key = new SidebarItem.NoteFolder(files.root().resolve(folder));
      HeadlessFx.run(() -> page().lines().goTo(key));
      HeadlessFx.run(() -> list().requestFocus());
      type(KeyCode.RIGHT);
    }
    List<Row> ofSidebar = notes(fx(() -> workbench.sidebar().rows()));
    assertEquals(ofSidebar, notes(rows()), "the same groups are open in both");
    assertEquals(
        List.of(
            "Notes",
            "garden",
            "seeds",
            "Beans",
            "Tools",
            "Birds of the garden",
            "Élan and finch",
            "Reading list",
            "The pond"),
        ofSidebar.stream().map(Row::label).toList());
  }

  /** The lines of the group of the notes, up to the next group. */
  private static List<Row> notes(List<Row> rows) {
    List<Row> notes = new ArrayList<>();
    boolean in = false;
    for (Row row : rows) {
      if (row.key() instanceof Section section) {
        in = section == Section.NOTES;
      }
      if (in) {
        notes.add(row);
      }
    }
    return notes;
  }

  @Test
  void theNotesAreThereWhenTheSidebarLeavesThemOut() {
    writeNotes();
    open(1000, 700, "[ui.sidebar]\ngroups = [\"views\"]\n");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    HeadlessFx.waitUntil("notes", () -> labels().contains("The pond"));
    assertTrue(
        fx(() -> workbench.sidebar().rows()).stream().noneMatch(row -> row.key() == Section.NOTES));
  }

  @Test
  void theFieldFindsNotesByTheirNamesAsTheyAreTyped() {
    openWiki();
    List<String> all = labels();
    HeadlessFx.run(() -> page().field().requestFocus());
    write("elan");
    assertEquals(List.of("Notes", "Élan and finch"), labels(), "without its accent");
    HeadlessFx.run(() -> page().field().clear());
    write("bean");
    assertEquals(List.of("Notes", "garden", "seeds", "Beans"), labels(), "in its folders");
    type(KeyCode.ENTER);
    awaitShown(files.root().resolve("notes/garden/seeds/beans.org"));
    type(KeyCode.ESCAPE);
    assertEquals("", fx(() -> page().field().getText()));
    HeadlessFx.waitUntil("recent", () -> labels().contains("Recent"));
    List<String> after = labels().subList(labels().indexOf("Notes"), labels().size());
    assertEquals(all, after, "no folder was opened by it");
    write("nothing like it");
    assertEquals(List.of(), rows());
    assertEquals("No note has this name.", fx(() -> page().nothing().getText()));
  }

  @Test
  void theArrowsWalkAndEnterShows() {
    openWiki();
    choose(birds);
    assertEquals("Wiki", tab());
    assertEquals("birds.org", text(".status-file"));
    assertEquals("Saved", text(".status-text"));
    type(KeyCode.DOWN);
    assertEquals(Optional.of(birds), shown(), "walking shows nothing");
    type(KeyCode.ENTER);
    awaitShown(files.root().resolve("notes/Zebra finch.org"));
    assertTrue(fx(() -> list().isFocused()), "the user may go on");
    HeadlessFx.waitUntil("recent", () -> labels().contains("Recent"));
    assertEquals(
        List.of("Recent", "Élan and finch", "Birds of the garden"), labels().subList(0, 3));
  }

  // --- The page ------------------------------------------------------------------------------

  @Test
  void aLinkShowsItsPageHereAndBackReturns() {
    openWiki();
    assertFalse(isEnabled(CommandId.GO_BACK));
    choose(pond);
    assertEquals(
        "No page before this one",
        fx(() -> window.commands().get(CommandId.GO_BACK).disabledReason().orElse("")));
    followLink("the north side");
    awaitShown(birds);
    HeadlessFx.waitUntil("at the heading", () -> heading("Herons") < 60);
    assertEquals("Wiki", tab());

    run(CommandId.GO_BACK);
    awaitShown(pond);
    assertFalse(isEnabled(CommandId.GO_BACK));
    run(CommandId.GO_FORWARD);
    awaitShown(birds);
    HeadlessFx.waitUntil("where it was", () -> heading("Herons") < 60);
    assertFalse(isEnabled(CommandId.GO_FORWARD));

    // Back and Forward are the same here.
    assertFalse(isEnabled(CommandId.PLACE_FORWARD));
    run(CommandId.PLACE_BACK);
    awaitShown(pond);
    assertFalse(isEnabled(CommandId.PLACE_BACK));
    run(CommandId.PLACE_FORWARD);
    awaitShown(birds);
    HeadlessFx.waitUntil("where it was", () -> heading("Herons") < 60);

    // What links to it, then a link to what is no note.
    HeadlessFx.waitUntil("links", () -> fx(() -> !page().pane().links().isEmpty()));
    HeadlessFx.run(() -> page().pane().links().getFirst().fire());
    awaitShown(files.root().resolve("notes/reading.org"));
    run(CommandId.GO_BACK);
    awaitShown(birds);
    run(CommandId.GO_BACK);
    awaitShown(pond);
    followLink("the list of the house");
    awaitOutline();
    assertEquals("", tab());
    run(CommandId.SHOW_WIKI);
    awaitShown(pond);
  }

  @Test
  void whatMentionsThePageIsUnderItsLinksAndBecomesOne() {
    openWiki();
    choose(pond);
    HeadlessFx.waitUntil("links", () -> fx(() -> page().pane().links().size() == 2));
    HeadlessFx.waitUntil("mention", () -> fx(() -> page().mentions().linkButtons().size() == 1));
    HeadlessFx.run(() -> page().mentions().linkButtons().getFirst().fire());
    HeadlessFx.waitUntil(
        "link", () -> files.read(files.root().resolve("notes/garden/tools.org")).contains("[["));
    HeadlessFx.waitUntil("third link", () -> fx(() -> page().pane().links().size() == 3));
    HeadlessFx.waitUntil("no mention", () -> fx(() -> !page().mentions().isVisible()));
  }

  @Test
  void aBoxOfThePageWritesWhatTheEditorWrites() {
    openWiki();
    choose(pond);
    HeadlessFx.click(
        scene,
        () ->
            page().pane().lookupAll(".page-box").stream()
                .filter(node -> node.getAccessibleText().startsWith("Cut the reeds"))
                .findFirst()
                .orElseThrow());
    awaitText(pond, "- [X] Cut the reeds");
    String clicked = files.read(pond);
    assertEquals(POND.replace("[ ] Cut", "[X] Cut"), clicked);
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(pond).equals(POND));
    awaitPage();
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().indexOf("Cut the"));
    });
    run(CommandId.TOGGLE_CHECKBOX);
    type(KeyCode.ESCAPE);
    awaitText(pond, "- [X] Cut the reeds");
    assertEquals(clicked, files.read(pond));
  }

  @Test
  void whatIsTypedIsSavedBeforeAnotherNoteIsShown() {
    openWiki();
    choose(birds);
    HeadlessFx.click(scene, () -> page().pane().lookup(".page-pencil"));
    awaitEditor();
    write("Seen today. ");
    assertEquals("Modified", text(".status-text"));
    clickLine(new SidebarItem.Note(pond));
    awaitText(birds, "Seen today. ");
    awaitShown(pond);
    assertFalse(isEditing());

    // The text gives the page back.
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    write("Frozen. ");
    type(KeyCode.ESCAPE);
    awaitText(pond, "Frozen. ");
    HeadlessFx.waitUntil("page", () -> !isEditing());
    awaitShown(pond);
  }

  @Test
  void whatCannotBeSavedKeepsTheEditorAndTheNote() {
    openWiki();
    choose(birds);
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    write("Seen today. ");
    files.edit(birds, "every year", "nearly every year");
    files.refresh(session, birds);
    HeadlessFx.waitUntil("conflict", () -> text(".status-text").startsWith("Not saved: "));
    clickLine(new SidebarItem.Note(pond));
    assertTrue(isEditing());
    assertTrue(fx(() -> workbench.notes().editor().text()).contains("Seen today. "));
    assertFalse(files.read(birds).contains("Seen today. "));
    assertEquals("birds.org", text(".status-file"));
  }

  // --- Files that go elsewhere -----------------------------------------------------------------

  @Test
  void aNewNameAndAMoveKeepThePage() {
    openWiki();
    choose(birds);
    choose(pond);
    HeadlessFx.type(KeyCode.F2);
    HeadlessFx.waitUntil("field", () -> fx(() -> page().lines().renaming().isPresent()));
    HeadlessFx.run(() -> {
      var field = page().lines().renaming().orElseThrow();
      field.replaceText(field.getSelection(), "lake");
    });
    HeadlessFx.type(KeyCode.ENTER);
    agree();
    Path lake = files.root().resolve("notes/lake.org");
    awaitShown(lake);
    assertEquals("Wiki", tab());
    assertEquals("lake.org", text(".status-file"));
    run(CommandId.GO_BACK);
    awaitShown(birds);
    run(CommandId.GO_FORWARD);
    awaitShown(lake);

    // The folder of the note gets another name: the note moves with it.
    choose(birds);
    clickLine(new SidebarItem.NoteFolder(files.root().resolve("notes/garden")));
    Path tools = files.root().resolve("notes/garden/tools.org");
    choose(tools);
    HeadlessFx.run(() ->
        page().lines().goTo(new SidebarItem.NoteFolder(files.root().resolve("notes/garden"))));
    HeadlessFx.type(KeyCode.F2);
    HeadlessFx.waitUntil("field", () -> fx(() -> page().lines().renaming().isPresent()));
    HeadlessFx.run(() -> page().lines().renaming().orElseThrow().setText("yard"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitShown(files.root().resolve("notes/yard/tools.org"));
  }

  /** The links to the file are said first. */
  private void agree() {
    HeadlessFx.waitUntil(
        "sheet", () -> fx(() -> scene.lookup(".sheet .primary-button") instanceof Button));
    HeadlessFx.run(() -> ((Button) scene.lookup(".sheet .primary-button")).fire());
  }

  /** The drawer of the sidebar is closed: nothing may be typed in a line that nobody sees. */
  @Test
  void aNameIsAskedForWhereTheUserSeesIt() {
    openWiki();
    choose(pond);
    run(CommandId.SHOW_JOURNAL);
    run(CommandId.SHOW_WIKI);
    awaitShown(pond);
    run(CommandId.RENAME_FILE);
    assertTrue(fx(() -> page().lines().renaming().isPresent()));
    assertTrue(fx(() -> workbench.sidebar().renaming().isEmpty()));
  }

  @Test
  void aNoteThatIsGoneLeavesTheColumn() throws IOException {
    openWiki();
    choose(birds);
    choose(pond);
    Files.delete(pond);
    files.refresh(session, pond);
    HeadlessFx.waitUntil("gone", () -> shown().isEmpty());
    HeadlessFx.waitUntil("told", () -> fx(() -> window.banners().banners().size() == 1));
    assertEquals("Wiki", tab());
    assertTrue(fx(() -> page().pane().asked().isEmpty()));
    run(CommandId.GO_BACK);
    awaitShown(birds);
  }

  @Test
  void aNoteThatTheUserPutsInTheTrashIsNoNews() {
    openWiki();
    choose(pond);
    run(CommandId.TRASH_FILE);
    HeadlessFx.waitUntil("sheet", () -> fx(() -> scene.lookup(".primary-button") != null));
    ConfirmSheet sheet =
        (ConfirmSheet)
            fx(() ->
                NoteWindow.all(scene.getRoot())
                    .filter(ConfirmSheet.class::isInstance)
                    .findFirst()
                    .orElseThrow());
    HeadlessFx.run(() -> ((Button) sheet.lookup(".primary-button")).fire());
    HeadlessFx.waitUntil("gone", () -> !FileLook.isThere(pond) && shown().isEmpty());
    HeadlessFx.awaitLayout(scene);
    assertTrue(
        fx(() -> window.banners().banners()).stream()
            .noneMatch(banner -> banner.title().equals(messages.text("palette.gone.file"))));
  }

  // --- From elsewhere ---------------------------------------------------------------------------

  @Test
  void theMapTheSearchAndTheSidebarLeadHere() {
    openWiki();
    run(CommandId.SHOW_LINK_MAP);
    assertEquals("Wiki", tab());
    HeadlessFx.waitUntil(
        "map", () -> fx(() -> !workbench.linkMap().view().picture().points().isEmpty()));
    HeadlessFx.run(() -> workbench.linkMap().open(Optional.of(pond)));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> workbench.linkMap().view().requestFocus());
    type(KeyCode.ENTER);
    awaitShown(pond);

    run(CommandId.SEARCH);
    HeadlessFx.run(() -> workbench.foundPage().field().setText("Herons"));
    HeadlessFx.waitUntil("results", () -> fx(workbench.foundPage()::isReady));
    HeadlessFx.waitUntil(
        "result", () -> fx(() -> workbench.foundPage().selectedProperty().get().isPresent()));
    type(KeyCode.ENTER);
    awaitShown(birds);
    HeadlessFx.waitUntil("at the heading", () -> heading("Herons") < 60);

    run(CommandId.SHOW_JOURNAL);
    run(CommandId.TOGGLE_SIDEBAR);
    ListView<?> lines = (ListView<?>) fx(() -> workbench.sidebar().lookup(".sidebar-list"));
    HeadlessFx.run(() -> {
      workbench.sidebar().goTo(new SidebarItem.Note(pond));
      lines.requestFocus();
    });
    type(KeyCode.ENTER);
    awaitShown(pond);
    assertEquals("Wiki", tab());
  }

  @Test
  void aNewNoteIsWrittenOnItsPage() {
    openWiki();
    choose(birds);
    run(CommandId.NEW_NOTE);
    HeadlessFx.waitUntil("sheet", () -> fx(() -> scene.lookup(".note-sheet") != null));
    HeadlessFx.run(() -> {
      NewNoteSheet sheet = (NewNoteSheet) scene.lookup(".note-sheet");
      sheet.title().setText("Hedge");
      ((Button) sheet.lookup(".primary-button")).fire();
    });
    awaitEditor();
    assertEquals("Wiki", tab());
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().length());
    });
    write("Cut it in August.");
    type(KeyCode.ESCAPE);
    Path hedge = files.root().resolve("notes/hedge.org");
    awaitText(hedge, "Cut it in August.");
    awaitShown(hedge);
    HeadlessFx.waitUntil("line", () -> labels().contains("Hedge"));
    run(CommandId.GO_BACK);
    awaitShown(birds);
  }

  @Test
  void aLinkOfTheTextOpensTheTextOfTheNoteOnItsPage() {
    openWiki();
    choose(pond);
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().indexOf("the north side"));
    });
    run(CommandId.FOLLOW_LINK);
    HeadlessFx.waitUntil(
        "other text",
        () -> fx(() -> workbench.notes().file().equals(Optional.of(birds)) && isEditing()));
    assertTrue(fx(() -> workbench.notes().editor().text()).startsWith("#+title: Birds"));
    write("Here ");
    assertTrue(fx(() -> workbench.notes().editor().text()).contains("Here * Herons"), "the cursor");
    type(KeyCode.ESCAPE);
    awaitShown(birds);
  }

  @Test
  void aLinkOfTheJournalShowsItsNoteHere() {
    files.write("days/2026-12-02.org", "Ice on [[file:../notes/birds.org::*Herons][the pond]].\n");
    writeNotes();
    open(1000, 700, "[notes.daily]\ndirectory = \"days\"\n");
    HeadlessFx.waitUntil(
        "journal",
        () ->
            fx(() ->
                EntryWindow.isInSight(workbench.journalView())
                    && workbench.journalView().isReady()
                    && workbench.journalView().lookup(".page-run") != null));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        scene,
        () ->
            workbench.journalView().lookupAll(".page-run").stream()
                .filter(node -> node instanceof Text run && run.getText().contains("the pond"))
                .findFirst()
                .orElseThrow());
    awaitShown(birds);
    assertEquals("Wiki", tab());
    HeadlessFx.waitUntil("at the heading", () -> heading("Herons") < 60);
  }

  @Test
  void theOtherLayoutsHaveTheOutlineOfTheNote() {
    openWiki();
    choose(pond);
    layout(CommandId.LAYOUT_PANES, Layout.PANES);
    awaitOutline();
    assertTrue(fx(() -> page().getScene() == null));
    layout(CommandId.LAYOUT_JOURNAL, Layout.JOURNAL);
    awaitShown(pond);
  }

  @Test
  void withoutANoteTheColumnSaysWhereTheyLive() {
    open(1000, 700, "");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    HeadlessFx.waitUntil("words", () -> fx(() -> page().nothing().isVisible()));
    assertEquals(
        "No note yet.\nNotes live in the folder “notes”.", fx(() -> page().nothing().getText()));
    assertTrue(isEnabled(CommandId.NEW_NOTE));
    assertFalse(isEnabled(CommandId.GO_BACK));
  }

  // --- The keyboard, screen readers ------------------------------------------------------------

  @Test
  void thePageHasItsNamesItsKeysAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    openWiki();
    audit("wiki without a page", audit);
    choose(pond);
    HeadlessFx.waitUntil("mention", () -> fx(() -> page().mentions().linkButtons().size() == 1));
    audit("wiki of a note", audit);
    HeadlessFx.run(() -> page().field().setText("nothing like it"));
    audit("wiki without a result", audit);
    AccessibilityBaseline.check("wiki-page", audit);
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

  // --- To be looked at -------------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "1000, ENGLISH, 1.0",
    "760, ENGLISH, 1.0",
    "760, ENGLISH, 1.3",
    "640, ENGLISH, 1.0",
    "1000, FRENCH, 1.0"
  })
  void images(double width, Language language, double scale) {
    messages = Messages.load(language);
    writeNotes();
    open(width, 700, "ui.font_scale = " + scale + "\n");
    String name =
        "wiki-"
            + (int) width
            + "-"
            + language.name().toLowerCase(Locale.ROOT)
            + (scale == 1 ? "" : "-large");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    Snapshots.save(name + "-choose", scene);
    choose(birds);
    choose(pond);
    HeadlessFx.waitUntil("mention", () -> fx(() -> page().mentions().linkButtons().size() == 1));
    Snapshots.save(name + "-note", scene);
    HeadlessFx.run(() -> page().field().requestFocus());
    write("be");
    Snapshots.save(name + "-filtered", scene);
    type(KeyCode.ESCAPE);
    run(CommandId.OPEN_IN_EDITOR);
    awaitEditor();
    Snapshots.save(name + "-editor", scene);
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH"})
  void imagesWithoutANote(double width, Language language) {
    messages = Messages.load(language);
    open(width, 700, "");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    Snapshots.save(
        "wiki-" + (int) width + "-" + language.name().toLowerCase(Locale.ROOT) + "-none", scene);
  }

  // --- A link to a note that is not there --------------------------------------

  private void take(String key) {
    String name = messages.text(key);
    HeadlessFx.waitUntil("button", () -> fx(() -> button(name).isPresent()));
    HeadlessFx.run(() -> button(name).orElseThrow().fire());
    HeadlessFx.awaitLayout(scene);
  }

  private Optional<Button> button(String name) {
    return window.banners().lookupAll(".button").stream()
        .map(Button.class::cast)
        .filter(one -> name.equals(one.getText()))
        .findFirst();
  }

  @Test
  void aLinkOfThePageMakesTheNoteThatIsNotThere() {
    writeNotes();
    files.write("notes/plan.org", "#+title: Plan\nAsk [[file:hedge.org][Hedge]] first.\n");
    open(1000, 700, "");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    Path plan = files.root().resolve("notes/plan.org");
    Path hedge = files.root().resolve("notes/hedge.org");
    choose(plan);
    followLink("Hedge");
    HeadlessFx.waitUntil("offer", () -> fx(() -> window.banners().banners().size() == 1));
    assertFalse(Files.exists(hedge));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("wiki-offer", scene);
    take("notes.offer.create");
    awaitEditor();
    assertEquals("Wiki", tab());
    assertEquals("#+title: Hedge\n", files.read(hedge));
    type(KeyCode.ESCAPE);
    awaitShown(hedge);
    run(CommandId.GO_BACK);
    awaitShown(plan);
    followLink("Hedge");
    awaitShown(hedge);
    assertFalse(isEditing());
  }

  @Test
  void aLinkOfTheJournalMakesTheNoteThatIsNotThere() {
    files.write("days/2026-12-02.org", "Ice on [[file:../notes/pool.org][the pool]].\n");
    writeNotes();
    open(1000, 700, "[notes.daily]\ndirectory = \"days\"\n");
    HeadlessFx.waitUntil(
        "text", () -> fx(() -> workbench.journalView().lookup(".page-run") != null));
    HeadlessFx.click(
        scene,
        () ->
            workbench.journalView().lookupAll(".page-run").stream()
                .filter(node -> node instanceof Text run && run.getText().contains("the pool"))
                .findFirst()
                .orElseThrow());
    take("notes.offer.create");
    awaitEditor();
    assertEquals("Wiki", tab());
    assertEquals("#+title: pool\n", files.read(files.root().resolve("notes/pool.org")));
  }

  /** The folder cannot be written: the gate says no, as to New Note. */
  @Test
  void aRefusalIsToldAndMakesNothing() {
    writeNotes();
    files.write("notes/plan.org", "Ask [[file:hedge.org][Hedge]] first.\n");
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(
                    List.of(new WritePolicy.Reason("test.refusal", "", Optional.empty())));
    open(1000, 700, "");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    choose(files.root().resolve("notes/plan.org"));
    Map<Path, String> before = files.disk();
    followLink("Hedge");
    take("notes.offer.create");
    HeadlessFx.waitUntil(
        "refusal",
        () ->
            fx(() ->
                window.banners().banners().stream()
                    .anyMatch(one -> one.tone() == Banner.Tone.REFUSAL)));
    assertEquals(before, files.disk());
    assertFalse(isEditing());
  }

  // --- Links by a name, and the names of the notes of days -----------------------------------

  @Test
  void aNameLeadsToItsNoteAndMakesTheOneThatIsNotThere() {
    writeNotes();
    Path plan =
        files.write("notes/plan.org", "#+title: Plan\nFrom [[The pond]] to [[Hedge row]].\n");
    open(1000, 700, "");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    final String before = files.read(plan);
    choose(plan);
    followLink("[[The pond]]");
    awaitShown(pond);
    HeadlessFx.waitUntil("links", () -> linkNames().contains("Plan"));
    run(CommandId.GO_BACK);
    awaitShown(plan);
    followLink("[[Hedge row]]");
    take("notes.offer.create");
    awaitEditor();
    Path hedge = files.root().resolve("notes/hedge-row.org");
    assertEquals("#+title: Hedge row\n", files.read(hedge));
    type(KeyCode.ESCAPE);
    awaitShown(hedge);
    run(CommandId.GO_BACK);
    awaitShown(plan);
    followLink("[[Hedge row]]");
    awaitShown(hedge);
    assertEquals(before, files.read(plan));
  }

  private List<String> linkNames() {
    return fx(() -> page().pane().links().stream().map(one -> one.getText()).toList());
  }

  private Optional<String> label(SidebarItem.Key key) {
    return rows().stream().filter(row -> row.key().equals(key)).map(Row::label).findFirst();
  }

  /** This year, another one, and a title of the user, in the lists of the tab and of the search. */
  @ParameterizedTest
  @CsvSource({
    "ENGLISH, Journal of 12 January, Journal of 1 January 2025",
    "FRENCH, Journal du 12 janvier, Journal du 1er janvier 2025"
  })
  void theNoteOfADayIsNamedInWords(Language language, String near, String far) {
    messages = Messages.load(language);
    writeNotes();
    Path first =
        files.write("notes/days/2026-01-12.org", "#+title: 2026-01-12\nIce on [[The pond]].\n");
    Path second = files.write("notes/days/2025-01-01.org", "Snow. [[The pond]] is under it.\n");
    Path named =
        files.write("notes/days/2026-01-13.org", "#+title: First thaw\nSee [[The pond]].\n");
    files.write("notes/days/2026-01-14.org", "#+title: 2026-01-14\nThe pond is dark.\n");
    open(1000, 700, "[notes.daily]\ndirectory = \"notes/days\"\n");
    run(CommandId.SHOW_WIKI);
    awaitPage();
    choose(pond);
    HeadlessFx.waitUntil("links", () -> linkNames().contains("First thaw"));
    assertTrue(linkNames().containsAll(List.of(near, far)), () -> "" + linkNames());
    HeadlessFx.waitUntil(
        "mentions",
        () ->
            fx(() ->
                EntryWindow.all(page().mentions())
                    .anyMatch(node ->
                        node instanceof Labeled one
                            && one.getText() != null
                            && one.getText().contains(near.replace("12", "14")))));

    HeadlessFx.run(() -> page().lines().goTo(new SidebarItem.NotesOf(NoteTree.Length.DAY)));
    HeadlessFx.run(() -> list().requestFocus());
    type(KeyCode.RIGHT);
    assertEquals(Optional.of(near), label(new SidebarItem.Note(first)));
    assertEquals(Optional.of(far), label(new SidebarItem.Note(second)));
    assertEquals(Optional.of("First thaw"), label(new SidebarItem.Note(named)));
    choose(first);
    HeadlessFx.waitUntil(
        "recent",
        () ->
            rows().stream()
                .anyMatch(
                    row -> row.key() instanceof SidebarItem.Recent && row.label().equals(near)));
    Snapshots.save("wiki-days-" + language.name().toLowerCase(Locale.ROOT), scene);

    run(CommandId.SEARCH);
    HeadlessFx.run(() -> workbench.foundPage().field().setText("ice"));
    HeadlessFx.waitUntil("results", () -> fx(workbench.foundPage()::isReady));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "result",
        () ->
            fx(() ->
                EntryWindow.all(workbench.foundPage().node())
                    .anyMatch(node ->
                        node instanceof Labeled one && near.equals(one.getText())
                            || node instanceof Text text && near.equals(text.getText()))));

    run(CommandId.LAYOUT_PANES);
    HeadlessFx.waitUntil(
        "the titles in the other layouts",
        () ->
            fx(() -> workbench.sidebar().rows()).stream()
                .anyMatch(row ->
                    row.key() instanceof SidebarItem.Recent && row.label().equals("2026-01-12")));
  }
}
