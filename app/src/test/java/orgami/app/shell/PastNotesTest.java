package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.DeletedNotesSheet;
import orgami.app.history.PastView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.history.VersionId;
import orgami.engine.history.VersionsStory;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.sync.GitSync;

/** The deleted notes and the search in the past, in a window on a clone of the story. */
@ExtendWith(HeadlessFx.class)
class PastNotesTest {
  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private VersionsStory story;
  private TestWorkspace files;
  private ProcessStarter starter;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private String ui = "";
  private String more = "";

  /** The searches that never end by themselves. */
  private final List<Process> endless = new CopyOnWriteArrayList<>();

  @BeforeEach
  void prepare() throws IOException {
    story = new VersionsStory(Files.createDirectories(directory.resolve("story")));
    files = new TestWorkspace(Files.createDirectories(directory.resolve("app")));
    files.layout = Optional.empty();
    files.today = LocalDate.of(2026, 3, 10);
    files.clock = new SettableClock("2026-03-10T09:40:00", ZoneOffset.UTC);
    Path isolated = Files.createDirectories(directory.resolve("isolated"));
    starter = new TestRepositories(isolated, isolated.resolve("here"), "* Nothing\n").starter();
    files.history = where -> new GitProcess(starter, where, GitEnvironment.inherited());
  }

  @AfterEach
  void close() {
    letGo();
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    endless.forEach(Process::destroyForcibly);
    files.close();
    story.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(double width) {
    open(width, story.here);
  }

  private void open(double width, Path root) {
    files.preferences(
        "[ui]\n"
            + ui
            + "[notes]\nfile_id = false\nroots = [\"notes\"]\n[workspace]\nroots = ["
            + TestWorkspace.quoted(root)
            + "]\n"
            + more);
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
              new FakeSystemCalendar(),
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, width < 900 ? 640 : 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
  }

  private static <T> T fx(Callable<T> question) {
    return NoteWindow.fx(question);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(PastNotesTest::all))
        : Stream.of(node);
  }

  private Optional<DeletedNotesSheet> sheet() {
    return fx(() ->
        all(scene.getRoot())
            .filter(DeletedNotesSheet.class::isInstance)
            .map(DeletedNotesSheet.class::cast)
            .findFirst());
  }

  private List<String> texts(Node in, String type) {
    return fx(() ->
        all(in)
            .filter(node -> node.getStyleClass().contains(type) && NoteWindow.isInSight(node))
            .map(node -> ((Labeled) node).getText())
            .filter(text -> !text.isEmpty())
            .toList());
  }

  /** What the reader of the sheet has. */
  private String note() {
    return fx(() ->
        all(sheet().orElseThrow())
            .filter(orgami.app.editor.EditorControl.class::isInstance)
            .map(node -> ((orgami.app.editor.EditorControl) node).text())
            .findFirst()
            .orElse(""));
  }

  private void showDeleted() {
    run(CommandId.SHOW_DELETED_NOTES);
    awaitNote();
  }

  private void awaitNote() {
    HeadlessFx.waitUntil(
        "note", () -> sheet().isPresent() && !fx(() -> button("deleted.restore").isDisabled()));
    HeadlessFx.awaitLayout(scene);
  }

  private Button button(String key) {
    return all(sheet().orElseThrow())
        .filter(node -> node instanceof Button one && one.getText().equals(messages.text(key)))
        .map(Button.class::cast)
        .findFirst()
        .orElseThrow();
  }

  private void restore() {
    HeadlessFx.run(() -> button("deleted.restore").fire());
  }

  private String awaitRefusal() {
    HeadlessFx.waitUntil("refusal", () -> !texts(sheet().orElseThrow(), "refusal-text").isEmpty());
    HeadlessFx.awaitLayout(scene);
    return texts(sheet().orElseThrow(), "refusal-text").getFirst();
  }

  private Path lost() {
    return story.here.resolve("notes/lost.org");
  }

  /** What is in the folder, without what git has. */
  private List<String> onDisk() {
    try (Stream<Path> all = Files.walk(story.here)) {
      return all.filter(Files::isRegularFile)
          .filter(file -> !file.startsWith(story.here.resolve(".git")))
          .sorted()
          .map(file -> {
            try {
              return file + "\n" + Files.readString(file);
            } catch (IOException e) {
              throw new java.io.UncheckedIOException(e);
            }
          })
          .toList();
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private Node results() {
    return fx(() -> workbench.foundPage().node().lookup(".past-results"));
  }

  @SuppressWarnings("unchecked")
  private ListView<Object> pastList() {
    return (ListView<Object>) fx(() -> results().lookup(".past-list"));
  }

  private TextField field() {
    return workbench.foundPage().field();
  }

  /** Types words without waiting for what is found. */
  private void type(String words) {
    run(CommandId.SEARCH);
    run(CommandId.SEARCH_PAST);
    HeadlessFx.run(() -> {
      field().setText(words);
      field().end();
    });
  }

  private void search(String words) {
    type(words);
    HeadlessFx.waitUntil("results", Duration.ofSeconds(30), workbench.foundPage()::isReady);
    HeadlessFx.awaitLayout(scene);
  }

  private String message() {
    List<String> said = texts(results(), "message-title");
    return said.isEmpty() ? "" : said.getFirst();
  }

  private PastView past() {
    return workbench.notes().past();
  }

  private void awaitVersion(int commit) {
    HeadlessFx.waitUntil(
        "version",
        () ->
            fx(() -> past().shownProperty().get())
                .filter(version ->
                    version.id() instanceof VersionId.Commit(String id, _)
                        && id.equals(story.id(commit)))
                .isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  // --- The deleted notes -------------------------------------------------------

  @Test
  void aNoteDeletedOnTheOtherCloneIsListedShownAndRestored() throws IOException {
    open(1000);
    assertFalse(Files.exists(lost()));
    showDeleted();
    assertEquals(List.of("notes/lost.org"), texts(sheet().orElseThrow(), "backup-time"));
    assertEquals(
        List.of(messages.text("deleted.when", "5 Mar 2026, 9:00")),
        texts(sheet().orElseThrow(), "backup-detail"));
    assertEquals(VersionsStory.LOST, note());
    restore();
    HeadlessFx.waitUntil("closed", () -> sheet().isEmpty());
    assertEquals(VersionsStory.LOST, Files.readString(lost()));
    HeadlessFx.waitUntil(
        "opened",
        () ->
            fx(() -> workbench.wikiView().getScene() != null)
                && fx(() -> workbench.wikiView().file()).equals(Optional.of(lost())));
  }

  @Test
  void anIdentifierThatAnotherNoteHasByNowIsSaidBesideTheDeletedNote() throws IOException {
    String entry = "* Moved\n:PROPERTIES:\n:ID: moved-one\n:END:\n";
    // Little of it goes to the other note, else git takes that one for the same.
    String old = entry + "Some words that go.\n".repeat(20);
    VersionsStory.write(story.here, "notes/old.org", old);
    story.commit(story.here, VersionsStory.at(5, 8), "one");
    Files.delete(story.here.resolve("notes/old.org"));
    VersionsStory.write(story.here, "notes/kept.org", entry);
    story.commit(story.here, VersionsStory.at(5, 9), "moved");
    open(1000);
    showDeleted();
    assertEquals(old, note());
    String said = String.join("\n", texts(sheet().orElseThrow(), "deleted-about"));
    assertTrue(
        said.contains(messages.text("restore.identifier-elsewhere", "notes/kept.org")), said);
    // The other one has none.
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.waitUntil("the other one", () -> note().equals(VersionsStory.LOST));
    assertFalse(
        String.join("\n", texts(sheet().orElseThrow(), "deleted-about")).contains("kept.org"));
  }

  @Test
  void theLastDeletedNoteComesFirst() throws IOException {
    Files.delete(story.here.resolve("notes/again.org"));
    story.commit(story.here, VersionsStory.at(5, 8), "less");
    open(1000);
    showDeleted();
    assertEquals(
        List.of("notes/again.org", "notes/lost.org"), texts(sheet().orElseThrow(), "backup-time"));
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.waitUntil("the other one", () -> note().equals(VersionsStory.LOST));
    assertFalse(texts(sheet().orElseThrow(), "deleted-about").isEmpty());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> sheet().isEmpty());
  }

  @ParameterizedTest
  @CsvSource({"notes/lost.org", "notes/Lost.org"})
  void aTakenNameIsRefusedAndLeftAsItIs(String name) throws IOException {
    open(1000);
    showDeleted();
    VersionsStory.write(story.here, name, "* Mine\n");
    List<String> before = onDisk();
    restore();
    assertEquals(messages.text("deleted.refused.taken", "notes/lost.org"), awaitRefusal());
    assertEquals(before, onDisk());
    assertEquals(VersionsStory.LOST, note());
  }

  @Test
  void aFolderThatIsGoneIsNamed() throws IOException {
    VersionsStory.write(story.here, "notes/old/one.org", "* One\n");
    story.commit(story.here, VersionsStory.at(5, 8), "one");
    Files.delete(story.here.resolve("notes/old/one.org"));
    Files.delete(story.here.resolve("notes/old"));
    story.commit(story.here, VersionsStory.at(5, 9), "none");
    open(1000);
    showDeleted();
    restore();
    assertEquals(messages.text("deleted.refused.folder", "notes/old"), awaitRefusal());
    assertFalse(Files.exists(story.here.resolve("notes/old")));
  }

  @ParameterizedTest
  @CsvSource({"'* No end', deleted.refused.no-newline", "'', deleted.refused.empty"})
  void aNoteThatCannotBeWrittenAsItWasIsNotWritten(String text, String key) throws IOException {
    VersionsStory.write(story.here, "notes/odd.org", text);
    story.commit(story.here, VersionsStory.at(5, 8), "odd");
    Files.delete(story.here.resolve("notes/odd.org"));
    story.commit(story.here, VersionsStory.at(5, 9), "none");
    open(1000);
    List<String> before = onDisk();
    showDeleted();
    restore();
    assertEquals(messages.text(key), awaitRefusal());
    assertEquals(before, onDisk());
  }

  @Test
  void aDryRunSaysWhatItWouldMakeAndMakesNothing() {
    more = "[safety]\ndry_run = true\n";
    open(1000);
    List<String> before = onDisk();
    showDeleted();
    restore();
    String said = awaitRefusal();
    assertTrue(said.contains(messages.text("write.dry-run.title")), said);
    assertTrue(said.contains(messages.text("deleted.rehearsed", "notes/lost.org")), said);
    assertTrue(
        said.contains(messages.text("write.dry-run.lines", "notes/lost.org", "3", "0")), said);
    assertEquals(before, onDisk());
  }

  @Test
  void aNoteIsNotRestoredWhileASynchronisationRuns() throws IOException {
    holdCommits();
    files.git = new GitSync(starter, GitSync.Limits.DEFAULT);
    more =
        // On demand: a version made by itself holds no write, and the Sync that is asked does.
        "[git]\nenabled = true\ncommit = \"manual\"\nsync = \"manual\"\ncommit_message = \"x\"\nrepository = "
            + TestWorkspace.quoted(story.here)
            + "\n";
    VersionsStory.write(story.here, "notes/new.org", "* New\n");
    open(1000);
    showDeleted();
    HeadlessFx.run(session::synchronise);
    HeadlessFx.waitUntil("git waits", () -> Files.exists(directory.resolve("held")));
    restore();
    assertEquals(messages.text("write.blocked.synchronising"), awaitRefusal());
    assertFalse(Files.exists(lost()));
    letGo();
    HeadlessFx.waitUntil("end", () -> session.syncProperty().get().running().isEmpty());
    restore();
    HeadlessFx.waitUntil("made", () -> Files.exists(lost()));
  }

  private void holdCommits() throws IOException {
    Path hook = story.here.resolve(".git/hooks/pre-commit");
    Files.createDirectories(hook.getParent());
    Files.writeString(
        hook,
        "#!/bin/sh\ntouch '"
            + directory.resolve("held")
            + "'\ni=0\nwhile [ ! -e '"
            + directory.resolve("go")
            + "' ] && [ $i -lt 900 ]; do sleep 0.05; i=$((i+1)); done\n",
        StandardCharsets.UTF_8);
    assertTrue(hook.toFile().setExecutable(true));
  }

  private void letGo() {
    files.write(directory.resolve("go"), new byte[0]);
  }

  // --- The kind Past ------------------------------------------------------------

  @Test
  void aWordThatNoNoteHoldsAnyMoreIsFoundAndOpensItsVersion() {
    open(1000);
    search(VersionsStory.WORD);
    // Taken out by the 9th commit, put in by the 3rd one.
    assertEquals(List.of("5 Mar 2026", "3 Mar 2026"), sortedAsShown(texts(results(), "past-date")));
    assertEquals(2, fx(() -> pastList().getItems().size()));
    assertEquals(List.of(VersionsStory.WORD, VersionsStory.WORD), texts(results(), "past-word"));
    HeadlessFx.run(() -> field().requestFocus());
    HeadlessFx.type(KeyCode.ENTER);
    // The commit before the 9th one did not change the note: its version is that of the 3rd one.
    awaitVersion(3);
    assertEquals(VersionsStory.GARDEN_WITH_PASSAGE, fx(() -> past().reader().text()));
    assertEquals(
        VersionsStory.GARDEN_WITH_PASSAGE.indexOf(VersionsStory.PASSAGE)
            + VersionsStory.PASSAGE.length(),
        fx(() -> past().reader().caretInFile()));
  }

  private static List<String> sortedAsShown(List<String> dates) {
    return dates.stream().distinct().toList();
  }

  /** The words are in a version that is neither the last one nor the only one with them. */
  @Test
  void aResultOpensItsOwnVersion() throws IOException {
    for (int i = 0; i < 3; i++) {
      VersionsStory.write(
          story.here, "notes/garden.org", VersionsStory.GARDEN + "gate ".repeat(i + 1) + "\n");
      story.commit(story.here, VersionsStory.at(5 + i, 8), "gate");
    }
    open(1000);
    search("gate");
    HeadlessFx.run(() -> field().requestFocus());
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("version", () -> fx(() -> past().shownProperty().get()).isPresent());
    HeadlessFx.awaitLayout(scene);
    assertEquals(VersionsStory.GARDEN + "gate gate \n", fx(() -> past().reader().text()));
  }

  @Test
  void aRenamedNoteIsOpenedUnderTheNameItHasNow() {
    open(1000);
    search("Then the gate");
    HeadlessFx.run(() -> field().requestFocus());
    HeadlessFx.type(KeyCode.ENTER);
    awaitVersion(1);
    assertEquals(
        Optional.of(story.here.resolve("notes/project.org")),
        fx(() -> past().noteProperty().get()));
  }

  @Test
  void aResultInANoteThatIsGoneIsShownAsADeletedNote() throws IOException {
    open(1000);
    search("will not stay");
    HeadlessFx.run(() -> field().requestFocus());
    HeadlessFx.type(KeyCode.ENTER);
    awaitNote();
    assertEquals(VersionsStory.LOST, note());
    assertEquals(
        List.of(messages.text("deleted.shown.before", "5 Mar 2026, 9:00")),
        texts(sheet().orElseThrow(), "deleted-about"));
    restore();
    HeadlessFx.waitUntil("closed", () -> sheet().isEmpty());
    assertEquals(VersionsStory.LOST, Files.readString(lost()));
  }

  /** Has the searches run for ever; everything else is asked of git. */
  private void withEndlessSearch() {
    ProcessStarter real = starter;
    starter =
        description -> {
          if (description.command().stream().noneMatch(word -> word.startsWith("-S"))) {
            return real.start(description);
          }
          Process process = new ProcessBuilder("sleep", "60").start();
          endless.add(process);
          return process;
        };
  }

  private void awaitSearch(int count) {
    HeadlessFx.waitUntil("search " + count, () -> endless.size() == count);
  }

  private void awaitEnd(int index) {
    // Well before the search would have ended by itself, after ten seconds.
    HeadlessFx.waitUntil("git ended", Duration.ofSeconds(4), () -> !endless.get(index).isAlive());
  }

  @Test
  void aSearchEndsWhenThePageIsLeftAndWhenAnotherOneBegins() {
    withEndlessSearch();
    open(1000);
    type("one");
    awaitSearch(1);
    assertTrue(endless.getFirst().isAlive());
    type("another");
    awaitSearch(2);
    awaitEnd(0);
    run(CommandId.SEARCH_NOTES);
    awaitEnd(1);
    run(CommandId.SEARCH_PAST);
    awaitSearch(3);
    assertTrue(endless.get(2).isAlive());
    run(CommandId.SHOW_AGENDA);
    awaitEnd(2);
    assertEquals(3, endless.size());
    run(CommandId.SEARCH);
    run(CommandId.SEARCH_PAST);
    HeadlessFx.run(() -> field().setText("third"));
    awaitSearch(4);
    HeadlessFx.run(window.stage()::hide);
    awaitEnd(3);
  }

  @Test
  void theFirstResultsAreAllThatIsShownOfMany() throws IOException {
    withManyVersions();
    open(1000);
    search("gate");
    assertEquals(20, fx(() -> pastList().getItems().size()));
    assertEquals(List.of(messages.count("past.limit.count", 20)), texts(results(), "past-limit"));
  }

  private void withManyVersions() throws IOException {
    more = "[history]\nsearch_results = 20\n";
    for (int i = 0; i < 22; i++) {
      VersionsStory.write(
          story.here,
          "notes/garden.org",
          VersionsStory.GARDEN + "A gate to the lane.\n".repeat(i + 1));
      story.commit(story.here, VersionsStory.at(4, 10).plusSeconds(i * 60L), "gate");
    }
  }

  @Test
  void aLongSearchSaysThatItWasStopped() {
    withEndlessSearch();
    more = "[search]\nignore_accents = true\n";
    open(1000);
    search("shed");
    assertEquals(
        List.of(messages.count("past.limit.time", 10) + " " + messages.text("past.limit.accents")),
        texts(results(), "past-limit"));
  }

  @Test
  void withoutARepositoryNothingIsLookedFor() {
    files.write("notes/a.org", "* The shed\n");
    open(1000, files.root());
    search("shed");
    assertEquals(messages.text("past.none.no-repository"), message());
    run(CommandId.SHOW_DELETED_NOTES);
    HeadlessFx.waitUntil(
        "said",
        () ->
            texts(sheet().orElseThrow(), "message-title")
                .equals(List.of(messages.text("past.none.no-repository"))));
  }

  @Test
  void withoutGitNothingIsLookedFor() {
    starter =
        _ -> {
          throw new IOException("no git in this test");
        };
    open(1000);
    search("shed");
    assertEquals(messages.text("past.none.no-git"), message());
  }

  /** What the search language would refuse is looked for all the same. */
  @Test
  void theWordsAreNoQuery() {
    open(1000);
    search("(shed");
    assertEquals(messages.text("past.none"), message());
    assertTrue(
        fx(() -> scene.getRoot().lookupAll(".query-problem").stream().noneMatch(Node::isVisible)));
    assertTrue(fx(() -> window.commands().get(CommandId.SAVE_SEARCH).disabled().get()));
    run(CommandId.SEARCH_ALL);
    HeadlessFx.waitUntil(
        "problem",
        () ->
            fx(() ->
                scene.getRoot().lookupAll(".query-problem").stream().anyMatch(Node::isVisible)));
  }

  // --- To be looked at -----------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) throws IOException {
    messages = Messages.load(language);
    withManyVersions();
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      open(width);
      showDeleted();
      Snapshots.save("deleted-notes" + end, scene);
      VersionsStory.write(story.here, "notes/lost.org", "* Mine\n");
      restore();
      awaitRefusal();
      Snapshots.save("deleted-notes-refused" + end, scene);
      Files.delete(lost());
      HeadlessFx.type(KeyCode.ESCAPE);
      search("the");
      HeadlessFx.run(() -> field().requestFocus());
      HeadlessFx.type(KeyCode.DOWN);
      Snapshots.save("search-past-limit" + end, scene);
      search(VersionsStory.WORD);
      Snapshots.save("search-past" + end, scene);
      search("");
      Snapshots.save("search-past-empty" + end, scene);
      HeadlessFx.run(window.stage()::hide);
    }
  }

  @ParameterizedTest
  @CsvSource({"light", "dark"})
  void nothingIsWorseThanRecorded(String theme) {
    ui = "theme = \"" + theme + "\"\n";
    open(1000);
    AccessibilityAudit audit = new AccessibilityAudit();
    search(VersionsStory.WORD);
    // The field and the kinds are those of the other kinds, which FoundPageTest looks at.
    Node results = results();
    HeadlessFx.run(() -> audit.readNames("search page, past", results));
    audit.measure("search page, past", scene, () -> results);
    showDeleted();
    Node sheet = sheet().orElseThrow();
    HeadlessFx.run(() -> audit.readNames("deleted notes", sheet));
    audit.measure("deleted notes", scene, () -> sheet);
    audit.walk("deleted notes", scene, () -> sheet);
    AccessibilityBaseline.check("past-notes-" + theme, audit);
  }
}
