package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.RefileSheet;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.store.WritePolicy;

/** Which refusals a later write takes away, through real writes from the window. */
@ExtendWith(HeadlessFx.class)
class RefusalFollowerTest {
  private static final String TWO = "* TODO A\n* TODO B\n* C\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow at;
  private volatile boolean locked = true;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.policy =
        _ ->
            (path, _) ->
                locked && path.endsWith("a.org")
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#a.org"))
                    : new WritePolicy.Answer.Allow();
  }

  @AfterEach
  void close() {
    if (at != null) {
      at.close();
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(String text) {
    open(text, Language.ENGLISH);
  }

  private void open(String text, Language language) {
    at = new NoteWindow(files, text.getBytes(StandardCharsets.UTF_8), "", language);
  }

  private List<String> abouts() {
    return at.banners().stream().map(Banner::about).toList();
  }

  private void awaitAbouts(String... abouts) {
    HeadlessFx.waitUntil(
        String.join(", ", abouts),
        () ->
            at.window.banners().banners().stream()
                .map(Banner::about)
                .toList()
                .equals(List.of(abouts)));
    HeadlessFx.awaitLayout(at.scene);
  }

  private static String done(String title) {
    return "“" + title + "”: change of state";
  }

  private void markDone(String title) {
    at.select(title);
    at.run(CommandId.MARK_DONE);
  }

  /** Waits until what is in sight is what the file has. */
  private void awaitList(String text) {
    at.awaitFile(text);
    HeadlessFx.waitUntil(
        "list",
        () ->
            at.list().listProperty().get().items().stream()
                .filter(EntryRow.class::isInstance)
                .map(item -> ((EntryRow) item).entry().file().document().text())
                .allMatch(text::equals));
  }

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
    HeadlessFx.awaitLayout(at.scene);
  }

  private void delete() {
    at.run(CommandId.DELETE_ENTRY);
    HeadlessFx.waitUntil("question", () -> isOpen(ConfirmSheet.class));
    at.press("delete.yes");
  }

  private void refileTo(String heading) {
    at.run(CommandId.REFILE);
    HeadlessFx.waitUntil("sheet", () -> isOpen(RefileSheet.class));
    HeadlessFx.run(() ->
        NoteWindow.all(at.scene.getRoot())
            .filter(RefileSheet.class::isInstance)
            .map(RefileSheet.class::cast)
            .findFirst()
            .orElseThrow()
            .field()
            .setText(heading));
    HeadlessFx.type(KeyCode.ENTER);
  }

  private boolean isOpen(Class<? extends Node> sheet) {
    return fx(() -> NoteWindow.all(at.scene.getRoot()).anyMatch(sheet::isInstance));
  }

  // --- One banner for each entry ---------------------------------------------

  @ParameterizedTest
  @EnumSource
  void eachEntryHasItsOwnRefusalAndWriteAnyway(Language language) {
    open(TWO, language);
    markDone("A");
    HeadlessFx.waitUntil("first", () -> at.banners().size() == 1);
    markDone("B");
    HeadlessFx.waitUntil("second", () -> at.banners().size() == 2);
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(
        language == Language.ENGLISH
            ? List.of(done("B"), done("A"))
            : List.of(
                "«\u00a0B\u00a0»\u00a0: changement d’état",
                "«\u00a0A\u00a0»\u00a0: changement d’état"),
        abouts());
    assertEquals(1, at.banners().stream().map(Banner::text).distinct().count());
    Snapshots.save("banners-entries-" + language.name().toLowerCase(Locale.ROOT), at.scene);

    // The older one is not that of B.
    HeadlessFx.run(at.banners().getLast().actions().getFirst().run());
    at.awaitFile(TWO.replace("TODO A", "DONE A"));
    HeadlessFx.waitUntil(
        "only B",
        () ->
            at.window.banners().banners().stream()
                .filter(banner -> banner.tone() == Banner.Tone.REFUSAL)
                .map(Banner::about)
                .toList()
                .equals(List.of(abouts(language))));
  }

  private static String abouts(Language language) {
    return language == Language.ENGLISH ? done("B") : "«\u00a0B\u00a0»\u00a0: changement d’état";
  }

  @Test
  void theSameChangeOfAnEntryIsRefusedOnceAndAnotherOneBesideIt() {
    open(TWO);
    markDone("A");
    awaitAbouts(done("A"));
    at.run(CommandId.DEMOTE);
    awaitAbouts("“A”: demotion of an entry", done("A"));
    markDone("A");
    awaitAbouts(done("A"), "“A”: demotion of an entry");
  }

  // --- What settles a refusal ------------------------------------------------

  @Test
  void aWriteOfAnotherEntryLeavesARefusal() {
    open(TWO);
    markDone("A");
    awaitAbouts(done("A"));
    markDone("B");
    awaitAbouts(done("B"), done("A"));
    locked = false;
    markDone("B");
    awaitAbouts(done("A"));
    awaitList("* TODO A\n* DONE B\n* C\n");
    // Any change of its entry settles it.
    at.select("A");
    at.run(CommandId.TOGGLE_ARCHIVE_TAG);
    awaitAbouts();
  }

  /** The counter in the title of its parent is a part of what finds an entry. */
  @Test
  void anEntryIsFollowedWhenWhatIsAboveItChanges() {
    open("* P [0/2]\n** TODO A\n** TODO B\n");
    markDone("A");
    awaitAbouts(done("A"));
    locked = false;
    markDone("B");
    awaitList("* P [1/2]\n** TODO A\n** DONE B\n");
    awaitAbouts(done("A"));
    markDone("A");
    awaitList("* P [2/2]\n** DONE A\n** DONE B\n");
    awaitAbouts();
  }

  @Test
  void anEntryIsFollowedWhenAnotherProgramChangesIt() {
    open(TWO);
    markDone("A");
    awaitAbouts(done("A"));
    files.edit(at.file, "* TODO A\n", "* New\n* TODO A\nText\n");
    at.session.refresh();
    awaitList("* New\n* TODO A\nText\n* TODO B\n* C\n");
    assertEquals(List.of(done("A")), abouts());
    locked = false;
    markDone("A");
    awaitAbouts();
  }

  @Test
  void aCommandOnSeveralEntriesIsSettledByTheSameOne() {
    open(TWO);
    selectAll("A", "B");
    at.run(CommandId.TOGGLE_ARCHIVE_TAG);
    awaitAbouts("“A and 1 other”: change of the archive tag");
    locked = false;
    at.select("A");
    at.run(CommandId.TOGGLE_ARCHIVE_TAG);
    HeadlessFx.waitUntil("tag", () -> files.read(at.file).contains(":ARCHIVE:"));
    awaitList(files.read(at.file));
    awaitAbouts("“A and 1 other”: change of the archive tag");
    at.run(CommandId.UNDO);
    awaitList(TWO);
    awaitAbouts("“A and 1 other”: change of the archive tag");
    selectAll("A", "B");
    at.run(CommandId.TOGGLE_ARCHIVE_TAG);
    awaitAbouts();
  }

  // --- Refusals of a file ----------------------------------------------------

  /** Has the undo of a change of A refused: an undo is for a file, and for no entry of it. */
  private void refuseAnUndo() {
    open(TWO);
    locked = false;
    markDone("A");
    at.awaitFile(TWO.replace("TODO A", "DONE A"));
    locked = true;
    at.run(CommandId.UNDO);
    awaitTitles("a.org was not changed");
    assertEquals(List.of(""), abouts());
    at.assertFile(TWO.replace("TODO A", "DONE A"));
  }

  private void awaitTitles(String... titles) {
    HeadlessFx.waitUntil(
        "banners " + List.of(titles),
        () ->
            at.window.banners().banners().stream()
                .map(Banner::title)
                .toList()
                .equals(List.of(titles)));
    HeadlessFx.awaitLayout(at.scene);
  }

  @Test
  void theRefusalOfAnUndoGoesOnceItIsMade() {
    refuseAnUndo();
    locked = false;
    at.run(CommandId.UNDO);
    awaitTitles();
    at.assertFile(TWO);
  }

  @Test
  void anUndoInAnotherFileLeavesTheRefusalOfOne() {
    Path other = files.write("b.org", "* TODO Other\n");
    refuseAnUndo();
    markDone("Other");
    HeadlessFx.waitUntil("made", () -> files.read(other).equals("* DONE Other\n"));
    at.run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(other).equals("* TODO Other\n"));
    // What became of the undo is told before the next one is made.
    at.run(CommandId.REDO);
    HeadlessFx.waitUntil("made again", () -> files.read(other).equals("* DONE Other\n"));
    HeadlessFx.awaitLayout(at.scene);
    awaitTitles("a.org was not changed");

    at.run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone again", () -> files.read(other).equals("* TODO Other\n"));
    locked = false;
    at.run(CommandId.UNDO);
    awaitTitles();
    at.assertFile(TWO);
  }

  // --- Entries that go away --------------------------------------------------

  @Test
  void aRefusalGoesWithItsEntry() {
    open("* TODO P\n** TODO A\n* TODO B\n* C\n");
    markDone("A");
    markDone("B");
    HeadlessFx.waitUntil("both", () -> at.window.banners().banners().size() == 2);
    locked = false;
    // The child goes with what contains it.
    at.select("P");
    delete();
    awaitList("* TODO B\n* C\n");
    awaitAbouts(done("B"));
  }

  @Test
  void aRefusalGoesWhenItsEntryIsRefiled() {
    files.write("b.org", "* Plan\n");
    at =
        new NoteWindow(
            files,
            "* TODO P\n** TODO A\n* TODO B\n".getBytes(StandardCharsets.UTF_8),
            "[refile]\ntargets = [{ scope = \"workspace\", max_level = 2 }]\n",
            Language.ENGLISH);
    markDone("A");
    markDone("B");
    HeadlessFx.waitUntil("both", () -> at.window.banners().banners().size() == 2);
    locked = false;
    at.select("P");
    refileTo("b.org plan");
    awaitAbouts(done("B"));
    at.assertFile("* TODO B\n");
  }

  /** The user has not seen it go: a later write does not take the refusal away. */
  @Test
  void whatAnotherProgramTakesAwayStaysSaid() {
    open(TWO);
    markDone("A");
    awaitAbouts(done("A"));
    files.edit(at.file, "* TODO A\n", "");
    at.session.refresh();
    awaitList("* TODO B\n* C\n");
    locked = false;
    markDone("B");
    awaitList("* DONE B\n* C\n");
    at.select("C");
    delete();
    awaitList("* DONE B\n");
    assertEquals(List.of(done("A")), abouts());
  }
}
