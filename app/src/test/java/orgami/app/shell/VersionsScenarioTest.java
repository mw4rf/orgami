package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.SyncIndicator;
import orgami.app.editor.EditorControl;
import orgami.app.editor.LineMarks;
import orgami.app.history.Against;
import orgami.app.history.ConflictSheet;
import orgami.app.history.DeletedNotesSheet;
import orgami.app.history.PastView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.session.ConnectionState;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.Standing;
import orgami.app.session.SyncState;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.ConnectionCheck.Failure;
import orgami.engine.git.ConnectionCheck.Item;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.history.VersionId;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.SetState;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.sync.GitSync;

/**
 * The demonstration of M15: the versions of a folder that two machines have, from the first one to
 * the choice between two, with the real git. The other machine is a second clone, and the network a
 * bare repository beside it. Under the two sample configurations, and under default preferences
 * where no word of them may be in the window.
 *
 * <p>Before each command of git and after each step, no file of a clone has a mark of a conflict.
 */
@ExtendWith(HeadlessFx.class)
class VersionsScenarioTest {
  private static final List<String> MARKS = List.of("<<<<<<<", "=======", ">>>>>>>", "|||||||");

  private static final String NAME = "House by the lake";

  /** In one entry only, which goes and comes back. */
  private static final String WORD = "pergola";

  private static final String PARAGRAPH = "The mason comes back on the ninth.\n";
  private static final String MATERIAL = "** Material\n";
  private static final String LOST = "* Bees\nThree hives at the end of the field.\n";
  private static final String WALKS = "* Walk\nTake the long way.\n* Rest\nNow.\n";

  /** What the preferences are, and what a note and a task are under them. */
  enum Configuration {
    FIRST(Optional.of(Sample.FIRST), "notes", "TODO", "DONE", "", "update"),
    SECOND(
        Optional.of(Sample.SECOND),
        "handbook",
        "CHORE",
        "MENDED",
        ":PROPERTIES:\n:Bench_time: 0:30\n:END:\n",
        "Toolshed at closing time"),
    DEFAULTS(Optional.empty(), "notes", "TODO", "DONE", "", "1 state, 1 note edited");

    private final Optional<Sample> sample;
    private final String folder;
    private final String open;
    private final String done;

    /** What the preferences want of a task that is done. */
    private final String drawer;

    private final String message;

    Configuration(
        Optional<Sample> sample,
        String folder,
        String open,
        String done,
        String drawer,
        String message) {
      this.sample = sample;
      this.folder = folder;
      this.open = open;
      this.done = done;
      this.drawer = drawer;
      this.message = message;
    }

    private String site() {
      String text = text();
      // An identifier for each entry is wanted there at the first change; they have one before.
      return this == FIRST
          ? Pattern.compile("(?m)^\\*+ .*\\n")
              .matcher(text)
              .replaceAll(at -> at.group() + ":PROPERTIES:\n:ID: house-" + at.start() + "\n:END:\n")
          : text;
    }

    private String text() {
      return "#+title: House by the lake\n* House by the lake\n** "
          + open
          + " Visit of the building site\n"
          + drawer
          + "The scaffold is up on the south side.\n"
          + MATERIAL
          + "Sand and lime.\n** Plan of the garden\nA "
          + WORD
          + " and three trees.\nTwo metres from the wall.\n* Shed\nA saw.\n";
    }
  }

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);

  /** It starts now: git and the backups have the time of the machine, in one order in the bar. */
  private final SettableClock clock =
      new SettableClock(LocalDateTime.now(ZoneOffset.UTC).toString(), ZoneOffset.UTC);

  private final List<String> marksSeen = new CopyOnWriteArrayList<>();
  private Configuration configuration;
  private TestWorkspace files;
  private TestRepositories repositories;
  private Path site;
  private Path walks;
  private Path lost;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    if (files != null) {
      files.close();
    }
  }

  // --- Support: the two machines ------------------------------------------------------

  private void prepare(Configuration with) {
    configuration = with;
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    files.clock = clock;
    repositories = new TestRepositories(directory, files.root(), "* Nothing\n");
    ProcessStarter real = repositories.starter();
    ProcessStarter watched =
        builder -> {
          marksSeen.addAll(marks());
          return real.start(builder);
        };
    files.git =
        new GitSync(watched, new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
    files.history = where -> new GitProcess(watched, where, GitEnvironment.inherited());

    with.sample.ifPresentOrElse(
        sample -> {
          sample.copyTo(files);
          String text = files.read(files.preferencesFile());
          String manual = "commit = \"manual\"\nsync = \"manual\"\n";
          assertTrue(text.contains(manual), "git is on demand in a sample");
          files.preferences(text.replace(manual, "commit = \"auto\"\nsync = \"auto\"\n"));
        },
        () ->
            files.preferences(
                "[workspace]\nroots = ["
                    + TestWorkspace.quoted(files.root())
                    + "]\n[git]\nenabled = true\nrepository = "
                    + TestWorkspace.quoted(files.root())
                    + "\n"));
    site = files.write(name("site.org"), with.site());
    walks = files.write(name("walks.org"), WALKS);
    lost = files.write(name("bees.org"), LOST);
    repositories.git(files.root(), "add", "--all", ".");
    // Git knows no parts of a second, and a backup of the same one would be before it.
    String date = "--date=" + clock.instant().minus(Duration.ofHours(1));
    repositories.git(files.root(), "commit", "--quiet", date, "-m", "the folder");
    repositories.git(files.root(), "push", "--quiet");
    pullThere();
    assertNoMarks();
  }

  private String name(String note) {
    return configuration.folder + "/" + note;
  }

  private void pullThere() {
    repositories.git(repositories.there, "pull", "--quiet", "--ff-only");
  }

  private String pushed(Path note) {
    // The helper takes the end of the last line away.
    return repositories.pushed(name(note.getFileName().toString())) + "\n";
  }

  /** The files of a clone, without those of git. */
  private static Map<String, String> tree(Path clone) {
    List<Path> found;
    try (Stream<Path> all = Files.walk(clone)) {
      found = all.filter(file -> !clone.relativize(file).startsWith(".git")).toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (UncheckedIOException e) {
      if (e.getCause() instanceof NoSuchFileException) {
        // Of a write that ended meanwhile.
        return tree(clone);
      }
      throw e;
    }
    Map<String, String> tree = new TreeMap<>();
    for (Path file : found) {
      try {
        if (Files.isRegularFile(file)) {
          tree.put(
              clone.relativize(file).toString(),
              new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        }
      } catch (NoSuchFileException e) {
        // The same.
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return tree;
  }

  /** The files of both clones that have a mark of a conflict. */
  private List<String> marks() {
    return Stream.of(repositories.here, repositories.there)
        .flatMap(clone -> tree(clone).entrySet().stream())
        .filter(file -> MARKS.stream().anyMatch(file.getValue()::contains))
        .map(Map.Entry::getKey)
        .toList();
  }

  private void assertNoMarks() {
    assertEquals(List.of(), marks(), "marks of a conflict");
    assertEquals(List.of(), marksSeen, "marks of a conflict before a command of git");
  }

  private int commits() {
    return Integer.parseInt(repositories.git(repositories.remote, "rev-list", "--count", "main"));
  }

  // --- Support: the window ------------------------------------------------------------

  private void open() {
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
    HeadlessFx.show(window.stage(), 1000, 760);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    settle();
    await(Standing.Kind.UP_TO_DATE);
  }

  private static <T> T fx(Callable<T> question) {
    return NoteWindow.fx(question);
  }

  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
  }

  private Stream<Node> all() {
    return NoteWindow.all(scene.getRoot());
  }

  private String status() {
    return fx(() ->
        all()
            .filter(SyncIndicator.class::isInstance)
            .map(node -> ((SyncIndicator) node).text())
            .findFirst()
            .orElseThrow());
  }

  private void await(Standing.Kind kind) {
    HeadlessFx.waitUntil(
        kind.toString(),
        () -> {
          SyncState state = session.syncProperty().get();
          return state.running().isEmpty() && state.standing().kind() == kind;
        });
    settle();
  }

  /** Lets the files be quiet as long as the preferences want, until the remote has a version. */
  private void passUntilSent() {
    int before = commits();
    clock.set(clock.instant().plus(Duration.ofMinutes(5)));
    HeadlessFx.waitUntil(
        "sent",
        () -> {
          // A look that still runs hides the first one.
          session.refresh();
          return commits() > before;
        });
    await(Standing.Kind.UP_TO_DATE);
    assertEquals("Up to date", status());
    assertNoMarks();
  }

  private void passUntilExchange(Standing.Kind end) {
    long before = fetches();
    clock.set(clock.instant().plus(Duration.ofMinutes(15)));
    HeadlessFx.waitUntil(
        "exchange",
        () -> {
          session.refresh();
          return fetches() > before;
        });
    await(end);
    assertNoMarks();
  }

  private long fetches() {
    return repositories.commands.stream().filter(words -> words.contains("fetch")).count();
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    settle();
  }

  private void awaitSheet(Class<? extends Node> type) {
    HeadlessFx.waitUntil(type.getSimpleName(), () -> all().anyMatch(type::isInstance));
    settle();
  }

  private void awaitNo(Class<? extends Node> type) {
    HeadlessFx.waitUntil("no " + type.getSimpleName(), () -> all().noneMatch(type::isInstance));
    settle();
  }

  private <T extends ButtonBase> List<T> buttons(Class<T> type, String key) {
    return fx(() ->
        all()
            .filter(type::isInstance)
            .map(type::cast)
            .filter(one -> messages.text(key).equals(one.getText()) && NoteWindow.isInSight(one))
            .toList());
  }

  private void press(String key) {
    HeadlessFx.waitUntil(
        key, () -> buttons(Button.class, key).stream().anyMatch(one -> !one.isDisabled()));
    HeadlessFx.run(buttons(Button.class, key).getFirst()::fire);
    settle();
  }

  private static String texts(Node in) {
    return fx(() ->
        NoteWindow.all(in)
            .filter(Labeled.class::isInstance)
            .map(node -> ((Labeled) node).getText())
            .filter(text -> text != null)
            .collect(Collectors.joining("\n")));
  }

  private String texts() {
    return texts(fx(scene::getRoot));
  }

  // --- Support: a note ----------------------------------------------------------------

  private PastView past() {
    return workbench.notes().past();
  }

  private EditorControl reader() {
    return past().reader().control();
  }

  private EditorControl today() {
    return workbench.notes().editor().control();
  }

  /** Selects an entry in the outline of its file, and runs a command on it. */
  private void runOnEntry(Path file, String title, CommandId command) {
    HeadlessFx.run(() -> workbench.openFile(file));
    HeadlessFx.waitUntil(
        "row", () -> workbench.outline().outline().select(row -> row.plainTitle().equals(title)));
    settle();
    run(command);
  }

  private void awaitFile(Path file, String text) {
    HeadlessFx.waitUntil("file", () -> files.read(file).equals(text));
    HeadlessFx.waitUntil(
        "read",
        () ->
            session
                .stateProperty()
                .get()
                .content()
                .outline(file)
                .filter(outline -> outline.file().document().source().text().equals(text))
                .isPresent());
    settle();
  }

  /** By its name in the Wiki, then to write in it. */
  private void openNote(Path note, String title) {
    run(CommandId.SHOW_WIKI);
    HeadlessFx.run(() -> {
      workbench.wikiView().field().requestFocus();
      workbench.wikiView().field().setText(title);
    });
    settle();
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("page", () -> workbench.wikiView().file().equals(Optional.of(note)));
    settle();
    run(CommandId.OPEN_IN_EDITOR);
    awaitToday(note, files.read(note));
  }

  /**
   * Waits until a note is in sight as it is now, with a text that the file and the session have.
   */
  private void awaitToday(Path note, String text) {
    HeadlessFx.waitUntil("file", () -> files.read(note).equals(text));
    HeadlessFx.waitUntil(
        "today",
        () ->
            !past().pastProperty().get()
                && workbench.notes().file().equals(Optional.of(note))
                && text.equals(today().text())
                && !workbench.notes().isUnsaved()
                && session
                    .stateProperty()
                    .get()
                    .content()
                    .outline(note)
                    .filter(outline -> outline.file().document().source().text().equals(text))
                    .isPresent());
    settle();
  }

  private void caretAt(EditorControl control, String text) {
    HeadlessFx.run(() -> {
      control.requestFocus();
      control.moveTo(control.document().pointAt(control.text().indexOf(text)));
    });
    settle();
  }

  private void showHistory() {
    if (!fx(() -> past().isShowing())) {
      run(CommandId.SHOW_HISTORY);
    }
    HeadlessFx.waitUntil(
        "versions", () -> !past().versions().isEmpty() && !past().loadingProperty().get());
    settle();
  }

  /** Goes to older versions, by the key, until the text of one is as wanted. */
  private void goBackTo(Predicate<String> wanted) {
    int most = fx(() -> past().versions().size());
    for (int i = 0; i <= most; i++) {
      Optional<?> before = fx(() -> past().shownProperty().get());
      HeadlessFx.run(() -> past().node().lookup(".version-strip").requestFocus());
      HeadlessFx.type(KeyCode.LEFT);
      HeadlessFx.waitUntil(
          "an older version",
          () -> past().pastProperty().get() && !past().shownProperty().get().equals(before));
      settle();
      if (wanted.test(fx(() -> reader().text()))) {
        return;
      }
    }
    throw new AssertionError("no such version");
  }

  private List<String> removed() {
    return fx(() ->
        reader().lookupAll(".change-removed").stream()
            .map(node -> ((javafx.scene.text.Text) node).getText())
            .toList());
  }

  /** The labels of a line of the version. */
  private List<String> labels(String text) {
    return fx(() -> {
      int line = reader().document().pointAt(reader().text().indexOf(text)).line();
      return reader().marks().at(line).labels().stream().map(LineMarks.Label::text).toList();
    });
  }

  // --- The scenario -------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theDemonstrationOfTheVersions(Configuration with) throws IOException {
    prepare(with);
    open();
    aTaskIsDoneAndAParagraphTyped();
    theHistoryShowsBoth();
    anEntryComesBack();
    twoMachinesMeet();
    whatTheOtherMachineBroughtIsShown();
    aDeletedNoteComesBack();
    aWordOfThePastIsFound();
    theRemoteIsAway();
  }

  /** 1. The status bar goes to "Up to date", and the remote has a version. */
  private void aTaskIsDoneAndAParagraphTyped() {
    String before = files.read(site);
    String done =
        Sample.after(
            new SetState(Optional.of(configuration.done), new NoteInput.Unasked()),
            fx(() -> session.stateProperty().get()).preferences(),
            site,
            before,
            1,
            LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    runOnEntry(site, "Visit of the building site", CommandId.MARK_DONE);
    awaitFile(site, done);

    openNote(site, NAME);

    caretAt(today(), MATERIAL);
    HeadlessFx.run(() -> today().type(PARAGRAPH));
    run(CommandId.SAVE);
    String typed = done.replace(MATERIAL, PARAGRAPH + MATERIAL);
    awaitToday(site, typed);
    // Nothing is made while the files are not quiet.
    int commits = commits();
    session.refresh();
    await(Standing.Kind.UP_TO_DATE);
    assertEquals(commits, commits());

    passUntilSent();
    assertEquals(commits + 1, commits());
    assertEquals(typed, pushed(site));
    assertEquals(List.of(name("site.org")), repositories.lastCommit());
    assertEquals(
        configuration.message,
        repositories.git(repositories.remote, "log", "-1", "--format=%s", "main"));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    assertNoWordOfASample();
  }

  /** 2. The version before has no paragraph, and says so; the task was done in that one. */
  private void theHistoryShowsBoth() {
    String now = files.read(site);
    showHistory();
    goBackTo(text -> !text.contains(PARAGRAPH));
    // The write of the task, which is in no commit.
    assertEquals(now.replace(PARAGRAPH, ""), fx(() -> reader().text()));
    HeadlessFx.waitUntil(
        "done",
        () ->
            labels("** " + configuration.done)
                .contains(configuration.open + " → " + configuration.done));
    HeadlessFx.run(() -> past().setAgainst(new Against.Now()));
    HeadlessFx.waitUntil("struck through", () -> removed().contains(PARAGRAPH.strip()));
    settle();
    Snapshots.save("versions-scenario-history", scene);
    HeadlessFx.run(() -> past().setAgainst(new Against.Before()));
    goBackTo(text -> text.contains("** " + configuration.open + " Visit"));
    assertEquals(configuration.site(), fx(() -> reader().text()));
    assertNoWordOfASample();
    HeadlessFx.run(past()::backToNow);
    awaitToday(site, now);
  }

  /** 3. Deleted, restored from the version before, undone and made again. */
  private void anEntryComesBack() {
    String with = files.read(site);
    String plan = with.substring(with.indexOf("** Plan of"), with.indexOf("* Shed"));
    String without = with.replace(plan, "");
    runOnEntry(site, "Plan of the garden", CommandId.DELETE_ENTRY);
    awaitSheet(ConfirmSheet.class);
    press("delete.yes");
    awaitFile(site, without);
    passUntilSent();
    assertEquals(without, pushed(site));

    openNote(site, NAME);
    showHistory();
    goBackTo(text -> text.contains(WORD));
    caretAt(reader(), "Plan of");
    run(CommandId.RESTORE_ENTRY);
    awaitToday(site, with);
    HeadlessFx.run(() -> workbench.notes().editor().requestFocus());
    run(CommandId.UNDO);
    awaitToday(site, without);
    run(CommandId.REDO);
    awaitToday(site, with);
    passUntilSent();
    assertEquals(with, pushed(site));
  }

  /** 4. Another entry merges by itself; for the same one, the user is asked. */
  private void twoMachinesMeet() {
    pullThere();
    String before = files.read(site);
    String mine = before.replace(PARAGRAPH, "The mason comes back on the tenth.\n");
    // The lines touch: git alone would not have joined them.
    String wall = "** Material for the wall\n";
    repositories.pushFromThere(name("site.org"), before.replace(MATERIAL, wall));
    repositories.pushFromThere(name("walks.org"), WALKS.replace("long", "steep"));
    String myWalks = WALKS.replace("long", "short");
    files.write(site, mine.getBytes(StandardCharsets.UTF_8));
    files.write(walks, myWalks.getBytes(StandardCharsets.UTF_8));
    files.refresh(session, site, walks);

    passUntilExchange(Standing.Kind.NEEDS_CHOICE);
    assertEquals("Needs your choice", status());
    assertEquals(mine, files.read(site));
    assertEquals(myWalks, files.read(walks));

    run(CommandId.RESOLVE_CONFLICT);
    awaitSheet(ConflictSheet.class);
    HeadlessFx.waitUntil("read", () -> !buttons(ToggleButton.class, "conflict.theirs").isEmpty());
    settle();
    // That of the walks; the two of the site are only counted.
    assertEquals(1, buttons(ToggleButton.class, "conflict.theirs").size());
    String merged = messages.count("conflict.merged", 2);
    assertTrue(texts().contains(merged), "what merged by itself is told");
    Snapshots.save("versions-scenario-choice", scene);
    HeadlessFx.run(buttons(ToggleButton.class, "conflict.theirs").getFirst()::fire);
    settle();
    assertEquals(myWalks, files.read(walks), "the choice alone writes nothing");
    press("conflict.merge");
    awaitNo(ConflictSheet.class);
    await(Standing.Kind.UP_TO_DATE);

    assertEquals(mine.replace(MATERIAL, wall), files.read(site));
    assertEquals(WALKS.replace("long", "steep"), files.read(walks));
    pullThere();
    assertEquals(tree(repositories.here), tree(repositories.there));
    assertNoMarks();
  }

  /** 5. The page lists what came, and a note opens with what changed in it. */
  private void whatTheOtherMachineBroughtIsShown() {
    HeadlessFx.waitUntil(
        "told",
        () ->
            window.banners().banners().stream()
                .map(Banner::title)
                .anyMatch(messages.count("changes.received", 2)::equals));
    run(CommandId.SHOW_CHANGES);
    HeadlessFx.waitUntil("changes", () -> workbench.changes().page().isReady());
    settle();
    assertTrue(fx(() -> workbench.changes().page().isSinceExchange()));
    assertEquals(
        List.of(site, walks),
        fx(() -> workbench.changes().page().files()).stream().sorted().toList());
    Snapshots.save("versions-scenario-changes", scene);
    HeadlessFx.run(() -> {
      ListView<?> list = (ListView<?>) workbench.changes().page().lookup(".changes-list");
      list.requestFocus();
      list.getSelectionModel().select(workbench.changes().page().files().indexOf(walks));
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "marks",
        () ->
            workbench.notes().file().equals(Optional.of(walks))
                && today().text().contains("steep")
                && today().marks().changes().size() == 1);
    settle();
    Snapshots.save("versions-scenario-brought", scene);
    assertNoWordOfASample();
  }

  /** 6. A note that the other machine deleted. */
  private void aDeletedNoteComesBack() throws IOException {
    Files.delete(repositories.there.resolve(name("bees.org")));
    repositories.git(repositories.there, "commit", "--quiet", "--all", "-m", "less");
    repositories.git(repositories.there, "push", "--quiet");
    passUntilExchange(Standing.Kind.UP_TO_DATE);
    assertFalse(Files.exists(lost));

    run(CommandId.SHOW_DELETED_NOTES);
    awaitSheet(DeletedNotesSheet.class);
    HeadlessFx.waitUntil("listed", () -> texts().contains(name("bees.org")));
    press("deleted.restore");
    awaitNo(DeletedNotesSheet.class);
    assertEquals(LOST, files.read(lost));
    files.refresh(session, lost);
    passUntilSent();
    assertEquals(LOST, pushed(lost));
    pullThere();
    assertEquals(tree(repositories.here), tree(repositories.there));
  }

  /** 7. What a version had is found, and opened where it was. */
  private void aWordOfThePastIsFound() {
    run(CommandId.SEARCH);
    run(CommandId.SEARCH_PAST);
    HeadlessFx.run(() -> {
      workbench.foundPage().field().setText(WORD);
      workbench.foundPage().field().end();
    });
    HeadlessFx.waitUntil("results", Duration.ofSeconds(30), workbench.foundPage()::isReady);
    settle();
    Snapshots.save("versions-scenario-past", scene);
    HeadlessFx.run(() -> workbench.foundPage().field().requestFocus());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "version",
        () ->
            past().noteProperty().get().equals(Optional.of(site))
                && past().shownProperty().get().isPresent());
    settle();
    assertTrue(
        fx(() -> past().shownProperty().get()).orElseThrow().id() instanceof VersionId.Commit);
    String text = fx(() -> reader().text());
    assertTrue(text.contains(WORD), "the version has the word");
    // At the end of the passage that was found, which is selected.
    assertEquals(text.indexOf('\n', text.indexOf(WORD)), fx(() -> past().reader().caretInFile()));
    assertNoMarks();
    assertNoWordOfASample();
  }

  /** 8. The check says what is wrong with the remote, in words. */
  private void theRemoteIsAway() throws IOException {
    Files.move(repositories.remote, directory.resolve("renamed.git"));
    run(CommandId.CHECK_CONNECTION);
    HeadlessFx.waitUntil(
        "report",
        () -> {
          ConnectionState state = session.connectionProperty().get();
          return !state.running() && state.report().isPresent();
        });
    assertEquals(
        Optional.of(Failure.REMOTE_REPOSITORY_REFUSED),
        fx(() -> session.connectionProperty().get())
            .report()
            .orElseThrow()
            .line(Item.REMOTE)
            .failure());
    Stage preferences =
        fx(() ->
            Window.getWindows().stream()
                .filter(Stage.class::isInstance)
                .map(Stage.class::cast)
                .filter(one ->
                    one.isShowing() && messages.text("preferences.title").equals(one.getTitle()))
                .findFirst()
                .orElseThrow());
    HeadlessFx.awaitLayout(fx(preferences::getScene));
    String said = texts(fx(() -> preferences.getScene().getRoot()));
    assertTrue(said.contains(messages.text("connection.failure.remote-repository-refused")));
    assertTrue(said.contains(messages.text("connection.help.remote-repository-refused")));
    HeadlessFx.run(preferences::hide);
    assertNoMarks();
  }

  /** Under default preferences, nothing that the window says is of a user's configuration. */
  private void assertNoWordOfASample() {
    if (configuration != Configuration.DEFAULTS) {
      return;
    }
    String said = texts();
    for (Sample sample : Sample.values()) {
      TestWorkspace other = new TestWorkspace(directory.resolve(sample.name()));
      sample.copyTo(other);
      for (String word : own(other.read(other.preferencesFile()))) {
        assertFalse(
            said.lines().anyMatch(line -> List.of(line.split("[^\\p{L}_@]+")).contains(word)),
            "a word of a configuration");
      }
    }
  }

  /** The keywords, the tags and the properties of a configuration that Org does not have. */
  private static List<String> own(String preferences) {
    List<String> own = new ArrayList<>();
    boolean inList = false;
    for (String line : preferences.lines().toList()) {
      boolean begins = line.matches("(active|done|persistent|tags) = \\[.*");
      if (begins || inList || line.startsWith("key = \"") && line.length() > 11) {
        Matcher words = Pattern.compile("\"([^\"]+)\"").matcher(line);
        while (words.find()) {
          own.add(words.group(1));
        }
        inList = (begins || inList) && !line.contains("]");
      }
    }
    own.removeAll(List.of("TODO", "DONE", "NEXT"));
    assertTrue(own.size() > 10, "the words are read");
    return own;
  }
}
