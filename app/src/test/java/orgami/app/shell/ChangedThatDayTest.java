package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;
import static orgami.engine.history.VersionsStory.at;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.Against;
import orgami.app.history.ChangedDay;
import orgami.app.history.ChangedThatDay;
import orgami.app.history.PastView;
import orgami.app.history.VersionSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalPage;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Measures;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.History;
import orgami.engine.git.ProcessStarter;
import orgami.engine.git.TextContent;
import orgami.engine.history.VersionId;
import orgami.engine.history.VersionsStory;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.Repositories;

/** What was changed on a day, under its note in the Journal, from the known past of a folder. */
@ExtendWith(HeadlessFx.class)
class ChangedThatDayTest {
  private static final LocalDate FIRST = VersionsStory.FIRST_DAY;
  private static final String CHANGES = "[ui.journal]\nlinked = [\"links\", \"changes\"]\n";

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Repositories repositories;
  private VersionsStory story;
  private Path here;

  /** What was started to read versions. */
  private final List<List<String>> commands = new CopyOnWriteArrayList<>();

  /** The first search for commits, which gives nothing and ends only when it is told to. */
  private final AtomicReference<Process> stuck = new AtomicReference<>();

  private boolean hangs;

  /** How many of the searches for the commits of a day run, and how many did at most. */
  private final AtomicInteger searches = new AtomicInteger();

  private final AtomicInteger most = new AtomicInteger();

  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() throws Exception {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    repositories = Repositories.empty(Files.createDirectories(directory.resolve("own")));
    story = new VersionsStory(Files.createDirectories(directory.resolve("told")));
    here = story.here;
    files.history = where -> new GitProcess(starter(), where, GitEnvironment.inherited());
    isDay(4);
  }

  /** Sets what day it is. */
  private void isDay(int day) {
    files.today = FIRST.plusDays(day);
    files.clock = new SettableClock(files.today + "T12:00:00", ZoneOffset.UTC);
  }

  private ProcessStarter starter() {
    return builder -> {
      List<String> command = List.copyOf(builder.command());
      commands.add(command);
      if (hangs && command.contains("log") && stuck.get() == null) {
        stuck.set(repositories.startAny(builder.command("sleep", "50")));
        return stuck.get();
      }
      Process process = repositories.startAny(builder);
      if (command.contains("log")) {
        most.accumulateAndGet(searches.incrementAndGet(), Math::max);
        process.onExit().thenRun(searches::decrementAndGet);
      }
      return process;
    };
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
    story.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String settings) {
    files.preferences(
        settings
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(here)
            + "]"
            + EntryWindow.ALL);
  }

  private void open(String settings) {
    open(settings, 1000, 700);
  }

  private void open(String settings, double width, double height) {
    start(settings, width, height);
    awaitPage();
  }

  /** Opens the window, whatever it then shows. */
  private void start(String settings, double width, double height) {
    preferences(settings);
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
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private ChangedThatDay part() {
    return (ChangedThatDay) page().pane().lookup(".changed-day");
  }

  private void awaitPage() {
    HeadlessFx.waitUntil(
        "page", () -> page().getScene() != null && page().isReady() && part().isReady());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("page", () -> page().isReady() && part().isReady());
    HeadlessFx.awaitLayout(scene);
  }

  /** Goes to a day by the keys of the week. */
  private void goTo(int day) {
    HeadlessFx.run(() -> page().days().requestFocus());
    int steps =
        (int)
            (FIRST.plusDays(day).toEpochDay()
                - fx(() -> page().lines().orElseThrow().day()).toEpochDay());
    for (int i = 0; i < Math.abs(steps); i++) {
      HeadlessFx.type(steps < 0 ? KeyCode.LEFT : KeyCode.RIGHT);
      awaitPage();
    }
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private static List<String> texts(List<ChangedDay.Line> lines) {
    return lines.stream().map(line -> line.name() + ": " + line.words()).toList();
  }

  private List<String> notes() {
    return texts(fx(() -> part().shown()).notes());
  }

  private List<String> done() {
    return texts(fx(() -> part().shown()).done());
  }

  private boolean isInSight() {
    return fx(() -> EntryWindow.isInSight(part()));
  }

  private void follow(String name) {
    HeadlessFx.run(() ->
        part().lines().stream()
            .filter(line -> line.getText().equals(name))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no line " + name))
            .fire());
  }

  private PastView past() {
    return workbench.notes().past();
  }

  private void awaitPast() {
    HeadlessFx.waitUntil("the past", () -> past().shownProperty().get().isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private String shown() {
    return fx(() -> past().textProperty().get().orElseThrow().text());
  }

  /** The text that the version in sight is compared with; empty if there was no note. */
  private Optional<String> comparedWith() {
    VersionId against = fx(() -> ((Against.Given) past().againstProperty().get()).version());
    TextContent[] read = new TextContent[1];
    HeadlessFx.run(() -> past().read(against, content -> read[0] = content, () -> read[0] = null));
    HeadlessFx.waitUntil("read", () -> read[0] != null);
    return read[0] instanceof TextContent.Found(var text)
        ? Optional.of(text.text())
        : Optional.empty();
  }

  private Optional<Node> sheet() {
    return Optional.ofNullable(fx(() -> scene.lookup(".version-sheet")));
  }

  private VersionSheet awaitSheet() {
    HeadlessFx.waitUntil(
        "sheet",
        () ->
            scene.lookup(".version-sheet") instanceof VersionSheet sheet
                && sheet.reader().node().isVisible());
    HeadlessFx.awaitLayout(scene);
    return (VersionSheet) sheet().orElseThrow();
  }

  // --- The days of the story -------------------------------------------------------

  /** The days with commits show their notes, and the one without shows nothing. */
  @Test
  void eachDayOfTheStoryShowsWhatWasChanged() {
    open(CHANGES);
    assertTrue(isInSight());
    assertEquals(
        List.of("agenda: Changed · 1 task done, 1 entry added", "old: Changed · 1 entry added"),
        notes());
    assertEquals(List.of("Call the plumber: Done in “agenda”"), done());

    goTo(3);
    assertTrue(isInSight());
    assertEquals(
        List.of(
            "again: Created · 1 entry added",
            "Garden: Changed · 1 passage changed",
            "Lost: Deleted"),
        notes());
    assertEquals(List.of(), done());

    goTo(2);
    assertFalse(isInSight(), "a day without a commit has no part, nor its title");
    assertEquals(List.of(), notes());

    goTo(1);
    assertEquals(
        List.of(
            "Again: Deleted",
            "Garden: Changed · 1 passage changed",
            "Lost: Created",
            "Plan: Renamed, was “"
                + TestWorkspace.shown("notes/plan.org")
                + "” · 1 passage changed"),
        notes());
  }

  @ParameterizedTest
  @CsvSource(value = {"''", "'[ui.journal]\nlinked = [\"dates\"]\n'"})
  void withoutTheKeyNothingIsComputed(String settings) {
    open(settings);
    goTo(3);
    goTo(1);
    assertFalse(isInSight());
    assertEquals(List.of(), commands);
  }

  @Test
  void theKeyIsFollowedWhileTheWindowIsOpen() {
    open("");
    assertFalse(isInSight());
    preferences(CHANGES);
    session.refresh();
    HeadlessFx.waitUntil("the part", () -> part().isVisible());
    preferences("");
    session.refresh();
    HeadlessFx.waitUntil("no part", () -> !part().isVisible());
  }

  @Test
  void withoutGitOrARepositoryNothingIsSaid() throws Exception {
    files.history =
        where ->
            new GitProcess(
                _ -> {
                  throw new IOException("none");
                },
                where,
                GitEnvironment.inherited());
    open(CHANGES);
    assertFalse(isInSight());
    HeadlessFx.run(window.stage()::hide);

    here = files.root();
    files.write("a.org", "* TODO One\n");
    files.history = where -> new GitProcess(starter(), where, GitEnvironment.inherited());
    open(CHANGES);
    assertFalse(isInSight());
    assertFalse(commands.isEmpty(), "it was looked for");
  }

  /** The part is about the day, and not about the entry of a line. */
  @Test
  void thePageOfALineHasNoSuchPart() throws Exception {
    VersionsStory.write(here, "today.org", "* TODO Sweep\nSCHEDULED: <2026-03-06 Fri>\n");
    open(CHANGES);
    assertTrue(isInSight());
    HeadlessFx.run(() ->
        page()
            .select(page().lines().orElseThrow().entries().getFirst().entry(), () -> {}, () -> {}));
    awaitPage();
    assertFalse(isInSight());
  }

  // --- What a line opens ------------------------------------------------------------

  @Test
  void aNoteOpensAtItsLastVersionOfTheDayAgainstTheDayBefore() throws Exception {
    VersionsStory.write(here, "agenda.org", "* TODO Later\n");
    story.commit(here, at(6, 8), "a later day");
    open(CHANGES);
    follow("agenda");
    awaitPast();
    assertEquals(
        new VersionId.Commit(story.id(11), "agenda.org"),
        fx(() -> past().shownProperty().get().orElseThrow().id()));
    assertEquals(
        VersionsStory.AGENDA.replace("TODO Water", "DONE Water"), comparedWith().orElseThrow());
    assertTrue(fx(() -> past().pastProperty().get()));
  }

  @Test
  void aNoteThatWasMadeIsComparedWithNoText() {
    open(CHANGES);
    goTo(3);
    follow("again");
    awaitPast();
    assertEquals("* Something else altogether\nWith its own words.\n", shown());
    // Not with the note that had this name before.
    assertEquals(Optional.empty(), comparedWith());
  }

  @Test
  void anEntryThatWasDoneIsInSight() {
    open(CHANGES);
    follow("Call the plumber");
    awaitPast();
    assertEquals(24, fx(() -> past().reader().caretInFile()) - "* DONE Call the plumber".length());
    assertTrue(shown().startsWith("* DONE Call the plumber", 24));
  }

  @Test
  void aNoteThatWasDeletedIsReadInASheet() {
    open(CHANGES);
    goTo(3);
    follow("Lost");
    VersionSheet sheet = awaitSheet();
    assertEquals(VersionsStory.LOST, fx(() -> sheet.reader().text()));
    assertFalse(fx(() -> sheet.reader().isWritable()));
    Snapshots.save("changed-day-deleted", scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertTrue(sheet().isEmpty());
    assertFalse(Files.exists(here.resolve("notes/lost.org")));

    // One that has another name since is not in the files under the name of that day.
    goTo(0);
    follow("Plan");
    VersionSheet renamed = awaitSheet();
    assertTrue(fx(() -> renamed.reader().text()).startsWith("#+TITLE: Plan"));
    HeadlessFx.click(scene, () -> renamed.lookup(".primary-button"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(sheet().isEmpty());
  }

  // --- Following ------------------------------------------------------------------------

  @Test
  void aCommitOfASynchronisationIsFollowed() throws Exception {
    isDay(5);
    files.git =
        new GitSync(
            builder -> {
              String date = "@" + at(5, 9).getEpochSecond() + " +0000";
              builder.environment().put("GIT_AUTHOR_DATE", date);
              builder.environment().put("GIT_COMMITTER_DATE", date);
              return repositories.startAny(builder);
            },
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
    open(
        CHANGES
            + "[git]\nenabled = true\npull = false\npush = false\nrepository = "
            + TestWorkspace.quoted(here)
            + "\n");
    assertFalse(isInSight());
    Path agenda = here.resolve("agenda.org");
    VersionsStory.write(here, "agenda.org", "* DONE Buy seeds\n");
    files.refresh(session, agenda);
    awaitPage();
    assertFalse(isInSight(), "what is not committed is not there");
    run(CommandId.SYNC);
    HeadlessFx.waitUntil("the part", () -> part().isVisible());
    assertEquals(1, notes().size());
    assertEquals(List.of("Buy seeds: Done in “agenda”"), done());
  }

  /**
   * Another program makes one, which no file says: it is seen when the part is told to look, as it
   * is when the window has the keyboard again. The headless platform never takes that from a
   * window.
   */
  @Test
  void aCommitOfAnotherProgramIsFollowed() throws Exception {
    isDay(5);
    open(CHANGES);
    assertFalse(isInSight());
    VersionsStory.write(here, "notes/pond.org", "#+TITLE: Pond\n");
    story.commit(here, at(5, 8), "a pond");
    HeadlessFx.run(part()::lookAgain);
    HeadlessFx.waitUntil("the part", () -> part().isVisible());
    assertEquals(List.of("Pond: Created"), notes());
    // Without a commit since, only where the repository is at is asked.
    commands.clear();
    HeadlessFx.run(part()::lookAgain);
    HeadlessFx.waitUntil("looked", () -> part().isReady());
    assertFalse(commands.isEmpty());
    assertTrue(commands.stream().noneMatch(command -> command.contains("log")));
  }

  @Test
  void theLineWithTheKeyboardKeepsIt() throws Exception {
    open(CHANGES);
    HeadlessFx.run(() -> part().lines().get(1).requestFocus());
    VersionsStory.write(here, "notes/pond.org", "#+TITLE: Pond\n");
    story.commit(here, at(4, 11), "a pond");
    files.refresh(session, here.resolve("notes/pond.org"));
    HeadlessFx.waitUntil("one more", () -> part().shown().notes().size() == 3);
    assertTrue(fx(() -> part().lines().contains(scene.getFocusOwner())));
  }

  // --- The other pages --------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(value = Layout.class, names = "JOURNAL", mode = EnumSource.Mode.EXCLUDE)
  void theOtherLayoutsHaveNoSuchPart(Layout layout) {
    start(CHANGES + "[ui]\nlayout = \"" + layout.word() + "\"\n", 1000, 700);
    assertTrue(fx(() -> page().getScene() == null));
    assertFalse(isInSight());
    assertEquals(List.of(), commands);
  }

  // --- Many commits -----------------------------------------------------------------------

  /**
   * Days go by, one for each frame, over 300 commits: they are read one at a time, and a day that
   * went by is given up.
   */
  @Test
  void daysGoByWithoutWaitingForTheirCommits() throws Exception {
    History history = new History();
    Instant first = at(-59, 8);
    StringBuilder text = new StringBuilder("#+TITLE: Log\n");
    for (int i = 0; i < 300; i++) {
      text.append("* TODO Task ").append(i).append("\nSome words of it.\n");
      history.commit(
          first.plus(Duration.ofHours(i / 5 * 24L + i % 5)).getEpochSecond(),
          "more",
          "notes/n" + i % 40 + ".org",
          text.toString());
    }
    here = history.writeTo(repositories, "many");
    isDay(0);
    open(CHANGES);
    assertEquals(5, notes().size());
    commands.clear();
    most.set(0);
    HeadlessFx.run(() -> page().days().requestFocus());
    PulseRecorder.Work days =
        PulseRecorder.record(
            scene, 10, 120, pulse -> press(pulse / 30 % 2 == 0 ? KeyCode.LEFT : KeyCode.RIGHT));
    awaitPage();
    // Four times thirty days back and forth, and ten more back.
    assertEquals(FIRST.minusDays(10), fx(() -> page().lines().orElseThrow().day()));
    assertEquals(5, notes().size());
    long searched = commands.stream().filter(command -> command.contains("log")).count();
    assertTrue(most.get() <= 1, "one day at a time, not " + most);
    assertTrue(0 < searched && searched < 130, "days that went by were not read: " + searched);
    Node links = page().pane().lookup(".page-links-scroll");
    PulseRecorder.Work scrolling =
        PulseRecorder.record(
            scene, 10, 120, pulse -> ((ScrollPane) links).setVvalue((pulse * 37 % 101) / 101.0));
    Measures measures = new Measures("journal-changed-that-day");
    measures.add("commits", 300);
    measures.add("days searched, of 130 that went by", searched);
    measures.add("a day per pulse", days);
    measures.add("scrolling under the note", scrolling);
    measures.write();
  }

  /** The search of a day that is not in sight any more would keep the next one waiting. */
  @Test
  @DisabledOnOs(OS.WINDOWS)
  void aDayThatLeavesTheSightIsGivenUp() {
    hangs = true;
    start(CHANGES, 1000, 700);
    HeadlessFx.waitUntil("a search", () -> stuck.get() != null);
    HeadlessFx.waitUntil("page", () -> page().isReady());
    HeadlessFx.awaitLayout(scene);
    assertTrue(stuck.get().isAlive());
    assertFalse(isInSight(), "nothing is said while it is read");
    goTo(3);
    assertFalse(stuck.get().isAlive());
    assertEquals(3, notes().size());
  }

  private void press(KeyCode key) {
    scene
        .getFocusOwner()
        .fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
  }

  // --- Screen readers, images -----------------------------------------------------------

  /** Gives the last day of the story a note, and every kind of change. */
  private void fillTheDay() throws Exception {
    VersionsStory.write(
        here,
        "days/2026-03-06.org",
        "#+title: 2026-03-06\nThe plumber came at last.\n\n* Garden\nThe seeds are ordered.\n");
    VersionsStory.write(here, "notes/pond.org", "#+TITLE: The pond\n\n* Frogs\n* Reeds\n");
    Files.delete(here.resolve("notes/again.org"));
    Files.move(here.resolve("notes/project.org"), here.resolve("notes/fence.org"));
    story.commit(here, at(4, 11), "a full day");
  }

  @Test
  void thePartHasItsNamesItsKeysAndItsContrast() throws Exception {
    fillTheDay();
    AccessibilityAudit audit = new AccessibilityAudit();
    open(CHANGES);
    assertTrue(isInSight());
    List<String> spoken =
        fx(() -> part().lines().stream().map(Hyperlink::getAccessibleText).toList());
    assertTrue(
        spoken.contains(
            "The pond, Created · 2 entries added, " + TestWorkspace.shown("notes/pond.org")),
        spoken.toString());
    audit("journal of a day with changes", audit);
    goTo(3);
    audit("journal of a day with changes and without a note", audit);
    follow("Lost");
    VersionSheet sheet = awaitSheet();
    audit("a deleted note", audit, sheet);
    AccessibilityBaseline.check("changed-that-day", audit);
  }

  private void audit(String name, AccessibilityAudit audit) {
    audit(name, audit, scene.getRoot());
  }

  private void audit(String name, AccessibilityAudit audit, Parent of) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readNames(name, of);
      audit.readSizes(name, of);
    });
    audit.measure(name, scene, () -> of);
    audit.walk(name, scene, () -> of);
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "1000, FRENCH", "760, ENGLISH", "760, FRENCH"})
  void images(double width, Language language) throws Exception {
    fillTheDay();
    messages = Messages.load(language);
    open(CHANGES, width, 700);
    String name = "changed-day-" + (int) width + "-" + language.name().toLowerCase(Locale.ROOT);
    assertNotNull(part());
    assertTrue(isInSight());
    Snapshots.save(name, scene);
    goTo(3);
    Snapshots.save(name + "-no-note", scene);
    goTo(4);
    preferences("");
    session.refresh();
    HeadlessFx.waitUntil("no part", () -> !part().isVisible());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save(name + "-without-the-key", scene);
  }
}
