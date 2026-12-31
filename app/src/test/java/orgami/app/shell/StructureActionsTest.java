package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.PickResult;
import javafx.scene.text.Text;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.FolderSheet;
import orgami.app.controls.NoteSheet;
import orgami.app.controls.RefileSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.CapturePlace;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.WriteBanners;
import orgami.app.write.Incident;
import orgami.app.write.Outcome;
import orgami.app.write.PairOutcome;
import orgami.app.write.PartsOutcome;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.Archiving;
import orgami.engine.operations.DeleteSubtree;
import orgami.engine.operations.Demote;
import orgami.engine.operations.MoveSubtree;
import orgami.engine.operations.MovedSubtree;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.RefileAdd;
import orgami.engine.operations.RefilePlace;
import orgami.engine.operations.RefileRemove;
import orgami.engine.operations.Situation;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.GitSync;
import orgami.orgcore.text.SourceText;
import orgami.store.FileLook;
import orgami.store.UndoToken;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/**
 * Entries put elsewhere in the window, down to the bytes of the files, which are those of Emacs
 * (plan/FIDELITY.md, F12, F13, F14 and F20).
 */
@ExtendWith(HeadlessFx.class)
class StructureActionsTest {
  private static final Path CASES = Path.of("..", "oracle", "cases");
  private static final String THREE = "* A\n* Walk\nText.\n** Child\n* B\n";
  private static final String WORKSPACE_TARGETS =
      "[refile]\ntargets = [{ scope = \"workspace\", max_level = 2 }]\n";
  private static final String DRY_RUN = "[safety]\ndry_run = true\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow at;
  private TestRepositories repositories;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = LocalDate.of(2024, 2, 29);
  }

  @AfterEach
  void close() {
    if (repositories != null) {
      letGitGo();
    }
    if (at != null) {
      at.close();
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(String text) {
    open(text, "");
  }

  private void open(String text, String settings) {
    open(text, settings, Language.ENGLISH);
  }

  private void open(String text, String settings, Language language) {
    at = new NoteWindow(files, text.getBytes(StandardCharsets.UTF_8), settings, language);
  }

  private static String text(String name) {
    try {
      return Files.readString(CASES.resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The text of a case, with the paths of this test where the case has its own. */
  private String archived(String name) {
    return text(name)
        .replace("/home/oracle/oracle/input.org", WrittenPath.of(at.file))
        .replace("~/oracle/input.org", WrittenPath.of(at.file))
        .replace(":ARCHIVE_CATEGORY: input", ":ARCHIVE_CATEGORY: a");
  }

  private <T extends Node> Optional<T> node(Class<T> type) {
    return fx(() ->
        NoteWindow.all(at.scene.getRoot()).filter(type::isInstance).map(type::cast).findFirst());
  }

  private <T extends Node> T awaitSheet(Class<T> type) {
    HeadlessFx.waitUntil("sheet", () -> node(type).isPresent());
    HeadlessFx.awaitLayout(at.scene);
    return node(type).orElseThrow();
  }

  private void awaitOver() {
    HeadlessFx.waitUntil(
        "over",
        () ->
            !at.window.sheets().openProperty().get()
                && (at.isEnabled(CommandId.REFILE) || selected().isEmpty()));
  }

  private Banner awaitBanner(Banner.Tone tone) {
    HeadlessFx.waitUntil(
        "banner", () -> at.banners().stream().anyMatch(banner -> banner.tone() == tone));
    return at.banners().stream().filter(banner -> banner.tone() == tone).findFirst().orElseThrow();
  }

  private void awaitFile(Path file, String text) {
    HeadlessFx.waitUntil("file", () -> FileLook.isThere(file) && files.read(file).equals(text));
  }

  private List<String> selected() {
    return fx(() ->
        at.workbench.selectedEntriesProperty().get().stream().map(entry -> entry.title()).toList());
  }

  /** Waits until what is in sight is made from a text of the file, with a title selected. */
  private void awaitSelected(String title) {
    HeadlessFx.waitUntil(
        "selected: " + title,
        () ->
            selected().equals(List.of(title))
                && fx(() ->
                    at.workbench
                        .selectedEntriesProperty()
                        .get()
                        .getFirst()
                        .file()
                        .document()
                        .text()
                        .equals(
                            files.read(
                                at.workbench
                                    .selectedEntriesProperty()
                                    .get()
                                    .getFirst()
                                    .file()
                                    .path()))));
  }

  private AgendaListView outline() {
    return at.workbench.outline().outline().list();
  }

  private void openOutline() {
    HeadlessFx.run(() -> at.workbench.openFile(at.file));
    HeadlessFx.waitUntil("outline", () -> !titles(outline()).isEmpty());
    HeadlessFx.awaitLayout(at.scene);
  }

  private void selectInOutline(String title) {
    HeadlessFx.run(
        () -> assertTrue(outline().select(row -> row.plainTitle().equals(title)), title));
    at.awaitInspector(title);
  }

  private static List<String> titles(AgendaListView list) {
    return fx(() ->
        list.listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(item -> ((EntryRow) item).plainTitle())
            .toList());
  }

  /** Chooses the first heading that has a text. */
  private void refileTo(String typed) {
    RefileSheet sheet = awaitSheet(RefileSheet.class);
    HeadlessFx.run(() -> sheet.field().setText(typed));
    HeadlessFx.type(KeyCode.ENTER);
  }

  private void lock(String file, AtomicBoolean locked) {
    files.policy =
        _ ->
            (path, _) ->
                locked.get() && path.endsWith(file)
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#" + file))
                    : new WritePolicy.Answer.Allow();
  }

  /** Lets both files pass what is asked beforehand, and refuses the second once one is written. */
  private void refuseOnce(String second, String written, String first) {
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith(second)
                        && Files.exists(files.root().resolve(first))
                        && files.read(files.root().resolve(first)).contains(written)
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#" + second))
                    : new WritePolicy.Answer.Allow();
  }

  // --- The bytes that Emacs writes -------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "MOVE_DOWN, move-subtree-down",
    "MOVE_UP, move-subtree-up",
    "PROMOTE, promote-subtree",
    "DEMOTE, demote-subtree",
  })
  void theEntryStaysSelectedWhereItGoes(CommandId id, String name) {
    String before = text(name + "/input.org");
    open(before);
    at.select("Walk");
    at.run(id);
    at.awaitFile(text(name + "/expected.org"));
    awaitSelected("Walk");
    at.run(CommandId.UNDO);
    at.awaitFile(before);
    awaitSelected("Walk");
    at.run(CommandId.REDO);
    at.awaitFile(text(name + "/expected.org"));
  }

  @Test
  void anEntryIsDeletedOnceTheUserAgrees() {
    String before = text("cut-middle/input.org");
    open(before);
    at.select("Walk");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    assertTrue(at.says("1 entry under it is deleted too. Undo brings them back."));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(before);
    assertEquals(List.of("Walk"), selected());

    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    at.awaitFile(text("cut-middle/expected.org"));
    // Not the child, which goes with it.
    awaitSelected("B");
    at.run(CommandId.UNDO);
    at.awaitFile(before);
  }

  @Test
  void theLastEntryGivesWayToTheOneBefore() {
    open("* A\n* B\n** Child\n");
    at.select("B");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    at.press("delete.yes");
    at.awaitFile("* A\n");
    awaitSelected("A");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    assertTrue(at.says("Nothing else is deleted. Undo brings it back."));
    at.press("delete.yes");
    at.awaitFile("");
    HeadlessFx.waitUntil("nothing left", () -> selected().isEmpty());
  }

  /** The preferences say nothing: the headings of the first level of the same file. */
  @Test
  void anEntryIsRefiledInItsFile() {
    files.write("b.org", "* Elsewhere\n");
    String before = text("refile-last-child/input.org");
    open(before);
    at.select("Walk");
    at.run(CommandId.REFILE);
    RefileSheet sheet = awaitSheet(RefileSheet.class);
    assertEquals(List.of("a.org › A", "a.org › Plan", "a.org › End"), fx(sheet::shown));
    refileTo("plan");
    at.awaitFile(text("refile-last-child/expected.org"));
    // The row that takes its place, though the entry is still in the list.
    awaitSelected("Plan");
    at.run(CommandId.UNDO);
    at.awaitFile(before);
  }

  /** Its child is still in the list, and is not what takes its place. */
  @Test
  void aChildDoesNotTakeThePlaceOfItsParent() {
    open(THREE);
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("a.org a");
    at.awaitFile("* A\n** Walk\nText.\n*** Child\n* B\n");
    awaitSelected("B");
  }

  @Test
  void anEntryIsRefiledToAnotherFileInOneStep() {
    Path target = files.write("target.org", text("refile-file-last-child/files/target.org"));
    String before = text("refile-file-last-child/input.org");
    open(before, WORKSPACE_TARGETS);
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("target plan");
    awaitFile(target, text("refile-file-last-child/expected/target.org"));
    at.awaitFile(text("refile-file-last-child/expected.org"));
    awaitSelected("Plan");
    awaitOver();

    assertEquals(
        "Undo: move to another file",
        fx(() -> at.window.commands().get(CommandId.UNDO).titleProperty().get()));
    at.run(CommandId.UNDO);
    at.awaitFile(before);
    awaitFile(target, text("refile-file-last-child/files/target.org"));
    HeadlessFx.waitUntil("one step", () -> !at.isEnabled(CommandId.UNDO));
    at.run(CommandId.REDO);
    awaitFile(target, text("refile-file-last-child/expected/target.org"));
    at.awaitFile(text("refile-file-last-child/expected.org"));
  }

  /** Both files are completed, and all of it is one step (ids.ensure). */
  @Test
  void aRefileGivesTheIdentifiersThatBothFilesWant() {
    Path target = files.write("target.org", "* Plan\n");
    String before = "* Walk\n* Stay\n";
    open(before, WORKSPACE_TARGETS + "[ids]\nensure = \"file\"\n");
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("target plan");
    HeadlessFx.waitUntil("both", () -> ids(at.file) == 1 && ids(target) == 2);
    awaitOver();
    String[] after = {files.read(at.file), files.read(target)};
    at.run(CommandId.UNDO);
    at.awaitFile(before);
    awaitFile(target, "* Plan\n");
    HeadlessFx.waitUntil("one step", () -> !at.isEnabled(CommandId.UNDO));
    at.run(CommandId.REDO);
    awaitFile(target, after[1]);
    at.awaitFile(after[0]);
  }

  private long ids(Path file) {
    return files.read(file).lines().filter(line -> line.startsWith(":ID: ")).count();
  }

  /** Emacs gives such a name too. On Windows the store refuses it. */
  @Test
  void aNewArchiveWithANameThatWindowsReservesIsToldBefore() {
    open("#+ARCHIVE: con.org::\n* A\n* B\n");
    at.select("A");
    at.run(CommandId.ARCHIVE);
    awaitSheet(ConfirmSheet.class);
    assertTrue(
        at.says(
            "If you also use these files on Windows, note that con is a name that Windows keeps for"
                + " a device, not for a file."));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    assertFalse(Files.exists(files.root().resolve("con.org")));
  }

  @Test
  void theFirstEntryOfAnArchiveIsConfirmed() {
    String before = text("archive-new-file/input.org");
    open(before);
    Path archive = files.root().resolve("a.org_archive");
    at.select("Walk");
    at.run(CommandId.ARCHIVE);
    awaitSheet(ConfirmSheet.class);
    assertTrue(at.says("It goes to a new file, a.org_archive. Undo cannot take this back"));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(before);
    assertFalse(Files.exists(archive));

    at.run(CommandId.ARCHIVE);
    awaitSheet(ConfirmSheet.class);
    at.press("archive.new.yes");
    awaitFile(archive, archived("archive-new-file/expected/input.org_archive"));
    at.awaitFile(text("archive-new-file/expected.org"));
    awaitSelected("B");

    // It is said, and neither file is touched.
    at.run(CommandId.UNDO);
    assertEquals(
        "This change created the file, and orgami deletes no Org file.",
        awaitBanner(Banner.Tone.REFUSAL).text());
    at.assertFile(text("archive-new-file/expected.org"));
    assertEquals(archived("archive-new-file/expected/input.org_archive"), files.read(archive));
  }

  @Test
  void anEntryIsArchivedInAFileThatExists() {
    String before = text("archive-existing-file/input.org");
    String old = text("archive-existing-file/files/input.org_archive");
    Path archive = files.write("a.org_archive", old);
    open(before);
    at.select("Walk");
    at.run(CommandId.ARCHIVE);
    // The first line is not of today.
    awaitFile(
        archive,
        archived("archive-existing-file/expected/input.org_archive")
            .replace(
                "from file " + WrittenPath.of(at.file), "from file /home/oracle/oracle/input.org"));
    at.awaitFile(text("archive-existing-file/expected.org"));
    awaitSelected("B");
    at.run(CommandId.UNDO);
    at.awaitFile(before);
    awaitFile(archive, old);
  }

  @Test
  void theArchiveMayBeAHeadingOfTheFile() {
    String before = text("archive-location-heading-same-file/input.org");
    open(before, "[archive]\nlocation = \"::* Finished\"\n");
    at.select("Walk");
    at.run(CommandId.ARCHIVE);
    at.awaitFile(archived("archive-location-heading-same-file/expected.org"));
    awaitSelected("Finished");
    at.run(CommandId.UNDO);
    at.awaitFile(before);
  }

  /** The file itself has the last word. */
  @Test
  void theFileSaysWhereItsArchiveIs() {
    Path archive = files.write("old.org", "* Old\n");
    open("#+ARCHIVE: old.org::\n* Walk\n* B\n", "[archive]\nlocation = \"::* Finished\"\n");
    at.select("Walk");
    at.run(CommandId.ARCHIVE);
    at.awaitFile("#+ARCHIVE: old.org::\n* B\n");
    HeadlessFx.waitUntil("archived", () -> files.read(archive).contains("* Walk\n"));
    assertTrue(files.read(archive).startsWith("* Old\n"));
  }

  // --- What can be done ------------------------------------------------------

  @Test
  void commandsAreEnabledWhenTheyCanAct() {
    open(THREE);
    at.select("A");
    assertFalse(at.isEnabled(CommandId.MOVE_UP));
    assertTrue(at.isEnabled(CommandId.MOVE_DOWN));
    assertFalse(at.isEnabled(CommandId.PROMOTE));
    assertTrue(at.isEnabled(CommandId.DEMOTE));
    at.select("Child");
    assertFalse(at.isEnabled(CommandId.MOVE_UP));
    assertFalse(at.isEnabled(CommandId.MOVE_DOWN));
    assertTrue(at.isEnabled(CommandId.PROMOTE));
    at.select("B");
    assertTrue(at.isEnabled(CommandId.MOVE_UP));
    assertFalse(at.isEnabled(CommandId.MOVE_DOWN));
    HeadlessFx.typeShortcut(KeyCode.A);
    assertEquals(9, all().size());
    // Nothing is above or below all of them, and they are at the first level.
    for (CommandId id : all()) {
      assertEquals(
          !Set.of(CommandId.MOVE_UP, CommandId.MOVE_DOWN, CommandId.PROMOTE).contains(id),
          at.isEnabled(id),
          id.name());
    }
    selectAll("A", "B");
    for (CommandId id : StructureActions.PLACE) {
      assertFalse(at.isEnabled(id), id.name());
      assertEquals(at.messages.text(reason(id)), reasonShown(id));
    }
    HeadlessFx.run(at.list()::requestFocus);
    selectAll("Walk", "Child");
    assertTrue(at.isEnabled(CommandId.MOVE_UP) && at.isEnabled(CommandId.MOVE_DOWN));
    at.select("Walk");
    // The text in the editor would not be the one of the file any more.
    at.edit("Walk");
    for (CommandId id : all()) {
      assertFalse(at.isEnabled(id), id.name());
    }
  }

  private static List<CommandId> all() {
    return Stream.of(StructureActions.FILING, StructureActions.PLACE, StructureActions.REMOVAL)
        .flatMap(List::stream)
        .toList();
  }

  /**
   * The rows still show the files as they were: a second command would be for an entry that is
   * about to be elsewhere, and a key held down would go on moving it after it was released.
   */
  @ParameterizedTest
  @EnumSource(
      value = CommandId.class,
      names = {"MOVE_DOWN", "DELETE_ENTRY", "REFILE", "ARCHIVE"})
  void aSecondCommandWaitsForTheEndOfTheFirst(CommandId id) throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch go = new CountDownLatch(1);
    files.policy =
        _ ->
            (_, _) -> {
              asked.countDown();
              await(go);
              return new WritePolicy.Answer.Allow();
            };
    files.write("a.org_archive", "* Old\n");
    files.write("b.org", "* Plan\n");
    open("* A\n* Walk\n* B\n* C\n* D\n", WORKSPACE_TARGETS);
    at.select("Walk");
    try {
      ask(id);
      assertTrue(asked.await(1, TimeUnit.MINUTES));
      for (CommandId other : all()) {
        assertFalse(at.isEnabled(other), other.name());
        // As a key does that is held down.
        HeadlessFx.run(at.window.commands().get(other)::run);
      }
    } finally {
      go.countDown();
    }
    awaitOver();
    at.awaitFile(
        id == CommandId.MOVE_DOWN ? "* A\n* B\n* Walk\n* C\n* D\n" : "* A\n* B\n* C\n* D\n");
    at.run(CommandId.UNDO);
    at.awaitFile("* A\n* Walk\n* B\n* C\n* D\n");
    HeadlessFx.waitUntil("one step", () -> !at.isEnabled(CommandId.UNDO));
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(1, TimeUnit.MINUTES);
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The inspector hands an entry on only once what was typed in it is written. */
  @Test
  void twoCommandsThatWaitForTheInspectorAreOne() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch go = new CountDownLatch(1);
    files.policy =
        _ ->
            (_, _) -> {
              asked.countDown();
              await(go);
              return new WritePolicy.Answer.Allow();
            };
    open("* A\n* Walk\n* B\n* C\n* D\n");
    at.select("Walk");
    at.run(CommandId.TAGS);
    HeadlessFx.run(() -> ((TextField) at.scene.getFocusOwner()).setText("home"));
    HeadlessFx.type(KeyCode.ENTER);
    try {
      assertTrue(asked.await(1, TimeUnit.MINUTES));
      HeadlessFx.run(at.window.commands().get(CommandId.MOVE_DOWN)::run);
      HeadlessFx.run(at.window.commands().get(CommandId.MOVE_DOWN)::run);
    } finally {
      go.countDown();
    }
    HeadlessFx.waitUntil(
        "moved", () -> files.read(at.file).matches("\\* A\n\\* B\n\\* Walk +:home:\n(.|\n)*"));
    awaitOver();
    at.run(CommandId.UNDO);
    HeadlessFx.waitUntil(
        "undone", () -> files.read(at.file).matches("\\* A\n\\* Walk +:home:\n(.|\n)*"));
  }

  @Test
  void theMenuOfARowHasTheCommandsForThatRow() {
    open(THREE);
    at.select("A");
    openMenu("B");
    awaitSelected("B");
    ContextMenu menu = menu();
    List<String> names = fx(() -> menu.getItems().stream().map(MenuItem::getText).toList());
    assertTrue(names.containsAll(List.of("TODO", "DONE", "Refile…", "Delete Entry…")), "" + names);
    MenuItem down = item(menu, "Move Down");
    assertTrue(fx(down::isDisable));
    HeadlessFx.run(() -> {
      item(menu, "Move Up").fire();
      menu.hide();
    });
    at.awaitFile("* A\n* B\n* Walk\nText.\n** Child\n");
    awaitSelected("B");
  }

  private void openMenu(String title) {
    Node row =
        fx(() ->
            at.scene.getRoot().lookupAll(".entry-row").stream()
                .filter(Node::isVisible)
                .filter(node -> NoteWindow.all(node).anyMatch(part -> hasText(part, title)))
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() -> {
      var place = row.localToScene(20, 5);
      var screen = row.localToScreen(20, 5);
      row.fireEvent(
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              place.getX(),
              place.getY(),
              screen.getX(),
              screen.getY(),
              false,
              new PickResult(row, place.getX(), place.getY())));
    });
  }

  private static boolean hasText(Node node, String text) {
    return node instanceof Text words && words.getText().equals(text)
        || node instanceof Labeled label && text.equals(label.getText());
  }

  private static ContextMenu menu() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .findFirst()
            .orElseThrow());
  }

  private static MenuItem item(ContextMenu menu, String text) {
    return fx(() ->
        menu.getItems().stream()
            .filter(item -> text.equals(item.getText()))
            .findFirst()
            .orElseThrow());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void tagsAreTypedInTheInspector(boolean hidden) {
    open("* A\n");
    at.select("A");
    if (hidden) {
      at.run(CommandId.TOGGLE_INSPECTOR);
      assertFalse(fx(at.workbench.inspector()::isInSight));
    }
    at.run(CommandId.TAGS);
    TextField field = (TextField) fx(() -> at.scene.getFocusOwner());
    assertEquals(at.messages.text("inspector.tags.other"), field.getAccessibleText());
    HeadlessFx.run(() -> field.setText("home"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("tag", () -> files.read(at.file).matches("\\* A +:home:\n"));
  }

  // --- The outline -----------------------------------------------------------

  @Test
  void theOutlineKeepsItsFolding() {
    open("#+STARTUP: overview\n* A\n** A1\n* Walk\n** Child\n*** Deep\n* B\n** B1\n* C\n** C1\n");
    openOutline();
    HeadlessFx.run(() -> {
      var outline = at.workbench.outline().outline();
      outline.reveal(entry("Child"));
      outline.reveal(entry("C1"));
    });
    assertEquals(List.of("A", "Walk", "Child", "B", "C", "C1"), titles(outline()));
    selectInOutline("Walk");

    at.run(CommandId.MOVE_DOWN);
    awaitOutline("Walk", "A", "B", "Walk", "Child", "C", "C1");
    // It goes into an entry that is folded, which opens.
    at.run(CommandId.DEMOTE);
    awaitOutline("Walk", "A", "B", "B1", "Walk", "Child", "C", "C1");
    at.run(CommandId.PROMOTE);
    HeadlessFx.waitUntil("promoted", () -> files.read(at.file).contains("\n* Walk\n"));
    awaitOutline("Walk", "A", "B", "B1", "Walk", "Child", "C", "C1");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    at.press("delete.yes");
    awaitOutline("C", "A", "B", "B1", "C", "C1");
  }

  private void awaitOutline(String selected, String... titles) {
    HeadlessFx.waitUntil(
        "outline",
        () -> titles(outline()).equals(List.of(titles)) && selected().equals(List.of(selected)));
    awaitSelected(selected);
  }

  /** The lists of the agenda leave out what has the tag; the outline does not. */
  @Test
  void theArchiveTagIsAddedAndRemoved() {
    String before = text("archive-tag-add/input.org");
    open(before);
    openOutline();
    HeadlessFx.run(() -> at.workbench.outline().outline().unfoldAll());
    selectInOutline("Walk");
    at.run(CommandId.TOGGLE_ARCHIVE_TAG);
    at.awaitFile(text("archive-tag-add/expected.org"));
    awaitSelected("Walk");
    at.run(CommandId.UNDO);
    at.awaitFile(before);
  }

  @Test
  void theOrderOfTheEntriesBelowIsAddedAndRemoved() {
    String before = text("ordered-add/input.org");
    open(before);
    openOutline();
    selectInOutline("Walk");
    at.run(CommandId.TOGGLE_ORDERED);
    at.awaitFile(text("ordered-add/expected.org"));
    awaitSelected("Walk");
    at.run(CommandId.TOGGLE_ORDERED);
    at.awaitFile(before);
  }

  private EntryInfo entry(String title) {
    return at
        .session
        .stateProperty()
        .get()
        .content()
        .outline(at.file)
        .orElseThrow()
        .entries()
        .stream()
        .filter(entry -> entry.title().equals(title))
        .findFirst()
        .orElseThrow();
  }

  // --- The sheet of the headings ---------------------------------------------

  @Test
  void theHeadingsAreThoseOfThePreferences() {
    files.write("work/plan.org", "* Été\n** Jours\n*** Trop bas\n* \n");
    files.write("odd.org", "#+STARTUP: odd\n* One\n*** Two\n***** Three\n");
    files.write("a.org_archive", "* Archived\n");
    open("* A\n** Walk\n*** Child\n** Other\n* B\n", WORKSPACE_TARGETS);
    at.select("Walk");
    at.run(CommandId.REFILE);
    RefileSheet sheet = awaitSheet(RefileSheet.class);
    // Neither the entry nor what it contains, nor an archive.
    assertEquals(
        List.of(
            "a.org › A",
            "a.org › A › Other",
            "a.org › B",
            "odd.org › One",
            "odd.org › One › Two",
            TestWorkspace.shown("work/plan.org › Été"),
            TestWorkspace.shown("work/plan.org › Été › Jours")),
        fx(sheet::shown));
    HeadlessFx.run(() -> sheet.field().setText("ETE plan"));
    assertEquals(
        List.of(
            TestWorkspace.shown("work/plan.org › Été"),
            TestWorkspace.shown("work/plan.org › Été › Jours")),
        fx(sheet::shown));
    HeadlessFx.type(KeyCode.DOWN, KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "moved",
        () ->
            files
                .read(files.root().resolve("work/plan.org"))
                .equals("* Été\n** Jours\n*** Trop bas\n*** Walk\n**** Child\n* \n"));
    awaitOver();

    // The last one comes first.
    at.select("Other");
    at.run(CommandId.REFILE);
    RefileSheet again = awaitSheet(RefileSheet.class);
    assertEquals(TestWorkspace.shown("work/plan.org › Été › Jours"), fx(again::shown).getFirst());
    assertEquals(6, fx(again::shown).size());
    HeadlessFx.run(() -> again.field().setText("nowhere"));
    assertEquals(List.of(), fx(again::shown));
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(fx(() -> at.window.sheets().openProperty().get()));
    String before = files.read(at.file);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(before);
    assertEquals(List.of("Other"), selected());
  }

  @Test
  void aSingleHeadingHasNowhereToGo() {
    open("* A\n** Child\n");
    at.select("A");
    at.run(CommandId.REFILE);
    awaitSheet(RefileSheet.class);
    assertTrue(at.says("There is no heading to move to."));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
  }

  /** The file that the entry goes to says so. */
  @Test
  void theOtherFileMayWantANote() {
    Path target = files.write("target.org", "#+STARTUP: lognoterefile\n* Plan\n");
    String before = "* Walk\nText.\n* B\n";
    open(before, WORKSPACE_TARGETS);
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("plan");
    awaitSheet(NoteSheet.class);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(before);

    at.run(CommandId.REFILE);
    refileTo("plan");
    NoteSheet sheet = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> sheet.text().setText("Why not."));
    at.press("note.save");
    at.awaitFile("* B\n");
    assertTrue(files.read(target).contains("Why not."));
  }

  @Test
  void whatTheFileRecordsIsRecorded() {
    Path target = files.write("target.org", text("refile-file-log-startup/files/target.org"));
    open(text("refile-file-log-startup/input.org"), WORKSPACE_TARGETS);
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("plan");
    awaitFile(target, text("refile-file-log-startup/expected/target.org"));
    at.awaitFile(text("refile-file-log-startup/expected.org"));
  }

  @Test
  void thePreferencesSayWhatIsRecorded() {
    open(text("refile-log-time/input.org"), "log.refile = \"time\"\n");
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("plan");
    at.awaitFile(text("refile-log-time/expected.org"));
  }

  @Test
  void thePreferencesMayWantANote() {
    String before = "* Walk\n* Plan\n";
    open(before, "log.refile = \"note\"\n");
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("plan");
    awaitSheet(NoteSheet.class);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(before);
  }

  @Test
  void thePreferencesSayHowManyOfTheLastHeadingsComeFirst() {
    open("* A\n* B\n* C\n* Walk\n* Run\n* Swim\n* Fly\n", "refile.recent_count = 1\n");
    for (String[] move : new String[][] {{"Walk", "b"}, {"Run", "c"}}) {
      at.select(move[0]);
      at.run(CommandId.REFILE);
      refileTo("a.org " + move[1]);
      awaitOver();
      HeadlessFx.waitUntil("moved", () -> files.read(at.file).contains("** " + move[0]));
    }
    at.select("Swim");
    at.run(CommandId.REFILE);
    RefileSheet sheet = awaitSheet(RefileSheet.class);
    assertEquals(List.of("a.org › C", "a.org › A", "a.org › B", "a.org › Fly"), fx(sheet::shown));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
  }

  private static final String REMEMBER = "refile.recent_count = 2\nrefile.remember_recent = true\n";

  private void refile(String title, String to) {
    at.select(title);
    at.run(CommandId.REFILE);
    refileTo("a.org " + to);
    awaitOver();
    HeadlessFx.waitUntil("moved", () -> files.read(at.file).contains("** " + title));
  }

  private List<List<String>> kept() {
    return fx(() -> at.window.state().refiled().stream().map(CapturePlace::titles).toList());
  }

  private List<String> offered() {
    at.select("Fly");
    at.run(CommandId.REFILE);
    List<String> shown = fx(awaitSheet(RefileSheet.class)::shown);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    return shown;
  }

  /** The state of the window has them, and never more than the list shows first. */
  @Test
  void theLastHeadingsComeFirstAfterARestartIfThePreferencesWantIt() {
    open("* Alder\n* Birch\n* Cedar\n* Walk\n* Run\n* Swim\n* Fly\n", REMEMBER);
    refile("Walk", "cedar");
    refile("Run", "birch");
    refile("Swim", "alder");
    assertEquals(List.of(List.of("Alder"), List.of("Birch")), kept());
    WindowState state = fx(() -> at.window.state());

    restart(state);
    assertEquals(List.of("a.org › Alder", "a.org › Birch", "a.org › Cedar"), offered());

    // One that is gone gives its place up without a word.
    at.close();
    files.edit(at.file, "* Alder\n", "* Other\n");
    restart(state);
    assertEquals(List.of("a.org › Birch", "a.org › Other", "a.org › Cedar"), offered());
    assertEquals(List.of(List.of("Birch")), kept());

    // The file of the preferences changes: what was kept is not kept any longer.
    files.preferences(
        files.read(files.preferencesFile()).replace("refile.remember_recent = true", ""));
    at.session.refresh();
    HeadlessFx.waitUntil("forgotten", () -> kept().isEmpty());
  }

  private void restart(WindowState state) {
    at.close();
    at = new NoteWindow(files, at.file, Messages.load(Language.ENGLISH), state);
  }

  @Test
  void theStateKeepsNoHeadingUnlessThePreferencesWantIt() {
    open("* Alder\n* Birch\n* Walk\n* Fly\n");
    refile("Walk", "birch");
    assertEquals(List.of(), kept());
    assertEquals(List.of("a.org › Birch", "a.org › Alder"), offered());
  }

  // --- To the first place ----------------------------------------------------

  private static final String FIRST = "refile.position = \"first-child\"\n";

  /** They keep their order, and their text is that of the commands of Emacs in a row. */
  @ParameterizedTest
  @CsvSource({
    "refile-two-last, Walk Run",
    "refile-two-first, Walk Run",
    "refile-three-last, Walk Run Swim",
    "refile-three-first, Walk Run Swim"
  })
  void severalEntriesAreRefiledInTheirFile(String name, String titles) {
    open(text(name + "/input.org"), name.endsWith("first") ? FIRST : "");
    selectAll(titles.split(" "));
    at.run(CommandId.REFILE);
    refileTo("plan");
    at.awaitFile(text(name + "/expected.org"));
    awaitOver();
  }

  @ParameterizedTest
  @ValueSource(strings = {"last", "first"})
  void severalEntriesAreRefiledToAnotherFile(String place) {
    String name = "refile-file-three-" + place;
    Path target = files.write("target.org", text(name + "/files/target.org"));
    open(text(name + "/input.org"), WORKSPACE_TARGETS + (place.equals("first") ? POSITION : ""));
    selectAll("Walk", "Run", "Swim");
    at.run(CommandId.REFILE);
    refileTo("target plan");
    awaitFile(target, text(name + "/expected/target.org"));
    at.awaitFile(text(name + "/expected.org"));
    awaitOver();
  }

  private static final String POSITION = "position = \"first-child\"\n";

  /** What came from another file moves those of the file that are below. */
  @Test
  void entriesOfTwoFilesGoFirstTogether() {
    Path b = files.write("b.org", "* C\n** Child\n* D\n* E\n");
    open("* A\n* Plan\nText.\n** One\n* B\n* F\n", WORKSPACE_TARGETS + POSITION);
    selectAll("A", "One", "B", "C", "D");
    at.run(CommandId.REFILE);
    refileTo("plan");
    at.awaitFile("* Plan\nText.\n** A\n** One\n** B\n** C\n*** Child\n** D\n* F\n");
    awaitFile(b, "* E\n");
    awaitOver();
  }

  @Test
  void severalEntriesGoFirstInTheirFile() {
    String name = "refile-three-top-level-first";
    open(text(name + "/input.org"), FIRST);
    selectAll("Walk", "Run", "Swim");
    at.run(CommandId.REFILE_TO_FILE);
    FolderSheet sheet = awaitSheet(FolderSheet.class);
    HeadlessFx.run(() -> sheet.field().setText("a.org"));
    HeadlessFx.type(KeyCode.ENTER);
    at.awaitFile(text(name + "/expected.org"));
    awaitOver();
  }

  // --- Several entries -------------------------------------------------------

  private static String reason(CommandId id) {
    return "palette.reason." + id.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  private String reasonShown(CommandId id) {
    return fx(() -> at.window.commands().get(id).disabledReason().orElseThrow());
  }

  /** Selects rows of the list by their titles, wherever they are. */
  private void selectAll(String... titles) {
    HeadlessFx.run(() ->
        assertTrue(
            at.list()
                .select(
                    at.list().listProperty().get().items().stream()
                        .filter(EntryRow.class::isInstance)
                        .map(EntryRow.class::cast)
                        .filter(row -> List.of(titles).contains(row.plainTitle()))
                        .map(EntryRow::entry)
                        .toList())));
    assertEquals(Set.of(titles), Set.copyOf(selected()));
  }

  private void awaitAllSelected(String... titles) {
    HeadlessFx.waitUntil("selected", () -> Set.copyOf(selected()).equals(Set.of(titles)));
  }

  @Test
  void severalEntriesOfSeveralFilesAreDeletedInOneStep() {
    String other = "* C\n** C1\n*** C2\n* D\n";
    Path b = files.write("b.org", other);
    open(THREE);
    // The child goes with its parent, and is not counted twice.
    selectAll("Walk", "Child", "C");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    assertTrue(at.says("Delete these 2 entries?"));
    assertTrue(at.says("Walk\nC"));
    assertTrue(at.says("3 entries under them are deleted too. Undo brings everything back."));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(THREE);
    awaitAllSelected("Walk", "Child", "C");

    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    at.press("delete.yes");
    at.awaitFile("* A\n* B\n");
    awaitFile(b, "* D\n");
    awaitSelected("D");
    awaitOver();
    at.run(CommandId.UNDO);
    at.awaitFile(THREE);
    awaitFile(b, other);
    HeadlessFx.waitUntil("one step", () -> !at.isEnabled(CommandId.UNDO));
  }

  @Test
  void neighboursMoveTogether() {
    String before = "* A\n* Walk\n** Child\n* B\n* C\n** C1\n* D\n";
    open(before);
    openOutline();
    HeadlessFx.run(() -> {
      var outline = at.workbench.outline().outline();
      outline.unfoldAll();
      assertTrue(outline.reveal(List.of(entry("Walk"), entry("B"))));
    });
    at.run(CommandId.MOVE_DOWN);
    at.awaitFile("* A\n* C\n** C1\n* Walk\n** Child\n* B\n* D\n");
    awaitInOrder("Walk", "B");
    at.run(CommandId.DEMOTE);
    at.awaitFile("* A\n* C\n** C1\n** Walk\n*** Child\n** B\n* D\n");
    awaitInOrder("Walk", "B");
    at.run(CommandId.MOVE_UP);
    at.awaitFile("* A\n* C\n** Walk\n*** Child\n** B\n** C1\n* D\n");
    awaitInOrder("Walk", "B");
    // What follows goes under the last one, as for Emacs.
    at.run(CommandId.PROMOTE);
    at.awaitFile("* A\n* C\n* Walk\n** Child\n* B\n** C1\n* D\n");
    awaitInOrder("Walk", "B");
    at.run(CommandId.TOGGLE_ARCHIVE_TAG);
    HeadlessFx.waitUntil("tags", () -> files.read(at.file).split(":ARCHIVE:", -1).length == 3);
    awaitInOrder("Walk", "B");
    for (int i = 0; i < 5; i++) {
      awaitOver();
      at.run(CommandId.UNDO);
    }
    at.awaitFile(before);
    HeadlessFx.waitUntil("five steps", () -> !at.isEnabled(CommandId.UNDO));
  }

  private void awaitInOrder(String... titles) {
    awaitOver();
    HeadlessFx.waitUntil(
        "selected",
        () ->
            selected().equals(List.of(titles))
                && fx(() ->
                    at.workbench
                        .selectedEntriesProperty()
                        .get()
                        .getFirst()
                        .file()
                        .document()
                        .text()
                        .equals(files.read(at.file))));
  }

  @Test
  void severalEntriesGoUnderOneHeadingWithOneNote() {
    Path b = files.write("b.org", "#+STARTUP: lognoterefile\n* Plan\n* C\n");
    open(THREE, WORKSPACE_TARGETS);
    selectAll("A", "Walk", "C");
    at.run(CommandId.REFILE);
    RefileSheet sheet = awaitSheet(RefileSheet.class);
    assertEquals(List.of("a.org › B", "b.org › Plan"), fx(sheet::shown));
    assertTrue(at.says("A\nWalk\nC"));
    refileTo("plan");
    NoteSheet note = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> note.text().setText("Why not."));
    at.press("note.save");
    at.awaitFile("* B\n");
    HeadlessFx.waitUntil("moved", () -> files.read(b).split("Why not\\.", -1).length == 4);
    assertEquals(
        List.of("* Plan", "** A", "** Walk", "*** Child", "** C"),
        files.read(b).lines().filter(line -> line.startsWith("*")).toList());
    awaitSelected("Plan");
    awaitOver();
    at.run(CommandId.UNDO);
    at.awaitFile(THREE);
    awaitFile(b, "#+STARTUP: lognoterefile\n* Plan\n* C\n");
    HeadlessFx.waitUntil("one step", () -> !at.isEnabled(CommandId.UNDO));
  }

  @Test
  void severalEntriesAreArchivedAfterOneQuestion() {
    Path b = files.write("b.org", "* C\n* D\n");
    files.write("b.org_archive", "* Old\n");
    open(THREE);
    selectAll("A", "Walk", "C");
    at.run(CommandId.ARCHIVE);
    awaitSheet(ConfirmSheet.class);
    assertTrue(at.says("Archive these 3 entries?"));
    assertTrue(at.says("New files are created: a.org_archive. Undo cannot take this back"));
    at.press("archive.new.yes");
    at.awaitFile("* B\n");
    awaitFile(b, "* D\n");
    String archive = files.read(files.root().resolve("a.org_archive"));
    assertTrue(archive.indexOf("* A\n") < archive.indexOf("* Walk\n"));
    assertEquals(1, archive.split("Archived entries from file", -1).length - 1);
    assertTrue(files.read(files.root().resolve("b.org_archive")).contains("* C\n"));
    awaitSelected("D");
  }

  /** What stops one of them stops all of them, and is said for each file. */
  @Test
  void aRefusalOfOneIsARefusalOfAll() {
    files.policy =
        _ ->
            (path, _) ->
                new WritePolicy.Answer.Refuse(
                    new WritePolicy.Reason("emacs.locked", "/x/.#" + path.getFileName()));
    Path b = files.write("b.org", "* C\n* D\n");
    open(THREE);
    selectAll("Walk", "C");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    at.press("delete.yes");
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals("Nothing was changed", banner.title());
    assertEquals(
        "a.org: Emacs has unsaved changes to this file: /x/.#a.org\n"
            + "b.org: Emacs has unsaved changes to this file: /x/.#b.org",
        banner.text());
    awaitOver();
    at.assertFile(THREE);
    assertEquals("* C\n* D\n", files.read(b));
    awaitAllSelected("Walk", "C");

    HeadlessFx.run(banner.actions().getFirst().run());
    at.awaitFile("* A\n* B\n");
    awaitFile(b, "* D\n");
    awaitSelected("D");
  }

  /** Whichever half of the move would be made with other settings, no file is touched. */
  @ParameterizedTest
  @ValueSource(strings = {"* A\n#+TODO: X | Y\n* B\n* C\n", "* A\n* B\n#+TODO: X | Y\n* C\n"})
  void entriesThatChangeTheSettingsAreNotMovedTogether(String text) {
    Path b = files.write("b.org", "* Plan\n");
    open(text, WORKSPACE_TARGETS);
    selectAll("A", "B");
    at.run(CommandId.REFILE);
    refileTo("b.org plan");
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertTrue(banner.text().contains(at.messages.text("operation.entries-change-settings")));
    awaitOver();
    at.assertFile(text);
    assertEquals("* Plan\n", files.read(b));
    awaitAllSelected("A", "B");
    assertFalse(at.isEnabled(CommandId.UNDO));
  }

  @Test
  void whatIsStoppedOnTheWaySaysWhatWasDone() {
    refuseOnce("b.org", "* A\n* B\n", "a.org");
    Path b = files.write("b.org", "* C\n* D\n");
    open(THREE);
    selectAll("Walk", "C");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    at.press("delete.yes");
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("1 of 2 entries were changed", banner.title());
    assertEquals(
        "Done: a.org. Not done, or not entirely: b.org.\n"
            + "Undo takes back what was done. Why: Emacs has unsaved changes to this file:"
            + " /x/.#b.org",
        banner.text());
    at.awaitFile("* A\n* B\n");
    assertEquals("* C\n* D\n", files.read(b));
    assertIncident("delete-subtree");
    awaitSelected("C");
    awaitOver();
    at.run(CommandId.UNDO);
    at.awaitFile(THREE);
  }

  /** What was stopped is never pushed out, and two files of one name are told apart. */
  @Test
  void whatIsStoppedOnTheWayStaysAndNamesTheFolders() {
    Path other = files.write("other/a.org", "* C\n* D\n");
    Path own = files.root().resolve("a.org");
    files.policy =
        _ ->
            (path, _) ->
                path.equals(other) && files.read(own).equals("* A\n* B\n")
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#a.org"))
                    : new WritePolicy.Answer.Allow();
    open(
        THREE,
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + ", "
            + TestWorkspace.quoted(other.getParent())
            + "]\n");
    selectAll("Walk", "C");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    at.press("delete.yes");
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    String folder = files.root().getFileName().toString();
    assertTrue(
        banner
            .text()
            .startsWith(
                TestWorkspace.shown(
                    "Done: " + folder + "/a.org. Not done, or not entirely: other/a.org.\n")),
        banner.text());
    assertEquals("“Walk and 1 other”: deletion of an entry", banner.about());
    HeadlessFx.run(() -> {
      for (String title : List.of("one", "two", "three")) {
        at.window
            .banners()
            .show(
                new Banner(
                    Banner.Tone.WARNING,
                    new Banner.Subject(Banner.Subject.Kind.WRITE, Optional.empty(), title),
                    title,
                    "",
                    List.of()));
      }
    });
    assertTrue(at.banners().contains(banner));
  }

  /** One of the incidents of the diagnostics, in codes only. */
  private void assertIncident(String operation) {
    List<Incident> incidents = at.session.writer().incidents();
    assertEquals(1, incidents.size());
    assertEquals(operation, incidents.getFirst().operation().toString());
    assertEquals("ByPolicy emacs.locked", incidents.getFirst().code().toString());
  }

  private static List<String> pages(ChangeSheet sheet) {
    return fx(() -> sheet.pages().stream().map(page -> page.about().split(":")[0]).toList());
  }

  @Test
  void aDryRunShowsEveryFileInOneSheet() {
    Path b = files.write("b.org", "* Plan\n* C\n");
    Path c = files.write("c.org", "* D\n* E\n");
    open(THREE, DRY_RUN + WORKSPACE_TARGETS);
    selectAll("Walk", "C", "D");
    at.run(CommandId.REFILE);
    refileTo("b.org plan");
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    HeadlessFx.waitUntil("pages", () -> sheet.pages().size() == 5);
    assertEquals(List.of("b.org", "a.org", "b.org", "c.org", "b.org"), pages(sheet));
    assertTrue(at.says("Change 1 of 5"));
    assertEquals(List.of(), at.banners());
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(THREE);
    assertEquals("* Plan\n* C\n", files.read(b));
    assertEquals("* D\n* E\n", files.read(c));
    awaitAllSelected("Walk", "C", "D");
    assertFalse(at.isEnabled(CommandId.UNDO));
  }

  private List<String> lastChange() {
    at.run(CommandId.SHOW_LAST_CHANGE);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    assertTrue(fx(() -> sheet.pages().stream().allMatch(page -> page.diff().isPresent())));
    List<String> pages = pages(sheet);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> !at.window.sheets().openProperty().get());
    return pages;
  }

  @Test
  void theLastChangeIsEveryWriteOfACommand() {
    Path b = files.write("b.org", "* Plan\n* C\n");
    open(THREE, WORKSPACE_TARGETS);
    at.select("Walk");
    ask(CommandId.REFILE);
    at.awaitFile("* A\n* B\n");
    awaitSelected("B");
    awaitOver();
    assertEquals(List.of("b.org", "a.org"), lastChange());

    selectAll("A", "C");
    ask(CommandId.DELETE_ENTRY);
    at.awaitFile("* B\n");
    HeadlessFx.waitUntil("written", () -> !files.read(b).contains("\n* C\n"));
    awaitOver();
    List<String> made = lastChange();
    assertEquals(Set.of("a.org", "b.org"), Set.copyOf(made));
    at.run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(b).contains("\n* C\n"));
    at.awaitFile("* A\n* B\n");
    HeadlessFx.waitUntil("redo", () -> at.isEnabled(CommandId.REDO));
    assertEquals(made.reversed(), lastChange());
  }

  /** The text of a note is the only thing that exists nowhere else. */
  @Test
  void aNoteOutlivesARefusal() {
    AtomicBoolean locked = new AtomicBoolean(true);
    lock("a.org", locked);
    Path b = files.write("b.org", "#+STARTUP: lognoterefile\n* Plan\n");
    open(THREE, WORKSPACE_TARGETS);
    at.select("Walk");
    ask(CommandId.REFILE);
    NoteSheet first = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> first.text().setText("Why not."));
    at.press("note.save");
    HeadlessFx.waitUntil(
        "again", () -> node(NoteSheet.class).filter(sheet -> sheet != first).isPresent());
    NoteSheet second = node(NoteSheet.class).orElseThrow();
    assertEquals("Why not.", fx(() -> second.text().getText()));
    assertEquals(List.of(), at.banners());
    at.assertFile(THREE);
    at.press("write.anyway");
    at.awaitFile("* A\n* B\n");
    assertTrue(files.read(b).contains("Why not."));
    awaitSelected("B");
  }

  // --- The preferences of the samples ----------------------------------------

  /**
   * One that writes the files of the owner and one of a workspace that has nothing in common with
   * it. The other tests set the preference that they are about, or compare with cases of Emacs
   * without configuration.
   */
  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org",
    "/second-sample/preferences.toml, ~/toolshed",
  })
  void theCommandsFollowThePreferences(String resource, String folder) throws IOException {
    String sample =
        Files.readString(Path.of("..", "fixtures" + resource))
            .replace("\"" + folder + "\"", TestWorkspace.quoted(files.root()));
    String input = "* A\n\n* Walk\nText.\n** Child\n\n* B\n** B1\n";
    String heading = "* Plan\n** One\n";
    String old = "* Old\n";
    Path target = files.write("b.org", heading);
    Path archive = files.write("a.org_archive", old);
    open(input, sample);
    Preferences preferences = fx(() -> at.session.stateProperty().get().preferences());
    assertFalse(preferences.refile().targets().isEmpty());
    // The sample has a list of its own, which may be the one in sight at first.
    HeadlessFx.waitUntil("list", () -> titles(at.list()).contains("Walk"));
    PlannedText planned = new PlannedText(preferences);
    MovedSubtree walk = MovedSubtree.of(planned.file(at.file, input), 1);

    check(CommandId.MOVE_DOWN, planned.after(new MoveSubtree(1), at.file, input, 1), input);
    check(CommandId.MOVE_UP, planned.after(new MoveSubtree(-1), at.file, input, 1), input);
    check(CommandId.DEMOTE, planned.after(new Demote(true), at.file, input, 1), input);
    check(
        CommandId.TOGGLE_ARCHIVE_TAG,
        planned.after(new ToggleArchiveTag(), at.file, input, 1),
        input);
    String without = planned.after(new DeleteSubtree(), at.file, input, 1);
    check(CommandId.DELETE_ENTRY, without, input);

    at.select("Walk");
    ask(CommandId.REFILE);
    awaitWritten(
        target,
        planned.after(
            new RefileAdd(walk, true, RefilePlace.LAST, LogMode.NONE, new NoteInput.Unasked()),
            target,
            heading,
            0));
    awaitWritten(at.file, planned.after(new RefileRemove(walk), at.file, input, 1));
    awaitOver();
    at.run(CommandId.UNDO);
    at.awaitFile(input);
    awaitFile(target, heading);
    awaitListed(input);

    at.select("Walk");
    at.run(CommandId.ARCHIVE);
    var twoFiles =
        (Archiving.InTwoFiles) Archiving.of(planned.file(at.file, input), 1, at.session.home());
    awaitWritten(at.file, planned.after(twoFiles.remove(), at.file, input, 1));
    awaitWritten(archive, planned.after(twoFiles.add(true), archive, old, -1));
  }

  /** Runs a command on the entry, compares the bytes and undoes it. */
  private void check(CommandId id, String expected, String before) {
    at.select("Walk");
    ask(id);
    awaitWritten(at.file, expected);
    awaitOver();
    at.run(CommandId.UNDO);
    at.awaitFile(before);
    awaitListed(before);
  }

  /**
   * Waits for a text apart from the identifiers: with {@code ids.ensure = "file"} they come in a
   * second write, which on a fast disk is over before anyone sees the file between the two.
   */
  private void awaitWritten(Path file, String expected) {
    HeadlessFx.waitUntil(
        "file but for the identifiers",
        () ->
            files
                .read(file)
                .replaceAll("(?m)^:ID: .*\n", "")
                .replace(":PROPERTIES:\n:END:\n", "")
                .equals(expected));
  }

  /** Waits until the rows are those of a text of the file: others may be of entries gone since. */
  private void awaitListed(String text) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            titles(at.list()).contains("Walk")
                && at.list().listProperty().get().items().stream()
                    .filter(EntryRow.class::isInstance)
                    .map(item -> ((EntryRow) item).entry().file())
                    .filter(file -> file.path().equals(at.file))
                    .allMatch(file -> file.document().text().equals(text)));
  }

  /** What an operation writes, without the window. */
  record PlannedText(Preferences preferences) {
    OrgFile file(Path path, String text) {
      return new SettingsReader(preferences).read(path, SourceText.of(text));
    }

    String after(Operation operation, Path path, String text, int entry) {
      OrgFile file = file(path, text);
      var outcome =
          operation.plan(
              new Situation(
                  file,
                  entry < 0 ? OptionalInt.empty() : OptionalInt.of(entry),
                  preferences,
                  LocalDateTime.of(2024, 2, 29, 14, 5)));
      return ((orgami.engine.operations.Outcome.Planned) outcome)
          .plan()
          .apply(file.document().source())
          .text()
          .text();
    }
  }

  // --- What is not done ------------------------------------------------------

  /** The entry goes away as if nobody had refused. */
  @ParameterizedTest
  @EnumSource(
      value = CommandId.class,
      names = {"DELETE_ENTRY", "REFILE", "ARCHIVE"})
  void theSelectionMovesOnOnceTheUserHasDecidedOtherwise(CommandId id) {
    lock("a.org", new AtomicBoolean(true));
    files.write("a.org_archive", "* Old\n");
    files.write("b.org", "* Plan\n");
    open("* A\n* Walk\n** Child\n* B\n", WORKSPACE_TARGETS);
    at.select("Walk");
    ask(id);
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    awaitOver();
    HeadlessFx.run(banner.actions().getFirst().run());
    at.awaitFile("* A\n* B\n");
    awaitSelected("B");
  }

  /** The reference of an entry covers its own text only; the change looks at the rest. */
  @Test
  void whatWasWrittenUnderAnEntryIsNotDeletedWithIt() {
    open(THREE);
    at.select("Walk");
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    // The session is not told.
    files.edit(at.file, "** Child\n", "** Child\n** Written by Emacs\n");
    String now = files.read(at.file);
    at.press("delete.yes");
    assertEquals(
        at.messages.text("operation.entry-content-changed"),
        awaitBanner(Banner.Tone.REFUSAL).text());
    awaitOver();
    at.assertFile(now);
  }

  /** The disk gives no such failure on request: these are the words for the store's answer. */
  @ParameterizedTest
  @EnumSource
  void aCopyThatIsNotCertainIsSaid(Language language) {
    Messages messages = Messages.load(language);
    Path from = Path.of("/x/a.org").toAbsolutePath();
    Path to = Path.of("/x/b.org").toAbsolutePath();
    WriteResult uncertain =
        new WriteResult.ReplacedNotConfirmed(
            WriteResult.Step.FLUSH,
            "/x/b.org",
            WriteResult.Holds.UNKNOWN,
            Optional.empty(),
            new UndoToken(new UUID(0, 1), to));
    PartsOutcome.PartlyMade partly =
        new PartsOutcome.PartlyMade(
            List.of(),
            0,
            1,
            List.of(from),
            false,
            new PairOutcome.HalfMade(
                java.util.UUID.randomUUID(),
                new Outcome.Finished("refile-add", to, uncertain, Optional.empty()),
                Optional.empty()));
    assertEquals(
        messages.text("move.half.uncertain.title"), StructureActions.partlyTitle(messages, partly));
    String reason = new WriteBanners(messages, Path::toString, (_, _) -> {}).reason(partly.cause());
    assertEquals(
        messages.text("write.unconfirmed.step.flush", "/x/b.org")
            + " "
            + messages.text("write.unconfirmed.holds.unknown"),
        reason);
    // Nothing is said of an undo, which may have nothing to take back.
    assertEquals(
        messages.text("move.half.uncertain", "b.org", "a.org", reason),
        StructureActions.partlyText(
            messages, file -> file.getFileName().toString(), partly, reason));
  }

  @ParameterizedTest
  @EnumSource(
      value = CommandId.class,
      names = {"MOVE_UP", "DEMOTE", "TOGGLE_ARCHIVE_TAG", "ARCHIVE", "DELETE_ENTRY", "REFILE"})
  void aDryRunWritesNothing(CommandId id) {
    Path archive = files.write("a.org_archive", "* Old\n");
    Path other = files.write("b.org", "* Plan\n");
    open(THREE, DRY_RUN + WORKSPACE_TARGETS);
    at.select("Walk");
    ask(id);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    assertTrue(at.says(at.messages.text("write.dry-run.title")));
    // The two files of a pair are two pages, in the order in which they would be written.
    assertEquals(
        switch (id) {
          case REFILE -> List.of("b.org", "a.org");
          case ARCHIVE -> List.of("a.org_archive", "a.org");
          default -> List.of("a.org");
        },
        pages(sheet));
    assertEquals(List.of(), at.banners());
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.assertFile(THREE);
    assertEquals("* Old\n", files.read(archive));
    assertEquals("* Plan\n", files.read(other));
    assertEquals(List.of("Walk"), selected());
    assertFalse(at.isEnabled(CommandId.UNDO));
  }

  /** Runs a command and answers what it asks. */
  private void ask(CommandId id) {
    at.run(id);
    if (id == CommandId.DELETE_ENTRY) {
      awaitSheet(ConfirmSheet.class);
      at.press("delete.yes");
    } else if (id == CommandId.REFILE) {
      refileTo("b.org plan");
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = CommandId.class,
      names = {"MOVE_UP", "DEMOTE", "TOGGLE_ARCHIVE_TAG", "ARCHIVE", "DELETE_ENTRY", "REFILE"})
  void aRefusalIsSaidAndNothingIsWritten(CommandId id) {
    AtomicBoolean locked = new AtomicBoolean(true);
    lock("a.org", locked);
    Path archive = files.write("a.org_archive", "* Old\n");
    Path other = files.write("b.org", "* Plan\n");
    open(THREE, WORKSPACE_TARGETS);
    at.select("Walk");
    ask(id);
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    assertEquals("Emacs has unsaved changes to this file: /x/.#a.org", banner.text());
    awaitOver();
    at.assertFile(THREE);
    assertEquals("* Old\n", files.read(archive));
    assertEquals("* Plan\n", files.read(other));
    assertEquals(List.of("Walk"), selected());

    // The user may decide otherwise, for both files of a pair.
    HeadlessFx.run(banner.actions().getFirst().run());
    HeadlessFx.waitUntil("written", () -> !files.read(at.file).equals(THREE));
    if (id == CommandId.REFILE) {
      awaitFile(other, "* Plan\n** Walk\nText.\n*** Child\n");
    }
  }

  /** The banner may stay while the user goes on with something else. */
  @Test
  void anOverriddenRefusalLeavesAnotherSelectionAlone() {
    lock("a.org", new AtomicBoolean(true));
    files.write("b.org", "* Plan\n");
    open("* A\n* Walk\n* B\n* C\n", WORKSPACE_TARGETS);
    at.select("Walk");
    ask(CommandId.REFILE);
    Banner banner = awaitBanner(Banner.Tone.REFUSAL);
    awaitOver();
    at.select("A");
    HeadlessFx.run(banner.actions().getFirst().run());
    at.awaitFile("* A\n* B\n* C\n");
    HeadlessFx.waitUntil(
        "list", () -> titles(at.list()).indexOf("Walk") > titles(at.list()).indexOf("C"));
    awaitSelected("A");
  }

  @Test
  void anEntryOfAFileThatCannotBeWrittenStays() {
    String text = "* A\n* Walk\n* B\n";
    Path locked = files.write("c.org", "* Fixed\n** One\n* Next\n");
    assertTrue(locked.toFile().setWritable(false));
    try {
      open(text);
      at.select("Fixed");
      assertFalse(at.isEnabled(CommandId.TAGS));
      at.run(CommandId.DEMOTE);
      awaitBanner(Banner.Tone.REFUSAL);
      at.run(CommandId.REFILE);
      awaitSheet(RefileSheet.class);
      // Its headings cannot take anything either.
      assertTrue(at.says("There is no heading to move to."));
      HeadlessFx.type(KeyCode.ESCAPE);
      awaitOver();
      assertEquals("* Fixed\n** One\n* Next\n", files.read(locked));
    } finally {
      assertTrue(locked.toFile().setWritable(true));
    }
  }

  /** What another program wrote since is neither lost nor copied by halves. */
  @Test
  void anEntryThatChangedOnDiskIsNotFound() {
    Path other = files.write("b.org", "* Plan\n");
    open(THREE, WORKSPACE_TARGETS);
    at.select("Walk");
    at.run(CommandId.REFILE);
    RefileSheet sheet = awaitSheet(RefileSheet.class);
    files.edit(at.file, "** Child\n", "** Child\nWritten by Emacs.\n");
    String now = files.read(at.file);
    HeadlessFx.run(() -> sheet.field().setText("b.org plan"));
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals(
        at.messages.text("operation.entry-changed-since-copy"),
        awaitBanner(Banner.Tone.REFUSAL).text());
    awaitOver();
    at.assertFile(now);
    assertEquals("* Plan\n", files.read(other));
    assertEquals(List.of("Walk"), selected());
  }

  /** The number of entries that go away is the one that the user has read. */
  @Test
  void theQuestionIsAskedAgainIfTheEntryChangedMeanwhile() {
    open(THREE);
    at.select("Walk");
    at.run(CommandId.DELETE_ENTRY);
    ConfirmSheet first = awaitSheet(ConfirmSheet.class);
    files.edit(at.file, "** Child\n", "** Child\n** Another\n");
    files.refresh(at.session, at.file);
    at.press("delete.yes");
    HeadlessFx.waitUntil(
        "another question",
        () -> node(ConfirmSheet.class).filter(sheet -> sheet != first).isPresent());
    assertTrue(at.says("2 entries under it are deleted too."));
    at.assertFile("* A\n* Walk\nText.\n** Child\n** Another\n* B\n");
    at.press("delete.yes");
    at.awaitFile("* A\n* B\n");
  }

  @Test
  void anEntryWhoseClockRunsIsNotArchived() {
    String text = "* A\n** B\nCLOCK: [2024-02-29 Thu 13:00]\n* C\n";
    open(text);
    at.select("A");
    at.run(CommandId.ARCHIVE);
    assertEquals(at.messages.text("operation.clock-runs"), awaitBanner(Banner.Tone.REFUSAL).text());
    at.assertFile(text);
    assertFalse(Files.exists(files.root().resolve("a.org_archive")));
  }

  // --- Two files, one of them written ----------------------------------------

  @Test
  void onlyTheCopyIsWritten() {
    refuseOnce("a.org", "Walk", "b.org");
    Path other = files.write("b.org", "* Plan\n");
    open(THREE, WORKSPACE_TARGETS);
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("b.org plan");
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("The entry is in two files", banner.title());
    assertEquals(
        "It was added to b.org, and could not be removed from a.org. Undo removes the copy. Why:"
            + " Emacs has unsaved changes to this file: /x/.#a.org",
        banner.text());
    at.assertFile(THREE);
    assertEquals("* Plan\n** Walk\nText.\n*** Child\n", files.read(other));
    awaitOver();
    assertIncident("refile-remove");
    assertEquals(List.of("Walk"), selected());
    at.run(CommandId.UNDO);
    awaitFile(other, "* Plan\n");
    at.assertFile(THREE);
  }

  @Test
  void onlyANewArchiveIsWritten() {
    refuseOnce("a.org", "Walk", "a.org_archive");
    open(THREE);
    at.select("Walk");
    at.run(CommandId.ARCHIVE);
    awaitSheet(ConfirmSheet.class);
    at.press("archive.new.yes");
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    assertTrue(banner.text().contains("Undo cannot remove the copy"), banner.text());
    at.assertFile(THREE);
    assertTrue(files.read(files.root().resolve("a.org_archive")).contains("* Walk\n"));
  }

  @Test
  void onlyHalfIsUndone() {
    Path other = files.write("b.org", "* Plan\n");
    AtomicBoolean armed = new AtomicBoolean();
    files.policy =
        _ ->
            (path, _) ->
                armed.get()
                        && path.endsWith("b.org")
                        && files.read(files.root().resolve("a.org")).contains("Walk")
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#b.org"))
                    : new WritePolicy.Answer.Allow();
    open(THREE, WORKSPACE_TARGETS);
    at.select("Walk");
    at.run(CommandId.REFILE);
    refileTo("b.org plan");
    at.awaitFile("* A\n* B\n");
    awaitOver();
    armed.set(true);
    at.run(CommandId.UNDO);
    Banner banner = awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("The entry is in two files", banner.title());
    assertEquals(
        "a.org was changed and b.org was not. Why: Emacs has unsaved changes to this file:"
            + " /x/.#b.org",
        banner.text());
    at.assertFile(THREE);
    assertTrue(files.read(other).contains("Walk"));
    // The other half can be undone later.
    armed.set(false);
    at.run(CommandId.UNDO);
    awaitFile(other, "* Plan\n");
    at.assertFile(THREE);
  }

  // --- While the files are synchronised --------------------------------------

  @ParameterizedTest
  @EnumSource(
      value = CommandId.class,
      names = {"MOVE_UP", "DELETE_ENTRY", "REFILE", "ARCHIVE"})
  void nothingIsWrittenDuringASynchronisation(CommandId id) throws Exception {
    repositories = new TestRepositories(directory, files.root(), THREE);
    files.write("a.org_archive", "* Old\n");
    files.write("b.org", "* Plan\n");
    files.git =
        new GitSync(
            repositories.starter(),
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
    open(
        THREE,
        WORKSPACE_TARGETS
            + "[git]\nenabled = true\ncommit = \"manual\"\nsync = \"manual\"\ncommit_message = \"x\"\nrepository = "
            + TestWorkspace.quoted(files.root())
            + "\n");
    files.write("other.org", "* Other\n");
    repositories.hook(
        "pre-commit",
        "touch '"
            + WrittenPath.of(directory.resolve("held"))
            + "'\ni=0\nwhile [ ! -e '"
            + WrittenPath.of(directory.resolve("go"))
            + "' ] && [ $i -lt 900 ]; do sleep 0.05; i=$((i+1)); done");
    at.select("Walk");
    HeadlessFx.run(at.window.commands().get(CommandId.SYNC)::run);
    HeadlessFx.waitUntil("git waits", () -> Files.exists(directory.resolve("held")));
    ask(id);
    awaitBanner(Banner.Tone.REFUSAL);
    awaitOver();
    at.assertFile(THREE);
    assertEquals("* Old\n", files.read(files.root().resolve("a.org_archive")));
    assertEquals("* Plan\n", files.read(files.root().resolve("b.org")));
    assertEquals(List.of("Walk"), selected());
    letGitGo();
    HeadlessFx.waitUntil(
        "end",
        () -> {
          var sync = at.session.syncProperty().get();
          return sync.running().isEmpty() && !sync.records().isEmpty();
        });
  }

  private void letGitGo() {
    files.write(directory.resolve("go"), new byte[0]);
  }

  // --- How it looks ----------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void whatIsAsked(Language language) {
    String suffix = language == Language.FRENCH ? "-fr" : "";
    files.write("garden/plants.org", "* Beds\n** Along the wall\n* Trees\n");
    files.write(
        "house.org",
        "* Repairs that wait for a dry week\n** The roof above the workshop and the shed\n");
    open(
        "* Ideas\n* Mend the gutter before the winter\n** Buy screws\n** Find the ladder\n* Later\n",
        WORKSPACE_TARGETS,
        language);
    at.select("Mend the gutter before the winter");
    at.run(CommandId.REFILE);
    RefileSheet sheet = awaitSheet(RefileSheet.class);
    Snapshots.save("refile-sheet" + suffix, at.scene);
    HeadlessFx.run(() -> sheet.field().setText("nowhere"));
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("refile-none" + suffix, at.scene);
    refileTo("later");
    awaitSelected("Later");
    awaitOver();
    at.select("Mend the gutter before the winter");
    at.run(CommandId.REFILE);
    awaitSheet(RefileSheet.class);
    Snapshots.save("refile-recent" + suffix, at.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    Snapshots.save("delete-entry" + suffix, at.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.run(CommandId.ARCHIVE);
    awaitSheet(ConfirmSheet.class);
    Snapshots.save("archive-new" + suffix, at.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void whatIsAskedOfSeveral(Language language) {
    String suffix = language == Language.FRENCH ? "-fr" : "";
    String text =
        "* Ideas\n* Mend the gutter before the winter\n** Buy screws\n** Find the ladder\n* Later\n";
    String[] titles = {"Mend the gutter before the winter", "Beds", "Trees"};
    refuseOnce("garden.org", "* Ideas\n* Later\n", "a.org");
    files.write("garden.org", "* Beds\n** Along the wall\n* Trees\n");
    open(text, WORKSPACE_TARGETS, language);
    selectAll(titles);
    at.run(CommandId.ARCHIVE);
    awaitSheet(ConfirmSheet.class);
    Snapshots.save("archive-several" + suffix, at.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.run(CommandId.REFILE);
    awaitSheet(RefileSheet.class);
    Snapshots.save("refile-several" + suffix, at.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
    at.run(CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    Snapshots.save("delete-several" + suffix, at.scene);
    at.press("delete.yes");
    awaitBanner(Banner.Tone.UNCONFIRMED);
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("structure-partly" + suffix, at.scene);
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void whatADryRunShows(Language language) {
    String suffix = language == Language.FRENCH ? "-fr" : "";
    files.write("garden.org", "* Beds\n** Along the wall\n* Trees\n");
    open("* Ideas\n* Mend the gutter\n** Buy screws\n", DRY_RUN + WORKSPACE_TARGETS, language);
    at.select("Mend the gutter");
    at.run(CommandId.REFILE);
    refileTo("garden.org trees");
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    HeadlessFx.waitUntil("pages", () -> sheet.pages().size() == 2);
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("dry-run-pair" + suffix, at.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOver();
  }

  // --- The question before a delete -----------------------------------------------

  private boolean asks(String... titles) {
    HeadlessFx.run(() -> {
      at.list().requestFocus();
      at.list()
          .select(
              at.list().listProperty().get().items().stream()
                  .filter(EntryRow.class::isInstance)
                  .map(EntryRow.class::cast)
                  .filter(row -> List.of(titles).contains(row.plainTitle()))
                  .map(EntryRow::entry)
                  .toList());
    });
    HeadlessFx.waitUntil("selected", () -> selected().size() == titles.length);
    String before = files.read(at.file);
    at.run(CommandId.DELETE_ENTRY);
    HeadlessFx.waitUntil(
        "asked or gone",
        () -> node(ConfirmSheet.class).isPresent() || !files.read(at.file).equals(before));
    boolean asked = node(ConfirmSheet.class).isPresent();
    if (asked) {
      HeadlessFx.type(KeyCode.ESCAPE);
      awaitOver();
      at.assertFile(before);
    } else {
      at.awaitFile(files.read(at.file));
      at.run(CommandId.UNDO);
      at.awaitFile(before);
      HeadlessFx.waitUntil("back", () -> titles(at.list()).size() == 4);
    }
    return asked;
  }

  @ParameterizedTest
  @CsvSource({
    "always, true, true, true",
    "with-children, false, true, true",
    "never, false, false, false"
  })
  void theQuestionBeforeADeleteIsAskedAsThePreferencesSay(
      String word, boolean alone, boolean withChild, boolean several) {
    open(THREE, "edit.confirm_delete = \"" + word + "\"\n");
    assertEquals(alone, asks("B"), "alone");
    assertEquals(withChild, asks("Walk"), "with a child");
    assertEquals(several, asks("Child", "B"), "several");
  }

  @Test
  void whatIsDeletedWithoutAQuestionIsWhatEmacsCuts() {
    open(text("cut-middle/input.org"), "edit.confirm_delete = \"never\"\n");
    at.select("Walk");
    at.run(CommandId.DELETE_ENTRY);
    at.awaitFile(text("cut-middle/expected.org"));
    awaitSelected("B");
  }
}
