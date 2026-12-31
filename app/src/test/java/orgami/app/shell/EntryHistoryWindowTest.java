package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;
import static orgami.engine.history.VersionsStory.at;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.history.ChangeMarks;
import orgami.app.history.EntryHistoryPane;
import orgami.app.history.PastView;
import orgami.app.history.VersionSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.history.TextAge;
import orgami.engine.history.VersionId;
import orgami.engine.history.VersionsStory;
import orgami.engine.sync.Repositories;
import orgami.orgcore.text.SourceText;

/** The history of an entry and the age of the text, in the window, from a known past. */
@ExtendWith(HeadlessFx.class)
class EntryHistoryWindowTest {
  private static final String CALLED = "* DONE Water the plants\n* DONE Call the plumber\n";
  private static final String NOW = CALLED + "* TODO Buy seeds\n";
  private static final LocalDate TODAY = VersionsStory.FIRST_DAY.plusDays(20);

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Repositories repositories;
  private VersionsStory story;
  private Path here;
  private Path agenda;
  private WindowState state = WindowState.DEFAULT;
  private NoteWindow window;

  /** What was started to read versions, and with what. */
  private final List<Process> processes = new CopyOnWriteArrayList<>();

  private final List<List<String>> commands = new CopyOnWriteArrayList<>();

  /** Whether what lists versions gives nothing and never ends. */
  private volatile boolean hangs;

  @BeforeEach
  void prepare() throws Exception {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock(TODAY + "T12:00:00", ZoneOffset.UTC);
    repositories = Repositories.empty(Files.createDirectories(directory.resolve("own")));
    story = new VersionsStory(Files.createDirectories(directory.resolve("told")));
    here = story.here;
    agenda = here.resolve("agenda.org");
    files.history = where -> new GitProcess(starter(), where, GitEnvironment.inherited());
  }

  private ProcessStarter starter() {
    return builder -> {
      List<String> command = List.copyOf(builder.command());
      commands.add(command);
      Process process =
          repositories.startAny(
              hangs && command.contains("log") ? builder.command("sleep", "600") : builder);
      processes.add(process);
      return process;
    };
  }

  @AfterEach
  void close() {
    if (window != null) {
      window.close();
    }
    processes.forEach(Process::destroy);
    files.close();
    story.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(Path root, Path note) {
    files.preferences(
        "[notes]\nfile_id = false\n[editor]\nautosave_seconds = 0\n[history]\nentry_versions = 50\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(root)
            + "]"
            + EntryWindow.ALL);
    window = new NoteWindow(files, note, messages, state);
  }

  private void open() {
    open(here, agenda);
  }

  private void openNote(Path note) {
    HeadlessFx.run(() -> window.workbench.editWhole(note, () -> {}));
    HeadlessFx.waitUntil("note", Duration.ofSeconds(15), () -> window.isEditing());
    settle();
  }

  private void settle() {
    HeadlessFx.awaitLayout(window.scene);
    HeadlessFx.awaitLayout(window.scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.window.commands().get(id).disabled().get());
    HeadlessFx.run(window.window.commands().get(id)::run);
    settle();
  }

  private EntryHistoryActions history() {
    return window.workbench.entryHistory();
  }

  private EntryHistoryPane pane() {
    return history().pane();
  }

  private PastView past() {
    return window.workbench.notes().past();
  }

  /** Shows the history of what is selected, all that is read at once. */
  private void show() {
    run(CommandId.SHOW_ENTRY_HISTORY);
    awaitLines();
  }

  private void awaitLines() {
    HeadlessFx.waitUntil("the walk", () -> !said().equals(messages.text("history.entry.reading")));
    settle();
  }

  private String said() {
    return fx(() ->
        pane().lookupAll(".inspector-faint").stream()
            .filter(node -> node.getParent().getStyleClass().contains("entry-history-lines"))
            .filter(Node::isVisible)
            .map(node -> ((Label) node).getText())
            .collect(Collectors.joining()));
  }

  private List<Button> buttons() {
    return fx(() ->
        NoteWindow.all(pane())
            .filter(node -> node.getStyleClass().contains("backlink"))
            .map(Button.class::cast)
            .toList());
  }

  private Button more() {
    return fx(() ->
        NoteWindow.all(pane())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> messages.text("history.entry.more").equals(button.getText()))
            .findFirst()
            .orElseThrow());
  }

  /** The lines as they are read: what, then when. */
  private List<String> lines() {
    return fx(() ->
        buttons().stream()
            .map(button ->
                NoteWindow.all(button)
                    .filter(node ->
                        node.getStyleClass().contains("backlink-name")
                            || node.getStyleClass().contains("inspector-faint"))
                    .map(node -> ((Label) node).getText())
                    .collect(Collectors.joining(" | ")))
            .toList());
  }

  private List<String> commits() {
    return fx(() ->
        pane().lines().stream()
            .map(line -> line.version().id() instanceof VersionId.Commit one ? one.id() : "now")
            .toList());
  }

  private void follow(int line) {
    HeadlessFx.run(() -> buttons().get(line).fire());
  }

  /** The text of the version in sight, once it is the one of a commit. */
  private String version(String commit) {
    HeadlessFx.waitUntil(
        "version",
        () ->
            past()
                .shownProperty()
                .get()
                .filter(one -> one.id() instanceof VersionId.Commit id && id.id().equals(commit))
                .isPresent());
    settle();
    return fx(() -> past().reader().control().text());
  }

  private String lineAtTheCaret() {
    return fx(() -> {
      var control = past().reader().control();
      return control.document().line(control.selection().caret().line());
    });
  }

  private boolean isGitRunning() {
    return processes.stream().anyMatch(Process::isAlive);
  }

  // --- The history of an entry ------------------------------------------------

  @Test
  void theEventsOfTheStoryAreListedAndEachOpensItsVersion() {
    open();
    window.select("Water the plants");
    show();

    assertEquals(List.of(story.id(2), story.id(1)), commits());
    assertEquals(2, lines().size());
    assertTrue(lines().get(0).startsWith("TODO → DONE | "), lines().toString());
    assertTrue(lines().get(1).startsWith("Made | "), lines().toString());
    assertTrue(lines().stream().allMatch(line -> line.contains("There")), lines().toString());
    assertEquals("", said());

    follow(1);
    assertEquals(VersionsStory.AGENDA, version(story.id(1)));
    assertEquals("* TODO Water the plants", lineAtTheCaret());
    follow(0);
    assertEquals(VersionsStory.AGENDA.replace("TODO Water", "DONE Water"), version(story.id(2)));
    assertEquals("* DONE Water the plants", lineAtTheCaret());
    HeadlessFx.waitUntil(
        "its change", () -> !past().reader().control().marks().at(0).labels().isEmpty());
    assertTrue(fx(() -> history().isShown()), "the lines stay beside the version");
  }

  @Test
  void anotherEntryAndTheOriginOfThisMachine() {
    open();
    window.select("Call the plumber");
    show();
    assertEquals(List.of(story.id(11), story.id(1)), commits());
    assertTrue(lines().getFirst().contains("this machine"), lines().toString());

    // What was told is not about another entry.
    window.select("Buy seeds");
    HeadlessFx.waitUntil("form", () -> !history().isShown());
    show();
    assertEquals(List.of(story.id(11)), commits());
  }

  @Test
  void whatOneCommitDidIsOneLine() throws Exception {
    VersionsStory.write(
        here,
        "agenda.org",
        NOW.replace(
            "* TODO Buy seeds\n",
            "* DONE [#A] Buy seeds :shop:\nCLOSED: [2026-03-07 Sat 09:00]\n"));
    String done = story.commit(here, at(5, 9), "bought");
    open();
    window.select("Buy seeds");
    show();

    assertEquals(List.of(done, story.id(11)), commits());
    String line = lines().getFirst();
    assertTrue(line.contains("TODO → DONE") && line.contains("shop"), line);
    assertFalse(line.contains("\n"), line);
  }

  @Test
  void anEntryIsFollowedIntoTheNoteThatItCameFrom() throws Exception {
    String seeds = "* TODO Buy seeds\n:PROPERTIES:\n:ID: seeds\n:END:\n";
    VersionsStory.write(here, "agenda.org", CALLED + seeds);
    story.commit(here, at(5, 8), "named");
    VersionsStory.write(here, "agenda.org", CALLED);
    VersionsStory.write(here, "notes/project.org", project() + seeds);
    String moved = story.commit(here, at(5, 9), "moved");
    open();
    window.select("Buy seeds");
    show();

    assertEquals(List.of(moved, story.id(11)), commits());
    assertTrue(lines().getFirst().startsWith("Moved from the file agenda.org"), lines().toString());
    follow(1);
    assertEquals(NOW, version(story.id(11)));
    assertEquals("* TODO Buy seeds", lineAtTheCaret());
    assertEquals(agenda, fx(() -> window.editor().passage().orElseThrow().path()));
  }

  private String project() throws Exception {
    return Files.readString(here.resolve("notes/project.org"));
  }

  @Test
  void aVersionOfANoteThatIsNotThereIsInASheet() throws Exception {
    String water = "* DONE Water the plants\n:PROPERTIES:\n:ID: water\n:END:\n";
    VersionsStory.write(here, "agenda.org", water);
    story.commit(here, at(5, 8), "named");
    VersionsStory.write(here, "notes/project.org", project() + water);
    Files.delete(agenda);
    String moved = story.commit(here, at(5, 9), "no agenda");
    open(here, here.resolve("notes/project.org"));
    window.select("Water the plants");
    show();
    assertEquals(moved, commits().getFirst());
    assertEquals(3, commits().size(), lines().toString());

    follow(2);
    HeadlessFx.waitUntil(
        "sheet",
        () ->
            NoteWindow.all(window.scene.getRoot())
                .filter(VersionSheet.class::isInstance)
                .map(VersionSheet.class::cast)
                .anyMatch(sheet -> sheet.reader().control().text().equals(VersionsStory.AGENDA)));
  }

  @Test
  void whatIsTypedIsNotCommittedAndOpensTheNoteAsItIs() {
    open();
    openNote(agenda);
    window.replace("TODO Buy", "DONE Buy");
    show();

    assertEquals(List.of("now", story.id(11)), commits());
    assertEquals("TODO → DONE | Not committed yet", lines().getFirst());
    follow(1);
    assertEquals(NOW, version(story.id(11)));
    follow(0);
    HeadlessFx.waitUntil("today", () -> !past().pastProperty().get());
    settle();
    assertTrue(window.text().contains("DONE Buy"));
    assertEquals(2, window.caret().line());
  }

  @Test
  void theHistoryIsReadAgainOnceTheFileIsSaved() throws Exception {
    open();
    window.select("Buy seeds");
    show();
    assertEquals(1, commits().size());
    VersionsStory.write(here, "agenda.org", NOW.replace("TODO Buy", "DONE Buy"));
    HeadlessFx.run(window.session::refresh);
    HeadlessFx.waitUntil("again", () -> pane().lines().size() == 2);
    assertEquals("now", commits().getFirst());

    // The entry is gone from the note.
    VersionsStory.write(here, "agenda.org", CALLED);
    HeadlessFx.run(window.session::refresh);
    HeadlessFx.waitUntil("gone", () -> !history().isShown());
  }

  @Test
  void itGoesOnWhereItStopped() throws Exception {
    for (int i = 0; i < 70; i++) {
      VersionsStory.write(here, "agenda.org", NOW + "- " + i + "\n");
      story.commit(here, at(6, 0).plusSeconds(60L * i), "more");
    }
    open();
    window.select("Buy seeds");
    show();
    int first = lines().size();
    assertTrue(first >= 49 && first < 70, "" + first);
    assertTrue(fx(() -> more().isVisible()));
    String newest = commits().getFirst();

    HeadlessFx.run(() -> more().requestFocus());
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.waitUntil("the end", () -> pane().lines().size() == 71);
    awaitLines();
    assertFalse(fx(() -> more().isVisible()));
    assertEquals(newest, commits().getFirst());
    assertEquals(story.id(11), commits().getLast());
    assertTrue(fx(() -> buttons().get(first).isFocused()), "the first of the new lines");
    HeadlessFx.waitUntil("no git waits", () -> !isGitRunning());

    // Read again, it goes as far back as it was asked for.
    VersionsStory.write(here, "agenda.org", NOW + "- the last\n");
    HeadlessFx.run(window.session::refresh);
    HeadlessFx.waitUntil("read again", () -> commits().getFirst().equals("now"));
    awaitLines();
    assertEquals(story.id(11), commits().getLast());
    assertEquals(72, lines().size());
  }

  @Test
  void whatWalksEndsWithThePane() {
    open();
    window.select("Buy seeds");
    HeadlessFx.waitUntil("nothing runs", () -> !isGitRunning());
    hangs = true;
    run(CommandId.SHOW_ENTRY_HISTORY);
    HeadlessFx.waitUntil("a walk", this::isGitRunning);
    // Escape takes the pane away, and what reads for it ends.
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed by Escape", () -> !history().isShown() && !isGitRunning());

    run(CommandId.SHOW_ENTRY_HISTORY);
    HeadlessFx.waitUntil("a walk", this::isGitRunning);
    window.select("Call the plumber");
    HeadlessFx.waitUntil("closed by another entry", () -> !isGitRunning());

    run(CommandId.SHOW_ENTRY_HISTORY);
    HeadlessFx.waitUntil("a walk", this::isGitRunning);
    run(CommandId.TOGGLE_INSPECTOR);
    HeadlessFx.waitUntil("closed with the inspector", () -> !isGitRunning());

    run(CommandId.SHOW_ENTRY_HISTORY);
    HeadlessFx.waitUntil("a walk", this::isGitRunning);
    HeadlessFx.run(window.window.stage()::hide);
    HeadlessFx.waitUntil("closed with the window", () -> !isGitRunning());
  }

  @Test
  void withoutARepositoryItSaysSo() {
    Path note = files.write("a.org", "* One\nText.\n");
    open(files.root(), note);
    window.select("One");
    show();
    assertEquals(messages.text("history.entry.no-repository"), said());
    assertEquals(List.of(), lines());

    openNote(note);
    HeadlessFx.waitUntil("the reason", () -> reason(CommandId.TOGGLE_TEXT_AGE).isPresent());
    assertEquals(
        messages.text("palette.reason.age-no-repository"),
        reason(CommandId.TOGGLE_TEXT_AGE).orElseThrow());
  }

  private Optional<String> reason(CommandId id) {
    return fx(() -> window.window.commands().get(id).disabledReason());
  }

  // --- The age of the text ----------------------------------------------------

  private List<String> ages() {
    return fx(() -> {
      var control = window.control();
      List<String> ages = new ArrayList<>();
      for (int line = 0; line < control.document().lineCount(); line++) {
        ages.add(control.ageOf(line).map(age -> age.id()).orElse("none"));
      }
      return ages;
    });
  }

  private void awaitAges() {
    HeadlessFx.waitUntil("ages", () -> window.control().ageOf(0).isPresent());
    settle();
  }

  /** What the engine says of each line; the last line of the editor is as old as that before it. */
  private List<String> expected(Path note, String text) throws Exception {
    List<String> ages = new ArrayList<>();
    for (TextAge.Stretch stretch :
        TextAge.of(story.open(here), note, SourceText.of(text)).stretches()) {
      for (int i = 0; i < stretch.count(); i++) {
        ages.add(stretch.age().map(age -> age.commit()).orElse(""));
      }
    }
    ages.add(ages.getLast());
    return ages;
  }

  private static String whole(NoteWindow window, int line) {
    return fx(() -> window.control().ageOf(line).orElseThrow().whole());
  }

  @Test
  void theAgesAreThoseOfTheStory() throws Exception {
    open();
    openNote(agenda);
    assertEquals(List.of("none", "none", "none", "none"), ages(), "off at first");
    run(CommandId.TOGGLE_TEXT_AGE);
    awaitAges();
    assertEquals(expected(agenda, NOW), ages());
    assertEquals(List.of(story.id(2), story.id(11), story.id(11), story.id(11)), ages());
    assertEquals("2 weeks", fx(() -> window.control().ageOf(0).orElseThrow().text()));
    assertTrue(whole(window, 0).contains("There"), whole(window, 0));
    assertTrue(whole(window, 1).contains("this machine"), whole(window, 1));

    Path garden = here.resolve("notes/garden.org");
    openNote(garden);
    awaitAges();
    HeadlessFx.waitUntil("ages of the other note", () -> ages().contains(story.id(1)));
    assertEquals(expected(garden, VersionsStory.GARDEN), ages());

    run(CommandId.TOGGLE_TEXT_AGE);
    assertEquals("none", ages().getFirst());
  }

  @Test
  void aKeyAsksGitForNothingAndWhatIsTypedIsNotCommitted() throws Exception {
    open();
    openNote(agenda);
    run(CommandId.TOGGLE_TEXT_AGE);
    awaitAges();
    HeadlessFx.waitUntil("nothing runs", () -> !isGitRunning());
    settle();
    int asked = commands.size();

    HeadlessFx.run(() -> window.control().moveTo(new orgami.app.editor.text.TextPoint(1, 10)));
    window.typeKeys("x");
    assertEquals(List.of(story.id(2), "", story.id(11), story.id(11)), ages());
    assertEquals("not committed yet", fx(() -> window.control().ageOf(1).orElseThrow().text()));
    window.typeKeys("yz");
    settle();
    assertEquals(asked, commands.size(), "no key asks git");

    run(CommandId.SAVE);
    window.awaitSaved();
    HeadlessFx.waitUntil("asked again", () -> commands.size() > asked);
    HeadlessFx.waitUntil("nothing runs", () -> !isGitRunning());
    settle();
    assertEquals(List.of(story.id(2), "", story.id(11), story.id(11)), ages());

    // Another program makes a commit; the window comes to the front, which no other window without
    // a screen lets it do.
    String committed = story.commit(here, at(6, 9), "typed");
    HeadlessFx.run(window.session::refresh);
    HeadlessFx.run(window.workbench.notes()::cameToTheFront);
    HeadlessFx.waitUntil("the new commit", () -> ages().contains(committed));
    assertEquals(List.of(story.id(2), committed, story.id(11), story.id(11)), ages());
  }

  @Test
  void whatIsUndoneHasItsAgeAgain() {
    open();
    openNote(agenda);
    run(CommandId.TOGGLE_TEXT_AGE);
    awaitAges();
    List<String> before = ages();
    window.replace("Water", "Wash");
    assertEquals("", ages().getFirst());
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> ages().equals(before));
  }

  @Test
  void theMarginIsKeptWithTheWindowAndNotForThePast() {
    open();
    openNote(agenda);
    run(CommandId.TOGGLE_TEXT_AGE);
    awaitAges();
    assertTrue(fx(() -> window.window.state()).textAge());
    WindowState kept = fx(() -> window.window.state());
    run(CommandId.SHOW_ENTRY_HISTORY);
    awaitLines();
    follow(fx(() -> pane().lines().size()) - 1);
    version(story.id(1));
    assertEquals(
        messages.text("palette.reason.age-past"), reason(CommandId.TOGGLE_TEXT_AGE).orElseThrow());
    window.close();

    state = kept;
    open();
    openNote(agenda);
    awaitAges();
    assertEquals(story.id(2), ages().getFirst());
  }

  // --- Looks ------------------------------------------------------------------

  /** An entry with several events, and a note whose lines have several ages and changes. */
  private void tellMore() throws Exception {
    String text =
        CALLED
            + "* TODO [#B] Buy seeds :garden:\nDEADLINE: <2026-03-24 Tue>\n"
            + "Beans, peas and two sorts of lettuce for the north bed.\n"
            + "The shop closes at noon on Saturdays.\n";
    VersionsStory.write(here, "agenda.org", text);
    story.commit(here, at(6, 9), "seeds");
    text = text.replace("<2026-03-24 Tue>", "<2026-03-27 Fri>").replace("noon", "eleven");
    VersionsStory.write(here, "agenda.org", text);
    story.commit(here, at(18, 9), "later");
    text = text.replace("[#B]", "[#A]") + "Ask for the catalogue.\n";
    VersionsStory.write(here, "agenda.org", text);
    story.commit(here, at(20, 8), "sooner");
    VersionsStory.write(here, "agenda.org", text + "* TODO Mend the fence\n");
  }

  private void size(double width, double height) {
    HeadlessFx.run(() -> {
      window.window.stage().setWidth(width);
      window.window.stage().setHeight(height);
    });
    settle();
  }

  private void openToLook(int width) {
    open();
    size(width, 700);
    openNote(agenda);
    HeadlessFx.run(() -> window.control().moveTo(new orgami.app.editor.text.TextPoint(2, 12)));
    run(CommandId.TOGGLE_TEXT_AGE);
    awaitAges();
  }

  private void showChanges() {
    run(CommandId.SHOW_CHANGES_SINCE);
    HeadlessFx.run(() -> window.workbench.notes().marks().since(new ChangeMarks.Since.Yesterday()));
    HeadlessFx.waitUntil("changes", () -> window.workbench.notes().marks().stepsProperty().get());
    settle();
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) throws Exception {
    messages = Messages.load(language);
    tellMore();
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      openToLook(width);
      Snapshots.save("text-age" + end, window.scene);
      showChanges();
      Snapshots.save("text-age-changes" + end, window.scene);
      run(CommandId.SHOW_CHANGES_SINCE);
      run(CommandId.TOGGLE_TEXT_AGE);
      show();
      Snapshots.save("entry-history" + end, window.scene);
      window.close();
    }
  }

  @Test
  void theMarginHasBothChangesAndAgesInANarrowWindow() throws Exception {
    messages = Messages.load(Language.FRENCH);
    tellMore();
    openToLook(760);
    showChanges();
    List<Node> ages = inSight(".line-age");
    List<Node> marks = inSight(".change-mark");
    assertFalse(ages.isEmpty());
    double width = fx(() -> window.scene.getWidth());
    double left = fx(() -> window.control().localToScene(0, 0).getX());
    for (Node age : ages) {
      var place = fx(() -> age.localToScene(age.getBoundsInLocal()));
      assertTrue(place.getMinX() >= left && place.getMaxX() <= width, place.toString());
      for (Node mark : marks) {
        assertFalse(
            fx(() -> mark.localToScene(mark.getBoundsInLocal())).intersects(place),
            "a mark over an age");
      }
    }
  }

  private List<Node> inSight(String style) {
    return fx(
        () -> window.control().lookupAll(style).stream().filter(NoteWindow::isInSight).toList());
  }

  @Test
  void allOfItHasItsWordsItsKeysAndItsContrast() throws Exception {
    tellMore();
    AccessibilityAudit audit = new AccessibilityAudit();
    openToLook(1000);
    audit(audit, "age of the text", window.control());
    show();
    audit(audit, "history of an entry", pane());
    AccessibilityBaseline.check("entry-history", audit);
  }

  private void audit(AccessibilityAudit audit, String page, javafx.scene.Parent node) {
    HeadlessFx.run(() -> {
      audit.readNames(page, node);
      audit.readMarks(page, node);
      audit.readSizes(page, node);
    });
    audit.measure(page, window.scene, () -> node);
    audit.walk(page, window.scene, () -> node);
  }
}
