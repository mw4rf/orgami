package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.command.CommandId;
import orgami.app.controls.FileChangeSheet;
import orgami.app.controls.FolderSheet;
import orgami.app.controls.NameSheet;
import orgami.app.model.Banner;
import orgami.app.model.KeptPlaces;
import orgami.app.model.SidebarItem;
import orgami.app.note.NewNoteSheet;
import orgami.app.note.Passage;
import orgami.app.platform.FileRevealer;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Systems;
import orgami.app.views.TrashSheet;
import orgami.store.FileLook;
import orgami.store.WritePolicy;

/** The commands that create, rename, move, trash and restore files and folders. */
@ExtendWith(HeadlessFx.class)
class FileActionsTest extends FileWindow {
  // --- Another name ----------------------------------------------------------

  @Test
  void aNoteIsRenamedInItsLineAndItsLinksFollow() {
    open("");
    Map<String, String> before = tree();
    Path old = path("notes/ash.org");
    goTo(note(old));
    HeadlessFx.type(KeyCode.F2);
    assertEquals("ash.org", NoteWindow.fx(() -> field().getText()));
    assertEquals("ash", NoteWindow.fx(() -> field().getSelectedText()));

    // Each is told where the name is typed, and nothing changes.
    type(field(), "a?b");
    assertTrue(problem().contains("?"), problem());
    Snapshots.save("files-rename-problem", window.scene);
    for (String taken : List.of("TALL-trees.org", "tall-trees.org")) {
      HeadlessFx.run(() -> field().selectAll());
      type(field(), "a?b");
      HeadlessFx.run(() -> field().selectAll());
      type(field(), taken);
      HeadlessFx.waitUntil(
          "taken", () -> problem().equals(window.messages.text("write.reason.file-exists")));
    }
    HeadlessFx.run(() -> field().selectAll());
    type(field(), "  ");
    assertEquals(window.messages.text("files.name.empty"), problem());
    assertEquals(before, tree());

    HeadlessFx.run(() -> field().selectAll());
    type(field(), "Birch \u00e9t\u00e9");
    FileChangeSheet sheet = sheet(FileChangeSheet.class);
    assertFalse(isRenaming());
    assertTrue(window.says("One link will change in one file."));
    assertFalse(NoteWindow.fx(() -> sheet.title().getScene() != null), "the title is another");
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("notes/Birch \u00e9t\u00e9.org");
    assertEquals("* One\n[[file:notes/Birch \u00e9t\u00e9.org]]\n", files.read(path("a.org")));
    HeadlessFx.waitUntil(
        "selected",
        () -> current().equals(Optional.of(note(path("notes/Birch \u00e9t\u00e9.org")))));

    window.run(CommandId.UNDO);
    awaitFile("notes/ash.org");
    awaitTree(before);
    HeadlessFx.waitUntil("selected", () -> current().equals(Optional.of(note(old))));
    window.run(CommandId.REDO);
    awaitFile("notes/Birch \u00e9t\u00e9.org");
    assertEquals(List.of(), window.banners());
  }

  @Test
  void theLinksOfAPropertyAndByTheOtherNameOfAFolderFollowToo() throws IOException {
    Path link = Systems.link(files.root().resolve("ln"), Path.of("notes"));
    String text = "* E\n:PROPERTIES:\n:SEE: [[file:notes/ash.org]] [[file:ln/ash.org]]\n:END:\n";
    String code = "src_sh{cat file:notes/ash.org}\n";
    files.write("e.org", text + code);
    open("");
    goTo(note(path("notes/ash.org")));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "elm tree");
    sheet(FileChangeSheet.class);
    assertTrue(window.says("3 links will change in 2 files."));
    // Brackets would be a part of the code.
    assertTrue(window.says(window.messages.text("files.left.in-code", "e.org")));
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("notes/elm tree.org");
    assertEquals(text.replace("ash", "elm tree") + code, files.read(path("e.org")));
    assertTrue(Files.isSymbolicLink(link));
  }

  @Test
  void escapeAndGoingElsewhereLeaveTheName() {
    open("");
    goTo(note(path("notes/ash.org")));
    HeadlessFx.type(KeyCode.F2);
    HeadlessFx.type(KeyCode.X);
    assertTrue(isRenaming());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(isRenaming());
    assertTrue(NoteWindow.fx(() -> lines().isFocused()));
    HeadlessFx.type(KeyCode.F2);
    HeadlessFx.run(() -> window.list().requestFocus());
    HeadlessFx.waitUntil("left", () -> !isRenaming());
    assertTrue(Files.exists(path("notes/ash.org")));
  }

  @Test
  void theTitleOfANoteChangesInTheSameStepIfTheUserAgrees() {
    open("");
    Map<String, String> before = tree();
    goTo(note(path("notes/tall-trees.org")));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "old-oaks");
    FileChangeSheet sheet = sheet(FileChangeSheet.class);
    assertEquals("Old oaks", NoteWindow.fx(() -> sheet.title().getText()));
    assertTrue(window.says("2 links will change in 2 files."));
    assertTrue(window.says("old.org_archive"), "the archive is left behind");
    Snapshots.save("files-rename-sheet", window.scene);
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("notes/old-oaks.org");
    assertEquals(TITLED.replace("Tall trees", "Old oaks"), files.read(path("notes/old-oaks.org")));
    assertEquals(
        "* Plan\n[[file:../notes/old-oaks.org::*Leaves][leaves]]\n",
        files.read(path("work/plan.org")));
    window.run(CommandId.UNDO);
    awaitFile("notes/tall-trees.org");
    awaitTree(before);

    goTo(note(path("notes/tall-trees.org")));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "old-oaks");
    FileChangeSheet again = sheet(FileChangeSheet.class);
    HeadlessFx.run(() -> again.change().setSelected(false));
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("notes/old-oaks.org");
    assertEquals(TITLED, files.read(path("notes/old-oaks.org")));
  }

  @Test
  void aNoteThatIsOpenStaysOpenUnderItsNewName() {
    open("");
    HeadlessFx.run(() -> window.workbench.openFile(path("work/plan.org")));
    HeadlessFx.run(() -> window.workbench.outline().outline().list().requestFocus());
    // The outline follows.
    window.run(CommandId.RENAME_FILE);
    HeadlessFx.waitUntil("asked", () -> isRenaming() || find(NameSheet.class).isPresent());
    type(isRenaming() ? field() : find(NameSheet.class).orElseThrow().name(), "scheme");
    awaitFile("work/scheme.org");
    HeadlessFx.waitUntil(
        "outline",
        () ->
            NoteWindow.fx(() -> window.window.shownProperty().get())
                .equals(Optional.of(new WindowState.ShownFile(path("work/scheme.org")))));

    // So does the editor, with the links that the move changes in its text.
    HeadlessFx.run(() ->
        window.workbench.edit(
            Passage.wholeFile(
                window
                    .session
                    .stateProperty()
                    .get()
                    .content()
                    .outline(path("notes/tall-trees.org"))
                    .orElseThrow())));
    HeadlessFx.waitUntil("editor", window::isEditing);
    window.run(CommandId.MOVE_FILE);
    FolderSheet folders = sheet(FolderSheet.class);
    HeadlessFx.run(() -> folders.field().setText("empty"));
    HeadlessFx.type(KeyCode.ENTER);
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("empty/tall-trees.org");
    HeadlessFx.waitUntil(
        "file",
        () ->
            NoteWindow.fx(() -> window.workbench.notes().file())
                .equals(Optional.of(path("empty/tall-trees.org"))));
    assertTrue(window.isEditing());
    assertFalse(NoteWindow.fx(() -> window.workbench.notes().isGone()));
    window.replace("Tall trees", "Trees");
    window.run(CommandId.SAVE);
    HeadlessFx.waitUntil(
        "saved", () -> files.read(path("empty/tall-trees.org")).contains("title: Trees"));
    assertFalse(Files.exists(path("notes/tall-trees.org")));
  }

  // --- Folders ---------------------------------------------------------------

  @Test
  void aFolderIsRenamedWithItsNotesAndPins() {
    open("");
    HeadlessFx.run(() ->
        window
            .window
            .placesProperty()
            .set(
                KeptPlaces.NONE.pin(
                    new KeptPlaces.Place(path("work/plan.org"), KeptPlaces.Opening.OUTLINE))));
    Map<String, String> before = tree();
    goTo(folder(path("work")));
    HeadlessFx.type(KeyCode.F2);
    assertEquals("work", NoteWindow.fx(() -> field().getSelectedText()));
    type(field(), "Projects");
    awaitFile("Projects/plan.org");
    HeadlessFx.waitUntil("selected", () -> current().equals(Optional.of(folder(path("Projects")))));
    assertEquals(
        List.of(path("Projects/plan.org")),
        NoteWindow.fx(() ->
            window.window.placesProperty().get().pinned().stream()
                .map(KeptPlaces.Place::file)
                .toList()));
    window.run(CommandId.UNDO);
    awaitFile("work/plan.org");
    awaitTree(before);
  }

  @Test
  void aFolderIsMadeWhereItsNameIsFree() {
    open("");
    goTo(folder(path("work")));
    window.run(CommandId.NEW_FOLDER);
    NameSheet sheet = sheet(NameSheet.class);
    type(sheet.name(), "PLAN.org");
    HeadlessFx.waitUntil("taken", () -> window.says("There is already a file with this name."));
    HeadlessFx.run(() -> sheet.name().selectAll());
    type(sheet.name(), "nul");
    assertTrue(find(NameSheet.class).isPresent());
    HeadlessFx.run(() -> sheet.name().selectAll());
    type(sheet.name(), "Drafts");
    HeadlessFx.waitUntil("made", () -> Files.isDirectory(path("work/Drafts")));
    HeadlessFx.waitUntil("closed", () -> find(NameSheet.class).isEmpty());
  }

  @Test
  void aNoteIsMadeInTheFolderOfTheLine() {
    open("");
    goTo(folder(path("work")));
    window.run(CommandId.NEW_NOTE_HERE);
    NewNoteSheet sheet = sheet(NewNoteSheet.class);
    type(sheet.title(), "Red oaks");
    awaitFile("work/red-oaks.org");
    HeadlessFx.waitUntil("editor", window::isEditing);
  }

  /** The user said where: a kind gives the name and the first lines, and its directory is left. */
  @Test
  void aNoteOfAKindMadeInTheFolderOfTheLineStaysThere() {
    open(
        "[[notes.kind]]\nname = \"Walk\"\ndirectory = \"walks/long\"\n"
            + "file_name = \"walk-{slug}.org\"\ntemplate = [\"#+title: To {title}\"]\n");
    goTo(folder(path("work")));
    window.run(CommandId.NEW_NOTE_HERE);
    NewNoteSheet sheet = sheet(NewNoteSheet.class);
    HeadlessFx.run(() -> sheet.kind().getSelectionModel().select(1));
    type(sheet.title(), "Red oaks");
    awaitFile("work/walk-red-oaks.org");
    assertTrue(files.read(path("work/walk-red-oaks.org")).contains("#+title: To Red oaks\n"));
    assertFalse(Files.exists(path("work/walks")));
    assertFalse(Files.exists(path("notes/walks")));
  }

  // --- Another folder --------------------------------------------------------

  @Test
  void aFileIsMovedToAFolderThatIsTyped() {
    files.write("notes/plan.org", "Another one\n");
    open("");
    Map<String, String> before = tree();
    goTo(folder(path("work")));
    HeadlessFx.type(KeyCode.RIGHT);
    goTo(new SidebarItem.OrgFile(path("work/plan.org"), true));
    window.run(CommandId.MOVE_FILE);
    FolderSheet sheet = sheet(FolderSheet.class);
    assertEquals(
        List.of("files", "empty", "notes"), NoteWindow.fx(sheet::shown), "not the present one");
    HeadlessFx.run(() -> sheet.field().setText("NOT"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("taken", () -> window.says("There is already a file with this name."));
    Snapshots.save("files-move", window.scene);
    assertEquals(before, tree());
    HeadlessFx.run(() -> sheet.field().setText("empt"));
    HeadlessFx.type(KeyCode.ENTER);
    // The link in it leads to the same file from there: nothing changes and nothing is asked.
    awaitFile("empty/plan.org");
    assertEquals(before.get("work/plan.org"), files.read(path("empty/plan.org")));
    HeadlessFx.waitUntil(
        "selected",
        () -> current().equals(Optional.of(new SidebarItem.OrgFile(path("empty/plan.org"), true))));
  }

  @Test
  void aFileThatCannotBeWrittenKeepsAllTheNames() throws IOException {
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith("a.org")
                    ? new WritePolicy.Answer.Refuse(
                        List.of(new WritePolicy.Reason("emacs-lock", "")))
                    : new WritePolicy.Answer.Allow();
    open("");
    Map<String, String> before = tree();
    goTo(note(path("notes/ash.org")));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "elm");
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("refused", () -> !window.banners().isEmpty());
    Banner banner = window.banners().getFirst();
    assertEquals(Banner.Tone.REFUSAL, banner.tone());
    assertEquals(before, tree());
    window.press("write.anyway");
    awaitFile("notes/elm.org");
    assertEquals("* One\n[[file:notes/elm.org]]\n", files.read(path("a.org")));
  }

  @Test
  void theKeysOfThePreferencesAreNamed() {
    open("[notes]\nroots = [\"notes\"]\n");
    goTo(folder(path("notes")));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "zettel");
    sheet(FileChangeSheet.class);
    assertTrue(window.says("notes.roots"));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(Files.exists(path("notes/ash.org")));
  }

  // --- The trash -------------------------------------------------------------

  @Test
  void aFileGoesToTheTrashAndComesBack() {
    open("");
    Map<String, String> before = tree();
    Path ash = path("notes/ash.org");
    goTo(note(ash));
    HeadlessFx.typeShortcut(KeyCode.BACK_SPACE);
    HeadlessFx.waitUntil("asked", () -> window.says("One link will lead nowhere in one file."));
    Snapshots.save("files-trash", window.scene);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("trashed", () -> !has(note(ash)));
    assertFalse(Files.exists(ash));
    assertEquals(before.get("a.org"), files.read(path("a.org")), "links are not changed");

    // Its name is taken meanwhile.
    files.write("notes/ash.org", "Another one\n");
    window.run(CommandId.SHOW_TRASH);
    TrashSheet sheet = sheet(TrashSheet.class);
    HeadlessFx.waitUntil("listed", () -> sheet.list().getItems().size() == 1);
    HeadlessFx.awaitLayout(window.scene);
    Snapshots.save("files-trash-list", window.scene);
    window.press("trash.restore");
    HeadlessFx.waitUntil("refused", () -> !NoteWindow.fx(sheet::reason).isEmpty());
    assertEquals("Another one\n", files.read(ash));
    try {
      Files.delete(ash);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    files.refresh(window.session, ash);
    window.press("trash.restore");
    HeadlessFx.waitUntil("restored", () -> FileLook.isThere(ash));
    HeadlessFx.waitUntil("empty", () -> sheet.list().getItems().isEmpty());
    assertEquals(before, tree());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> find(TrashSheet.class).isEmpty());
  }

  @Test
  void aPlaceOfTheTrashThatCannotBeReadIsCounted() throws IOException {
    open("");
    goTo(note(path("notes/ash.org")));
    HeadlessFx.typeShortcut(KeyCode.BACK_SPACE);
    HeadlessFx.waitUntil("asked", () -> window.says("One link will lead nowhere in one file."));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("trashed", () -> !has(note(path("notes/ash.org"))));
    Path place = files.data().resolve("trash").resolve("0000000009");
    Files.createDirectory(place);
    Files.writeString(place.resolve("trashed.toml"), "version = 1\nfile = \"/\"\n");
    Files.writeString(place.resolve("a.org"), "* A\n");

    window.run(CommandId.SHOW_TRASH);
    TrashSheet sheet = sheet(TrashSheet.class);
    HeadlessFx.waitUntil("listed", () -> sheet.list().getItems().size() == 1);
    String said = NoteWindow.fx(() -> window.messages.count("trash.unreadable", 1));
    assertTrue(window.says(said));
    HeadlessFx.awaitLayout(window.scene);
    Snapshots.save("files-trash-unreadable", window.scene);
    assertTrue(Files.exists(place.resolve("a.org")));
  }

  @Test
  void aFolderGoesToTheTrashAndComesBackWhole() throws IOException {
    files.write("notes/deep/leaf.txt", "A leaf\n");
    Files.createDirectories(path("notes").resolve("bare"));
    open("");
    Path ash = path("notes").resolve("ash.org");
    HeadlessFx.run(() ->
        window
            .window
            .placesProperty()
            .set(KeptPlaces.NONE.pin(new KeptPlaces.Place(ash, KeptPlaces.Opening.OUTLINE))));
    Map<String, String> before = tree();
    SidebarItem.Key pin =
        new SidebarItem.Pinned(new KeptPlaces.Place(ash, KeptPlaces.Opening.OUTLINE));
    HeadlessFx.waitUntil("pinned", () -> has(pin));
    goTo(folder(path("notes")));
    HeadlessFx.typeShortcut(KeyCode.BACK_SPACE);
    HeadlessFx.waitUntil("asked", () -> window.says("It holds 2 Org files and 1 other file."));
    assertTrue(window.says("3 links will lead nowhere in 3 files."));
    Snapshots.save("files-trash-folder", window.scene);
    assertEquals(before, tree());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("trashed", () -> !has(folder(path("notes"))));
    HeadlessFx.waitUntil("no pin", () -> !has(pin));
    assertFalse(Files.exists(path("notes")));
    assertEquals(before.get("a.org"), files.read(path("a.org")), "links are not changed");

    window.run(CommandId.UNDO);
    awaitTree(before);
    HeadlessFx.waitUntil("back", () -> has(folder(path("notes"))) && has(pin));
    window.run(CommandId.REDO);
    HeadlessFx.waitUntil("trashed again", () -> !has(folder(path("notes"))));

    // Its name is taken meanwhile: nothing of it goes into the other one.
    files.write("notes/new.org", "* New\n");
    window.run(CommandId.SHOW_TRASH);
    TrashSheet sheet = sheet(TrashSheet.class);
    HeadlessFx.waitUntil("listed", () -> sheet.list().getItems().size() == 1);
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(window.says("In: files. Folder with 2 Org files and 1 other file"));
    Snapshots.save("files-trash-list-folder", window.scene);
    window.press("trash.restore");
    HeadlessFx.waitUntil("refused", () -> !NoteWindow.fx(sheet::reason).isEmpty());
    Files.delete(path("notes").resolve("new.org"));
    Files.delete(path("notes"));
    window.press("trash.restore");
    HeadlessFx.waitUntil("empty", () -> sheet.list().getItems().isEmpty());
    awaitTree(before);
    HeadlessFx.waitUntil("shown", () -> has(folder(path("notes"))) && has(pin));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(List.of(), window.banners());
  }

  @Test
  void aFolderThatCannotGoIsToldBeforeAnythingIsAsked() {
    files.write("work/old.org_archive", "* Old\n");
    open("");
    Map<String, String> before = tree();
    goTo(folder(path("work")));
    window.run(CommandId.TRASH_FILE);
    HeadlessFx.waitUntil("refused", () -> !window.banners().isEmpty());
    assertTrue(
        window.banners().getFirst().text().contains(window.messages.text("read-only.archive")),
        window.banners().getFirst().text());
    assertEquals(before, tree());
  }

  // --- What is not available, and why ----------------------------------------

  @Test
  void eachCommandSaysWhyItIsNotAvailable() {
    open("");
    HeadlessFx.run(() -> window.list().requestFocus());
    goTo(SidebarItem.Section.VIEWS);
    assertEquals(window.messages.text("files.reason.none"), reason(CommandId.MOVE_FILE));

    goTo(folder(path("work")));
    assertEquals("", reason(CommandId.TRASH_FILE));
    assertEquals("", reason(CommandId.RENAME_FILE));

    goTo(new SidebarItem.OrgFile(path("old.org_archive"), false));
    assertTrue(reason(CommandId.RENAME_FILE).contains(window.messages.text("read-only.archive")));
    assertEquals("", reason(CommandId.NEW_FOLDER));

    HeadlessFx.run(() ->
        window.workbench.edit(
            Passage.wholeFile(
                window
                    .session
                    .stateProperty()
                    .get()
                    .content()
                    .outline(path("a.org"))
                    .orElseThrow())));
    HeadlessFx.waitUntil("editor", window::isEditing);
    window.replace("One", "Two");
    for (CommandId id : FileActions.CHANGING) {
      assertEquals(window.messages.text("files.reason.unsaved"), reason(id));
    }
    // The key says it too.
    goTo(note(path("notes/ash.org")));
    HeadlessFx.type(KeyCode.F2);
    assertFalse(isRenaming());
    window.awaitSaid("files.reason.unsaved");
    window.run(CommandId.SAVE);
    HeadlessFx.waitUntil("saved", () -> files.read(path("a.org")).contains("Two"));
  }

  @Test
  void nothingIsOfferedInADryRun() {
    open("[safety]\ndry_run = true\n");
    goTo(note(path("notes/ash.org")));
    for (CommandId id :
        Stream.concat(FileActions.MAKING.stream(), FileActions.CHANGING.stream()).toList()) {
      assertEquals(window.messages.text("write.blocked.dry-run"), reason(id));
    }
    assertEquals("", reason(CommandId.SHOW_TRASH));
  }

  @Test
  void aLineIsShownInTheFileManagerFromItsMenu() {
    open("");
    List<Path> shown = new CopyOnWriteArrayList<>();
    HeadlessFx.run(() ->
        window.workbench.setFileRevealer((path, _) -> {
          shown.add(path);
          return shown.size() == 1 ? FileRevealer.Answer.SHOWN : FileRevealer.Answer.GONE;
        }));
    goTo(folder(path("work")));
    for (int i = 0; i < 2; i++) {
      HeadlessFx.run(() ->
          lines()
              .fireEvent(
                  new ContextMenuEvent(
                      ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null)));
      HeadlessFx.run(() -> {
        ContextMenu menu =
            (ContextMenu)
                Window.getWindows().stream()
                    .filter(one -> one instanceof ContextMenu && one.isShowing())
                    .findFirst()
                    .orElseThrow();
        menu.getItems().stream()
            .filter(item -> window.messages.text("command.reveal-file").equals(item.getText()))
            .findFirst()
            .map(MenuItem.class::cast)
            .orElseThrow()
            .fire();
        menu.hide();
      });
    }
    window.awaitSaid("files.reveal.gone");
    assertEquals(List.of(path("work"), path("work")), shown);
  }
}
