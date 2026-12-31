package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.links.Mentioned;
import orgami.app.model.Banner;
import orgami.app.note.Passage;
import orgami.app.session.SessionProblem;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.BacklinkSection;
import orgami.engine.links.MentionLink;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.SetTitle;
import orgami.engine.preferences.LinkPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.store.EntryRef;
import orgami.store.OrgText;
import orgami.store.PairResult;
import orgami.store.Retention;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;

/** The places that mention the entry or the file that is shown without a link to it. */
@ExtendWith(HeadlessFx.class)
class MentionsPanelTest {
  private static final String BY_ID = "[ids]\nlink_with_id = true\n";
  private static final UUID NEW = UUID.fromString("11111111-1111-4111-8111-000000000001");
  private static final String TREES =
      """
      #+title: Trees
      * Oak tree
      Strong wood.
      * Pine
      Near the oak tree.
      """;
  private static final String WALKS =
      """
      #+title: Walks
      Trees everywhere.
      * Forest
      ** North path
      There is [[https://example.org][a page]] on the old Oak Tree here,
      and =oak tree= is code.
      * To the oak tree :walk:
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private Path walks;
  private NoteWindow note;

  /** The file that Emacs takes as soon as the other one has been written. */
  private final AtomicReference<String> locked = new AtomicReference<>("");

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    walks = files.write("sub/walks.org", WALKS);
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith(locked.get()) && isOtherWritten()
                    ? new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", "/x/.#a"))
                    : new WritePolicy.Answer.Allow();
  }

  private boolean isOtherWritten() {
    return locked.get().equals("walks.org")
        ? files.read(files.root().resolve("a.org")).contains(NEW.toString())
        : files.read(walks).equals(WALKS);
  }

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  private void open(String settings, Messages.Language language) {
    note = new NoteWindow(files, TREES.getBytes(StandardCharsets.UTF_8), settings, language);
    HeadlessFx.run(() -> note.workbench.links().setIdentifiers(() -> NEW));
  }

  private void open(String settings) {
    open(settings, Messages.Language.ENGLISH);
  }

  private BacklinkSection ofEntry() {
    return note.workbench.backlinks().ofEntry();
  }

  private BacklinkSection ofFile() {
    return note.workbench.backlinks().ofFile();
  }

  private void awaitMentions(BacklinkSection section, int total) {
    HeadlessFx.waitUntil("mentions", () -> section.mentions().total() == total);
    HeadlessFx.awaitLayout(note.scene);
  }

  private void selectOak(int total) {
    note.select("Oak tree");
    awaitMentions(ofEntry(), total);
  }

  private void link(int row) {
    HeadlessFx.run(() -> ofEntry().linkButtons().get(row).fire());
  }

  private static String line(Mentioned.Row row) {
    return row.before() + "<" + row.words() + ">" + row.after();
  }

  /** {@code links.mentions} and {@code links.mentions_shown} */
  @Test
  void theyAreLookedForAndListedAsThePreferencesSay() {
    open("[links]\nmentions_shown = 2\n");
    selectOak(3);
    assertEquals(2, ofEntry().mentions().rows().size());

    change("mentions_shown = 2", "mentions = false");
    awaitMentions(ofEntry(), 0);
    note.select("Pine");
    note.select("Oak tree");
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(note.says("Mentioned without a link"));

    change("mentions = false", "mentions = true");
    awaitMentions(ofEntry(), 3);
    assertEquals(3, ofEntry().mentions().rows().size());
  }

  private void change(String before, String after) {
    files.preferences(files.read(files.preferencesFile()).replace(before, after));
    note.session.refresh();
  }

  @Test
  void theyAreListedWithTheirLinesBelowTheLinks() {
    open("");
    selectOak(3);

    List<Mentioned.Row> rows = ofEntry().mentions().rows();
    assertEquals(
        List.of(
            "Near the <oak tree>.",
            "There is a page on the old <Oak Tree> here,",
            "To the <oak tree>"),
        rows.stream().map(MentionsPanelTest::line).toList());
    assertEquals(
        List.of("Pine", "North path", "To the oak tree"),
        rows.stream().map(Mentioned.Row::name).toList());
    assertEquals(TestWorkspace.shown("sub/walks.org › Forest"), rows.get(1).place());
    assertTrue(note.says("Mentioned without a link in 3 places"));
    assertFalse(note.says("Linked from"));

    note.select("Pine");
    awaitMentions(ofEntry(), 0);
    assertFalse(NoteWindow.fx(() -> ofEntry().isVisible()));
  }

  @Test
  void aRowGoesToItsPlace() {
    open("");
    selectOak(3);
    HeadlessFx.run(() -> ofEntry().mentionButtons().get(1).fire());
    note.awaitInspector("North path");
  }

  @Test
  void aFileIsMentionedByItsTitle() {
    open("");
    HeadlessFx.run(() ->
        note.workbench.edit(
            Passage.wholeFile(
                note.session.stateProperty().get().content().outline(note.file).orElseThrow())));
    awaitMentions(ofFile(), 1);
    assertEquals("<Trees> everywhere.", line(ofFile().mentions().rows().getFirst()));
    assertTrue(note.says("Trees"));

    HeadlessFx.run(() -> ofFile().linkButtons().getFirst().fire());
    HeadlessFx.waitUntil("a link", () -> ofFile().shown().total() == 1);
    awaitMentions(ofFile(), 0);
    assertEquals(WALKS.replace("Trees every", "[[file:../a.org][Trees]] every"), files.read(walks));
  }

  @Test
  void aMentionBecomesABacklink() {
    open("");
    selectOak(3);
    link(1);
    HeadlessFx.waitUntil("a link", () -> ofEntry().shown().total() == 1);
    awaitMentions(ofEntry(), 2);
    assertEquals(
        WALKS.replace("Oak Tree here", "[[file:../a.org::*Oak tree][Oak Tree]] here"),
        files.read(walks));
    note.assertFile(TREES);

    link(1);
    HeadlessFx.waitUntil("two links", () -> ofEntry().shown().total() == 2);
    awaitMentions(ofEntry(), 1);
    String title = files.read(walks).lines().toList().getLast();
    assertTrue(
        title.matches("\\* To the \\[\\[file:\\.\\./a\\.org::\\*Oak tree]\\[oak tree]] +:walk:"));

    link(0);
    awaitMentions(ofEntry(), 0);
    note.assertFile(TREES.replace("the oak tree.", "the [[*Oak tree][oak tree]]."));
  }

  /** The identifier and the link are one step, in two files and in one. */
  @Test
  void aNewIdentifierIsWrittenWithTheLink() {
    open(BY_ID);
    selectOak(3);
    String identified =
        TREES.replace("* Oak tree\n", "* Oak tree\n:PROPERTIES:\n:ID:       " + NEW + "\n:END:\n");
    String linked = WALKS.replace("Oak Tree here", "[[id:" + NEW + "][Oak Tree]] here");

    link(1);
    HeadlessFx.waitUntil("a link", () -> ofEntry().shown().total() == 1);
    note.assertFile(identified);
    assertEquals(linked, files.read(walks));

    note.run(CommandId.UNDO);
    note.awaitFile(TREES);
    HeadlessFx.waitUntil("undone", () -> files.read(walks).equals(WALKS));
    note.run(CommandId.REDO);
    note.awaitFile(identified);
    HeadlessFx.waitUntil("made again", () -> files.read(walks).equals(linked));
    note.run(CommandId.UNDO);
    note.awaitFile(TREES);

    // The list may be the one of a moment when only one of the two files was read.
    HeadlessFx.waitUntil(
        "all mentions, of the entry without its identifier",
        () ->
            ofEntry()
                .mentions()
                .of()
                .flatMap(Mentioned.Target::entry)
                .filter(entry -> entry.ownProperty("ID").isEmpty())
                .filter(_ -> ofEntry().mentions().total() == 3)
                .isPresent());
    link(0);
    HeadlessFx.waitUntil("a link in the file", () -> ofEntry().shown().total() == 1);
    note.assertFile(identified.replace("the oak tree.", "the [[id:" + NEW + "][oak tree]]."));
    note.run(CommandId.UNDO);
    note.awaitFile(TREES);
    assertEquals(List.of(), note.banners());
  }

  @Test
  void whatCannotBeWrittenSaysWhy() {
    files.write("old.org_archive", "* Old\nthe oak tree\n");
    files.write(
        "log.org", "* Task\n:LOGBOOK:\n- Note \\\\\n  oak tree\n:END:\n* COMMENT Oak tree\n");
    Path fixed = files.write("zfixed.org", "* Fixed oak tree\n");
    assertTrue(fixed.toFile().setWritable(false));
    assumeTrue(!Files.isWritable(fixed), "the account writes to any file");
    open("");
    selectOak(7);

    Map<String, Mentioned.Row> rows =
        ofEntry().mentions().rows().stream()
            .collect(Collectors.toMap(row -> row.name() + "/" + row.place(), row -> row));
    assertEquals(
        List.of(MentionLink.Obstacle.COMMENTED, MentionLink.Obstacle.LOG),
        rows.values().stream()
            .flatMap(row -> row.obstacle().stream())
            .sorted(Comparator.reverseOrder())
            .toList());
    assertEquals(2, rows.values().stream().filter(row -> row.readOnly().isPresent()).count());
    assertEquals(3, NoteWindow.fx(() -> ofEntry().linkButtons().size()));
    assertEquals(7, NoteWindow.fx(() -> ofEntry().mentionButtons().size()));
    note.awaitSaid("read-only.archive");
    note.awaitSaid("read-only.protected");
    note.awaitSaid("mentions.in-log");
    note.awaitSaid("mentions.commented");
    Snapshots.save("mentions-obstacles", note.scene);
  }

  /** The identifier would have to go where nothing is written. */
  @Test
  void aTargetThatCannotGetAnIdentifierIsLinkedByItsTitle() {
    files.write("z.org_archive", "* Dead elm\n");
    files.write("b.org", "* Note\nthe dead elm\n");
    open(BY_ID);
    var entry =
        note.session
            .stateProperty()
            .get()
            .content()
            .outline(files.root().resolve("z.org_archive"))
            .orElseThrow()
            .entries()
            .getFirst();
    HeadlessFx.run(() -> note.workbench.backlinks().show(List.of(entry), Optional.empty(), false));
    awaitMentions(ofEntry(), 1);
    link(0);
    Path linked = files.root().resolve("b.org");
    HeadlessFx.waitUntil(
        "written",
        () ->
            files.read(linked).equals("* Note\nthe [[file:z.org_archive::*Dead elm][dead elm]]\n"));
  }

  @Test
  void aFileThatChangedMeanwhileIsLeftAlone() {
    open("");
    selectOak(3);
    files.edit(walks, "on the old", "on the very old");
    String now = files.read(walks);
    link(1);
    HeadlessFx.waitUntil("a banner", () -> !note.banners().isEmpty());
    assertEquals(now, files.read(walks));
  }

  @Test
  void textThatIsNotSavedComesFirst() {
    open("");
    note.edit("Oak tree");
    awaitMentions(ofEntry(), 3);
    note.replace("Strong", "Old");
    link(0);
    note.awaitSaid("mentions.save-first", "a.org");
    note.assertFile(TREES);
    link(1);
    HeadlessFx.waitUntil("a link elsewhere", () -> files.read(walks).contains("::*Oak tree]"));
  }

  @Test
  void nothingIsWrittenInADryRun() {
    open(BY_ID + "[safety]\ndry_run = true\n");
    selectOak(3);
    link(1);
    HeadlessFx.waitUntil(
        "the lines", () -> NoteWindow.fx(() -> note.window.sheets().openProperty().get()));
    note.assertFile(TREES);
    assertEquals(WALKS, files.read(walks));
  }

  /** Emacs takes one of the two files between the two writes. */
  @Test
  void aLinkWithoutItsIdentifierIsNeverWrittenAndHalfOfItIsSaid() {
    locked.set("walks.org");
    open(BY_ID);
    selectOak(3);
    link(1);
    Banner banner = note.awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals("The link was not made", banner.title());
    assertTrue(
        banner.text().startsWith("The identifier was added to a.org, and the link"), banner.text());
    assertEquals(WALKS, files.read(walks));
    assertTrue(files.read(note.file).contains(NEW.toString()));
    note.run(CommandId.UNDO);
    note.awaitFile(TREES);
  }

  @Test
  void halfOfAnUndoIsSaid() {
    open(BY_ID);
    selectOak(3);
    link(1);
    HeadlessFx.waitUntil("a link", () -> ofEntry().shown().total() == 1);
    String identified = files.read(note.file);
    locked.set("a.org");
    note.run(CommandId.UNDO);
    Banner banner = note.awaitBanner(Banner.Tone.UNCONFIRMED);
    assertEquals(note.messages.text("structure.half-undone.title"), banner.title());
    assertFalse(banner.text().contains("The entry"), banner.text());
    assertEquals(WALKS, files.read(walks));
    note.assertFile(identified);
  }

  @Test
  void theNextStartTellsOfAnIdentifierWithoutItsLink() throws Exception {
    Path trees = files.write("a.org", TREES);
    locked.set("walks.org");
    try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
      SettingsReader reader = new SettingsReader(Preferences.DEFAULTS);
      Workspace workspace =
          Workspace.open(
              new WorkspaceSettings(
                  List.of(files.root()), List.of("**/*.org"), List.of(), List.of(), 1 << 22),
              reader::syntax,
              thread);
      workspace.refresh().toCompletableFuture().join();
      WriteCoordinator coordinator =
          WriteCoordinator.open(
              workspace,
              files.data(),
              new Retention(30, 200),
              files.policy.apply(Preferences.DEFAULTS),
              thread);
      OperationRequests requests =
          new OperationRequests(Preferences.DEFAULTS, Clock.systemDefaultZone());
      assertInstanceOf(
          PairResult.HalfDone.class,
          coordinator
              .submitPair(
                  requests.onEntry(
                      new EnsureId(PropertyHolder.ENTRY, NEW.toString()),
                      trees,
                      reference(workspace, trees)),
                  requests.onEntry(new SetTitle("Woods"), walks, reference(workspace, walks)))
              .join());
      coordinator.shutDown().join();
    }
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]");
    var session = files.open();
    TestWorkspace.await(session, state -> !state.problems().isEmpty());
    assertEquals(
        List.of(SessionProblem.Kind.HALF_LINKED),
        HeadlessFx.call(() ->
            session.stateProperty().get().problems().stream().map(SessionProblem::kind).toList()));
  }

  private static EntryRef reference(Workspace workspace, Path file) {
    return EntryRef.captureByContent(
        ((OrgText) workspace.current().files().get(file).content()).document(), 0);
  }

  @Test
  void theNextMentionHasTheKeyboardOnceOneIsALink() {
    open("");
    selectOak(3);
    HeadlessFx.run(() -> ofEntry().linkButtons().get(1).requestFocus());
    link(1);
    awaitMentions(ofEntry(), 2);
    assertTrue(NoteWindow.fx(() -> ofEntry().linkButtons().get(1).isFocused()));
  }

  @Test
  void aLongListIsCut() {
    files.write("sub/walks.org", "oak tree\n".repeat(30));
    open("");
    selectOak(31);
    assertEquals(
        LinkPreferences.DEFAULTS.mentionsShown(),
        NoteWindow.fx(() -> ofEntry().mentionButtons().size()));
    assertTrue(note.says("11 more"));

    files.write("sub/walks.org", "the oak tree is ".repeat(3000) + "\n");
    files.refresh(note.session, walks);
    awaitMentions(ofEntry(), 1000);
    assertTrue(ofEntry().mentions().cut());
    assertTrue(note.says("1,000 places or more"));
    assertTrue(
        ofEntry().mentions().rows().stream().allMatch(row -> line(row).length() < 170),
        "a line is cut around the words");
  }

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void theListIsReadable(Messages.Language language) {
    files.write("log.org", "See [[file:a.org::*Oak tree]].\n* COMMENT Oak tree\n");
    open("", language);
    selectOak(4);
    Snapshots.save("mentions-" + language.name().toLowerCase(Locale.ROOT), note.scene);
  }
}
