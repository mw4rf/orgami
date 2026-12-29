package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.PaletteItem;
import orgami.app.controls.AgendaListView;
import orgami.app.editor.EditorControl;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages.Language;
import orgami.app.note.DiscardSheet;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.ReplaceBody.Extent;

/** The note editor in the window: what it opens, how it is left, and what the menus do in it. */
@ExtendWith(HeadlessFx.class)
class NoteEditorTest {
  private static final String FILE =
      """
      #+TITLE: Garden
      Before.
      * TODO Walk
      SCHEDULED: <2024-02-29 Thu>
      :PROPERTIES:
      :Effort: 1:00
      :END:
      :LOGBOOK:
      - Note taken on [2024-02-28 Wed 10:00] \\\\
        Dry.
      :END:
      Take the long way.

      Bring water.
      ** Shoes
      The old ones.
      * Read
      A page.
      """;

  private static final String WALK =
      "Take the long way.\n\nBring water.\n** Shoes\nThe old ones.\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  private void open(String text, String settings) {
    note = new NoteWindow(files, text, settings);
  }

  private void edit(String title) {
    open(FILE, "");
    note.edit(title);
  }

  private Passage passage(Extent extent) {
    FileOutline outline = note.session.stateProperty().get().content().outline(note.file).get();
    var entry = new SelectedEntry(outline.entries().getFirst());
    return switch (extent) {
      case SECTION -> Passage.section(entry);
      case SUBTREE -> Passage.subtree(entry);
      case BEFORE_FIRST_HEADLINE -> Passage.beforeFirstHeadline(outline);
      case WHOLE_FILE -> Passage.wholeFile(outline);
    };
  }

  private void openPassage(Extent extent) {
    HeadlessFx.run(() -> note.workbench.edit(passage(extent)));
    HeadlessFx.awaitLayout(note.scene);
  }

  // --- Opening ---------------------------------------------------------------

  @Test
  void theCommandOpensTheTextOfTheSelectionWithItsChildEntries() {
    edit("Walk");
    assertEquals(WALK, note.text());
    assertTrue(note.says("Walk"));
    assertTrue(note.says("a.org · " + note.messages.text("note-editor.extent.subtree")));
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
    assertEquals(TextPoint.START, note.caret());
    assertFalse(note.isEnabled(CommandId.OPEN_IN_EDITOR));
  }

  @Test
  void theSourceInTheInspectorOpensTheTextOfTheEntryAlone() {
    open(FILE, "");
    note.select("Walk");
    assertTrue(note.button("inspector.source.open").isEmpty());
    note.press("inspector.source.show");
    note.press("inspector.source.open");
    HeadlessFx.waitUntil("editor", note::isEditing);
    assertEquals("Take the long way.\n\nBring water.\n", note.text());
  }

  @Test
  void inTheOutlineWithoutSelectionTheCommandOpensTheWholeFile() {
    open(FILE, "");
    showOutline();
    note.run(CommandId.OPEN_IN_EDITOR);
    assertEquals(FILE, note.text());
    assertTrue(note.says("Garden"));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil(
        "outline", () -> note.workbench.outline().node().getScene() != null && !note.isEditing());
  }

  private void showOutline() {
    HeadlessFx.run(() -> note.workbench.openFile(note.file));
    HeadlessFx.waitUntil(
        "outline",
        () ->
            note.workbench.outline().outline().list().statusProperty().get()
                    == AgendaListView.Status.READY
                && note.workbench.outline().outline().list().listProperty().get().size() > 0);
  }

  @Test
  void theEditorIsNamedAfterTheEntry() {
    edit("Walk");
    assertEquals("Text of “Walk”, a.org", NoteWindow.fx(() -> note.control().getAccessibleHelp()));
    assertTrue(
        NoteWindow.fx(() ->
            NoteWindow.all(note.workbench.notes().node())
                .anyMatch(node ->
                    node instanceof Label label
                        && label.getLabelFor() == note.control()
                        && label.getText().equals("Walk"))));
  }

  @Test
  void theInspectorAndTheCommandsStayWithTheEntryThatIsEdited() {
    edit("Walk");
    assertEquals(
        List.of("Walk"),
        NoteWindow.fx(() ->
            note.workbench.selectedEntriesProperty().get().stream()
                .map(entry -> entry.title())
                .toList()));
    note.replace("long", "short");
    note.run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil(
        "done",
        () -> note.workbench.notes().entry().orElseThrow().keyword().orElseThrow().equals("DONE"));
    assertTrue(note.text().contains("short way"));
    note.run(CommandId.SAVE);
    note.awaitSaved();
    assertTrue(files.read(note.file).contains("* DONE Walk"));
    assertTrue(files.read(note.file).contains("Take the short way."));
  }

  // --- The bytes -------------------------------------------------------------

  /** A name says which bytes; both ends of the text and its line endings are what may be lost. */
  private enum Bytes {
    PLAIN("* a\nx\n** b\ny\n* c\n"),
    CARRIAGE_RETURNS("t\r\n* a\r\nx\r\n\r\n** b\r\ny\r\n* c\r\nz\r\n"),
    MIXED_LINE_ENDINGS("t\r\n* a\nx\r\ny\n** b\r\n* c\n"),
    NO_FINAL_NEWLINE("* a\nx\n** b\ny"),
    BYTE_ORDER_MARK("\uFEFFt\n* a\nx\n"),
    TABS("\t t\t\n* a\t:x:\n\tx\t\n** b\n \t\n"),
    OUTSIDE_THE_BASIC_PLANE("\uD83D\uDE00\n* a \uD83C\uDF3F\n\uD835\uDD38 e\u0301 \u00E9\n** b\n"),
    NOTHING_TO_SHOW("* a\n* b\n");

    private final String text;

    Bytes(String text) {
      this.text = text;
    }
  }

  @ParameterizedTest
  @EnumSource(Bytes.class)
  void theTextIsTheBytesOfTheFileAndOpeningAndClosingWritesNothing(Bytes sample) {
    open(sample.text, "");
    byte[] before = note.bytes();
    String whole = sample.text.substring(sample.text.startsWith("\uFEFF") ? 1 : 0);
    int body = sample.text.indexOf('\n', sample.text.indexOf("* a")) + 1;
    int child = sample.text.indexOf("\n** b") + 1;
    int next = sample.text.indexOf("\n* ", body - 1) + 1;
    int end = next > 0 ? next : sample.text.length();
    Map<Extent, String> expected =
        Map.of(
            Extent.WHOLE_FILE, whole,
            Extent.BEFORE_FIRST_HEADLINE, whole.substring(0, whole.indexOf("* a")),
            Extent.SUBTREE, sample.text.substring(body, end),
            Extent.SECTION, sample.text.substring(body, child > 0 ? child : end));
    for (Extent extent : Extent.values()) {
      openPassage(extent);
      assertArrayEquals(
          expected.get(extent).getBytes(StandardCharsets.UTF_8),
          note.text().getBytes(StandardCharsets.UTF_8),
          extent + "");
      note.press("note-editor.close");
      assertFalse(note.isEditing());
    }
    note.session.refresh();
    assertArrayEquals(before, note.bytes());
    assertEquals(0, note.saves());
    assertEquals(0, note.backups());
  }

  // --- Leaving ---------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void escapeAndCloseReturnToTheListWithItsSelectionAndItsPlace(boolean escape) {
    String many =
        IntStream.range(0, 200)
            .mapToObj(i -> "* Entry " + i + "\nText " + i + ".\n")
            .collect(Collectors.joining());
    open(many, "");
    note.edit("Entry 150");
    if (escape) {
      HeadlessFx.type(KeyCode.ESCAPE);
    } else {
      note.press("note-editor.close");
    }
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(note.isEditing());
    assertEquals(
        List.of("Entry 150"),
        NoteWindow.fx(
            () -> note.list().selectedRows().stream().map(row -> row.plainTitle()).toList()));
    assertTrue(note.says("Entry 150"), "the row is in sight");
    assertTrue(NoteWindow.fx(() -> note.list().isFocusWithin()));
  }

  @Test
  void escapeIsTheKeyMapsWhenItHasAUseForIt() {
    open(FILE, "[editor]\nkeymap = \"vim\"");
    note.edit("Walk");
    assertTrue(note.says("Normal"));
    note.typeKeys("i");
    HeadlessFx.awaitLayout(note.scene);
    assertTrue(note.says("Insert"));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(note.scene);
    assertTrue(note.isEditing());
    assertTrue(note.says("Normal"));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(note.isEditing());
  }

  @Test
  void aTextThatIsNotSavedIsNotLostWithoutBeingAsked() {
    edit("Walk");
    note.replace("long", "short");
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("sheet", this::asks);
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(note.isEditing());
    assertTrue(note.text().contains("short"));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("sheet", this::asks);
    note.press("note-editor.leave.discard");
    assertFalse(note.isEditing());
    note.assertFile(FILE);
  }

  private boolean asks() {
    return NoteWindow.fx(
        () -> NoteWindow.all(note.scene.getRoot()).anyMatch(DiscardSheet.class::isInstance));
  }

  // --- Folds and read-only files ---------------------------------------------

  private Set<Integer> folds() {
    return NoteWindow.fx(() -> Set.copyOf(note.control().document().foldHeaders()));
  }

  private List<String> shownLines() {
    return NoteWindow.fx(() -> {
      TextDocument document = note.control().document();
      return IntStream.range(0, document.rowCount())
          .mapToObj(row -> document.line(document.lineOfRow(row)))
          .toList();
    });
  }

  private static final String DEEP =
      """
      * a
      top
      :NOTES:
      n
      :END:
      ** b
      x
      *** c
      y
      ** d
      z
      """;

  @Test
  void drawersAreFoldedByDefaultAndTheTextIsNot() {
    open(DEEP, "");
    note.edit("a");
    assertEquals(
        List.of("top", ":NOTES:", "** b", "x", "*** c", "y", "** d", "z", ""), shownLines());
  }

  @Test
  void theStartupLineOfTheFileFoldsTheText() {
    open("#+STARTUP: overview\n" + DEEP, "");
    note.edit("a");
    assertEquals(List.of("top", ":NOTES:", "** b", "** d", ""), shownLines());
    openPassage(Extent.WHOLE_FILE);
    assertEquals(List.of("#+STARTUP: overview", "* a", ""), shownLines());
    assertEquals(TextPoint.START, note.caret());
  }

  @Test
  void theStartupLineCanShowTheHeadlinesAlone() {
    open("#+STARTUP: content\n" + DEEP, "");
    note.edit("a");
    assertEquals(List.of("top", ":NOTES:", "** b", "*** c", "** d", ""), shownLines());
  }

  @Test
  void theStartupLineCanStopAtALevel() {
    open("#+STARTUP: show2levels\n" + DEEP, "");
    openPassage(Extent.WHOLE_FILE);
    assertEquals(List.of("#+STARTUP: show2levels", "* a", "** b", "** d", ""), shownLines());
  }

  @Test
  void aReadOnlyFileOpensForReading() {
    note = new NoteWindow(files, DEEP, "");
    assertTrue(note.file.toFile().setWritable(false));
    TestWorkspace.refresh(note.session);
    note.edit("a");
    assertTrue(note.says(note.messages.text("read-only.protected")));
    note.typeKeys("lost");
    HeadlessFx.run(() -> note.control().paste());
    assertEquals(DEEP.substring(4), note.text());
    assertFalse(note.isEnabled(CommandId.SAVE));
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(4, 0)));
    int folded = folds().size();
    HeadlessFx.type(KeyCode.TAB);
    assertEquals(folded + 1, folds().size());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(note.isEditing());
  }

  // --- The menus -------------------------------------------------------------

  private MenuItem menuItem(String key) {
    return NoteWindow.fx(() ->
        NoteWindow.all(note.scene.getRoot())
            .filter(MenuBar.class::isInstance)
            .flatMap(bar -> ((MenuBar) bar).getMenus().stream())
            .flatMap(menu -> menu.getItems().stream())
            .filter(item -> note.messages.text(key).equals(item.getText()))
            .findFirst()
            .orElseThrow());
  }

  private void choose(String key) {
    assertFalse(NoteWindow.fx(() -> menuItem(key).isDisable()), key);
    HeadlessFx.run(menuItem(key)::fire);
  }

  private static String clipboard() {
    return NoteWindow.fx(() -> Clipboard.getSystemClipboard().getString());
  }

  @Test
  void theMenuOfTextFieldsActsOnTheEditor() {
    open(FILE, "");
    note.select("Read");
    assertTrue(NoteWindow.fx(() -> menuItem("menu.edit.copy").isDisable()));
    note.run(CommandId.OPEN_IN_EDITOR);
    choose("menu.edit.select-all");
    choose("menu.edit.cut");
    assertEquals("", note.text());
    assertEquals("A page.\n", clipboard());
    choose("menu.edit.paste");
    choose("menu.edit.paste");
    assertEquals("A page.\nA page.\n", note.text());
    choose("menu.edit.select-all");
    HeadlessFx.run(() -> {
      ClipboardContent other = new ClipboardContent();
      other.putString("other");
      Clipboard.getSystemClipboard().setContent(other);
    });
    choose("menu.edit.copy");
    assertEquals("A page.\nA page.\n", clipboard());
    PaletteItem palette =
        NoteWindow.fx(() ->
            note.window.paletteItems().stream()
                .filter(item -> item.title().equals(note.messages.text("menu.edit.cut")))
                .findFirst()
                .orElseThrow());
    assertTrue(palette.available());
    HeadlessFx.run(palette.action());
    assertEquals("", note.text());
  }

  @Test
  void undoInTheEditorIsItsOwnAndNeverThatOfTheFiles() {
    open(FILE, "");
    note.select("Read");
    note.run(CommandId.OPEN_IN_EDITOR);
    note.replace("page", "book");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.awaitFile(FILE.replace("A page.", "A book."));
    // The save and what was typed can both be undone: here, the text.
    note.run(CommandId.UNDO);
    assertEquals("A page.\n", note.text());
    assertEquals(note.messages.text("command.undo"), title(CommandId.UNDO));
    note.assertFile(FILE.replace("A page.", "A book."));
    HeadlessFx.waitUntil("nothing left to undo", () -> !note.isEnabled(CommandId.UNDO));
    HeadlessFx.typeShortcut(KeyCode.Z);
    HeadlessFx.run(note.window.commands().get(CommandId.UNDO)::run);
    note.run(CommandId.REDO);
    assertEquals("A book.\n", note.text());
    note.assertFile(FILE.replace("A page.", "A book."));
    // Elsewhere in the window, the save.
    HeadlessFx.run(() -> note.scene.getRoot().requestFocus());
    assertTrue(title(CommandId.UNDO).length() > note.messages.text("command.undo").length());
    note.run(CommandId.UNDO);
    note.awaitFile(FILE);
    HeadlessFx.waitUntil("the editor follows", () -> note.text().equals("A page.\n"));
    assertFalse(NoteWindow.fx(() -> note.editor().isModified()));
  }

  private String title(CommandId id) {
    return NoteWindow.fx(() -> note.window.commands().get(id).titleProperty().get());
  }

  // --- Saving ----------------------------------------------------------------

  @Test
  void saveWritesTheTextAndIsThereInTheEditorOnly() {
    open(FILE, "");
    assertFalse(note.isEnabled(CommandId.SAVE));
    note.edit("Walk");
    assertFalse(note.isEnabled(CommandId.SAVE));
    assertFalse(note.says(note.messages.text("note-editor.modified")));
    note.replace("long", "short");
    assertTrue(note.says(note.messages.text("note-editor.modified")));
    HeadlessFx.typeShortcut(KeyCode.S);
    note.awaitSaved();
    note.assertFile(FILE.replace("long", "short"));
    assertEquals(1, note.saves());
    assertFalse(note.isEnabled(CommandId.SAVE));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(note.isEditing());
  }

  @Test
  void theKeyMapsSaveWithTheirOwnKeys() {
    open(FILE, "[editor]\nkeymap = \"vim\"");
    note.edit("Read");
    note.typeKeys("x:w");
    HeadlessFx.type(KeyCode.ENTER);
    note.awaitFile(FILE.replace("A page.", " page."));
    note.awaitSaved();
  }

  @Test
  void aNewLineOfAFileWithCarriageReturnsHasOne() {
    String text = "* a\r\nx\r\n* b\r\n";
    open(text, "");
    note.edit("a");
    HeadlessFx.run(() -> {
      EditorControl control = note.control();
      control.moveTo(control.document().endOf(0));
      control.breakLine();
      control.type("y");
    });
    assertEquals("x\r\ny\r\n", note.text());
    note.run(CommandId.SAVE);
    note.awaitFile("* a\r\nx\r\ny\r\n* b\r\n");
    note.awaitSaved();
  }

  @Test
  void aWholeFileIsSavedToo() {
    open("\uFEFF" + FILE, "");
    openPassage(Extent.WHOLE_FILE);
    note.replace("Before.", "Before.\n* New\n** Below");
    note.run(CommandId.SAVE);
    note.awaitFile("\uFEFF" + FILE.replace("Before.", "Before.\n* New\n** Below"));
    note.awaitSaved();
  }

  // --- Appearance ------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void snapshot(Language language) {
    note = new NoteWindow(files, FILE.getBytes(StandardCharsets.UTF_8), "", language);
    note.edit("Walk");
    note.replace("long", "short");
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("note-editor-" + language.name().toLowerCase(Locale.ROOT), note.scene);
  }
}
