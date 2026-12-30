package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.DiffView;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.DiffRows.TextRow;
import orgami.app.model.Findings;
import orgami.app.model.Findings.Finding;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarModel;
import orgami.app.session.Session;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.BackupSheet;
import orgami.app.views.OutlinePage;
import orgami.engine.preferences.InterfacePreferences;
import orgami.orgcore.edit.LineDiff;
import orgami.store.WritePolicy;

/**
 * The states of plan/UI.md §10 that concern the safety of the files: the notices, the dry run, the
 * details of a write and the backups. The window, the session and the coordinator are the real
 * ones, on files in a temporary directory.
 */
@ExtendWith(HeadlessFx.class)
class SafetyStatesTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private static final String ALL =
      "\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";

  /** Opens the window on a file, with a view that lists all of its entries. */
  private void open(String text, String settings) {
    file = files.write("a.org", text);
    files.preferences(settings + "\n[workspace]\nroots = [\"" + files.root() + "\"]\n" + ALL);
    show();
  }

  private void openDemo() {
    files.withDemo();
    file = files.demo();
    show();
  }

  private void show() {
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
    HeadlessFx.show(window.stage(), 1000, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private static <T> T fx(Callable<T> question) {
    if (!Platform.isFxApplicationThread()) {
      return HeadlessFx.call(question);
    }
    try {
      return question.call();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(SafetyStatesTest::all))
        : Stream.of(node);
  }

  private Stream<String> texts() {
    return all(scene.getRoot())
        .filter(node -> node instanceof Labeled && node.isVisible())
        .map(node -> ((Labeled) node).getText())
        .filter(Objects::nonNull);
  }

  private void awaitText(String text) {
    HeadlessFx.waitUntil(text, () -> texts().anyMatch(text::equals));
    HeadlessFx.awaitLayout(scene);
  }

  private static String suffix(Language language) {
    return "-" + language.name().toLowerCase(Locale.ROOT);
  }

  // --- A command cut short ---------------------------------------------------

  /**
   * Leaves the record of a command, as a stop does, and says what the journal has of it: nothing.
   */
  private void leaveRecord(String record) throws IOException {
    Path commands = Files.createDirectories(files.data().resolve("commands"));
    Files.writeString(commands.resolve("commands.toml"), record);
  }

  @ParameterizedTest
  @EnumSource
  void aCommandCutShortIsToldOnceInABannerAndInTheNotices(Language language) throws Exception {
    messages = Messages.load(language);
    Path other = files.write("b.org", "* B\n").toRealPath();
    Path first = files.write("a.org", "* A\n").toRealPath();
    leaveRecord(
        """
        version = 1

        [[command]]
        id = "00000000-0000-4000-8000-000000000001"
        time = "2024-02-29T14:00:00Z"
        operation = "set-tags"
        course = "undo"
        files = [
        "%s",
        "%s",
        ]
        """
            .formatted(first, other));
    open("* A\n", "");
    HeadlessFx.waitUntil("banner", () -> !window.banners().banners().isEmpty());

    Banner banner = fx(() -> window.banners().banners().getFirst());
    assertEquals(Banner.Tone.UNCONFIRMED, banner.tone());
    assertEquals(messages.text("session.problem.command-stopped.title"), banner.title());
    List<String> lines = banner.text().lines().toList();
    assertEquals(3, lines.size());
    assertTrue(
        lines
            .getFirst()
            .contains(messages.text("stopped.undo", messages.text("operation.name.set-tags"))));
    assertTrue(lines.get(1).startsWith(messages.text("stopped.not-written", "").substring(0, 8)));
    assertTrue(lines.get(1).contains("a.org") && lines.get(1).contains("b.org"));
    run(CommandId.SHOW_DIAGNOSTICS);
    assertTrue(
        awaitFindings().groups().stream()
            .filter(group -> group.kind() == Findings.Kind.NOT_MADE)
            .flatMap(group -> group.findings().stream())
            .anyMatch(finding -> finding.banner().filter(banner::equals).isPresent()));
    HeadlessFx.run(banner.actions().getFirst().run());
    awaitText(banner.text());
    Snapshots.save("command-stopped" + suffix(language), scene);

    session.close();
    session.closed().toCompletableFuture().join();
    try (Stream<Path> left = Files.list(files.data().resolve("commands"))) {
      assertEquals(List.of(), left.toList());
    }
  }

  @Test
  void aRecordThatCannotBeReadIsTold() throws Exception {
    leaveRecord("?");
    open("* A\n", "");
    TestWorkspace.await(session, state -> !state.problems().isEmpty());
    assertEquals(
        List.of(SessionProblem.Kind.COMMAND_UNREADABLE),
        state().problems().stream().map(SessionProblem::kind).toList());
  }

  // --- Diagnostics -----------------------------------------------------------

  private Findings awaitFindings() {
    HeadlessFx.waitUntil("findings", () -> workbench.diagnostics().panel().findings().count() > 0);
    HeadlessFx.awaitLayout(scene);
    return fx(() -> workbench.diagnostics().panel().findings());
  }

  private SessionState state() {
    return fx(() -> session.stateProperty().get());
  }

  /**
   * The number of the smoke check, of the status bar and of the page is one. The keys that are not
   * used in this version are listed and not counted.
   */
  @ParameterizedTest
  @EnumSource
  void theNoticesOfTheDemonstrationAreAsManyAsTheStatusBarSays(Language language) {
    messages = Messages.load(language);
    openDemo();
    HeadlessFx.click(
        fx(() ->
            all(scene.lookup(".status-bar"))
                .filter(node ->
                    node instanceof Labeled label
                        && label.getText().equals(messages.count("count.diagnostics", 47)))
                .findFirst()
                .orElseThrow()));
    assertEquals(47, awaitFindings().count());
    Findings.Group unused = awaitFindings().groups().getLast();
    assertEquals(Findings.Kind.UNUSED_PREFERENCES, unused.kind());
    assertEquals(
        unusedKeysOfTheDemonstration(),
        unused.findings().stream()
            .map(finding -> ((Findings.InPreferences) finding.target()).line())
            .toList());
    assertTrue(
        fx(() ->
            all(scene.lookup(".status-bar"))
                .filter(Labeled.class::isInstance)
                .map(node -> ((Labeled) node).getText())
                .noneMatch(
                    messages.count("count.preference-warnings", unused.findings().size())
                        ::equals)));
    assertEquals(47, Findings.count(state(), List.of()));
    Snapshots.save("notices-demo" + suffix(language), scene);
  }

  /** The lines of what it sets for nothing: ids for whole files, and the keys of its views. */
  private List<Integer> unusedKeysOfTheDemonstration() {
    List<String> lines = files.read(files.preferencesFile()).lines().toList();
    List<Integer> unused = new ArrayList<>();
    String table = "";
    for (int line = 1; line <= lines.size(); line++) {
      String text = lines.get(line - 1);
      if (text.startsWith("[")) {
        table = text;
      } else if (table.startsWith("[ids]") && text.startsWith("ensure = ")
          || table.startsWith("[[view]]") && text.startsWith("key = ")) {
        unused.add(line);
      }
    }
    return unused;
  }

  /** Every kind of notice, and those that are not of the engine. */
  private void openWithEverything() throws Exception {
    files.write(
        "a.org",
        """
        #+SETUPFILE: other.setup
        #+TAGS: known
        * Top
        ** REVIEW one :strange:
        ** REVIEW two
        ** TODO [#a] Three
        :PROPERTIES:
        :ID: same
        :PRICE: much
        :END:
        *** Four
        scheduled: <2024-02-29 Thu>
        *** Five
        :PROPERTIES:
        :ID: same
        :END:
        Some text
        SCHEDULED: <2024-02-29 Mon>
        """);
    files.write(files.root().resolve("bad.org"), new byte[] {'*', ' ', (byte) 0xff, '\n'});
    files.write(files.root().resolve("locked/b.org"), "* B\n".getBytes(StandardCharsets.UTF_8));
    Files.setPosixFilePermissions(files.root().resolve("locked/b.org"), Set.of());
    files.preferences(
        "[strange]\nkey = 1\n[workspace]\nroots = [\""
            + files.root()
            + "\", \""
            + directory.resolve("nowhere")
            + "\"]\n[ids]\nensure = \"file\"\n[[property]]\nkey = \"PRICE\"\ntype = \"decimal\"\n"
            + ALL);
    show();
  }

  @ParameterizedTest
  @EnumSource
  void everyNoticeLeadsToItsPlace(Language language) throws Exception {
    messages = Messages.load(language);
    openWithEverything();
    run(CommandId.SHOW_DIAGNOSTICS);
    Findings findings = awaitFindings();
    assertEquals(
        EnumSet.complementOf(EnumSet.of(Findings.Kind.NOT_MADE)),
        findings.groups().stream().map(Findings.Group::kind).collect(Collectors.toSet()));
    assertEquals(Findings.count(state(), List.of()), findings.count());
    Snapshots.save("notices" + suffix(language), scene);

    for (Findings.Group group : findings.groups()) {
      for (Finding finding : group.findings()) {
        follow(finding);
        switch (finding.target()) {
          case Findings.InFile(Path path, OptionalInt offset) -> {
            awaitText(
                offset.isPresent()
                    ? OutlinePage.title(state(), path)
                    : path.getFileName().toString());
            if (offset.isPresent() && group.kind() != Findings.Kind.SETUP_FILE_IGNORED) {
              HeadlessFx.waitUntil(
                  finding.toString(),
                  () ->
                      workbench.selectedEntriesProperty().get().stream()
                          .anyMatch(entry -> entry.entry().ownSpan().contains(offset.getAsInt())));
              assertEquals(1, fx(() -> workbench.selectedEntriesProperty().get().size()));
            } else {
              assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
            }
          }
          case Findings.InFolder _ -> awaitText(messages.text("problems.title"));
          case Findings.Nowhere _ -> throw new AssertionError("leads nowhere");
          case Findings.InPreferences _ -> {
            HeadlessFx.waitUntil("preferences", () -> preferencesWindow().isPresent());
            HeadlessFx.run(() -> preferencesWindow().orElseThrow().hide());
          }
        }
        run(CommandId.SHOW_DIAGNOSTICS);
        HeadlessFx.awaitLayout(scene);
      }
    }
  }

  private Optional<Window> preferencesWindow() {
    return Window.getWindows().stream()
        .filter(shown ->
            shown instanceof Stage stage
                && stage.isShowing()
                && messages.text("preferences.title").equals(stage.getTitle()))
        .findFirst();
  }

  @Test
  void aNoticeOfThePreferencesOpensTheirWindowOrElseTheProblems() {
    open("* A\n", "[strange]\nkey = 1");
    run(CommandId.SHOW_DIAGNOSTICS);
    Finding finding = awaitFindings().groups().getFirst().findings().getFirst();
    assertTrue(finding.target() instanceof Findings.InPreferences);
    follow(finding);
    HeadlessFx.waitUntil("preferences", () -> preferencesWindow().isPresent());
    assertTrue(fx(() -> texts().noneMatch(messages.text("problems.title")::equals)));
    HeadlessFx.run(() -> preferencesWindow().orElseThrow().hide());

    // As while a sheet is open.
    HeadlessFx.run(() ->
        window.commands().on(CommandId.PREFERENCES, () -> {}, new SimpleBooleanProperty(false)));
    follow(finding);
    awaitText(messages.text("problems.title"));
    assertTrue(fx(() -> preferencesWindow().isEmpty()));
  }

  /** What is only worth a note keeps nobody on the page, and can be read there. */
  @Test
  void aNoteDoesNotKeepThePageOfTheProblems() throws IOException {
    Path missing = directory.resolve("missing");
    files.write("a.org", "* A\n");
    files.preferences(
        "[ids]\nensure = \"file\"\n[workspace]\nroots = [\""
            + files.root()
            + "\", \""
            + missing
            + "\"]\n"
            + ALL);
    show();
    awaitText(messages.text("problems.title"));
    assertTrue(fx(() -> texts().anyMatch(messages.text("problems.notes.title")::equals)));
    assertTrue(fx(() -> texts().noneMatch(messages.text("problems.warnings.title")::equals)));
    Snapshots.save("problems-note", scene);

    Files.createDirectories(missing);
    session.retry();
    HeadlessFx.waitUntil("left", () -> texts().noneMatch(messages.text("problems.title")::equals));
  }

  private void follow(Finding finding) {
    HeadlessFx.run(() -> workbench.diagnostics().panel().select(finding));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      window.stage().requestFocus();
      workbench.diagnostics().panel().requestFocus();
    });
    HeadlessFx.type(KeyCode.ENTER);
  }

  @Test
  void noticesFollowTheFilesAndSayNothingOfTheirText() {
    open("#+TAGS: known\n* Secret title :strange:\nSecret body\n* Other :strange:\n", "");
    run(CommandId.SHOW_DIAGNOSTICS);
    Findings findings = awaitFindings();
    assertEquals(2, findings.count());
    assertFalse((findings + " " + findings.groups()).contains("Secret"));
    assertFalse(findings.groups().getFirst().findings().toString().contains("Secret"));
    assertTrue(fx(() -> texts().noneMatch(text -> text.contains("body"))));

    files.write(file, "* Secret title\n".getBytes(StandardCharsets.UTF_8));
    session.refresh();
    awaitText("Nothing to report");
    Snapshots.save("notices-none", scene);
  }

  // --- Changes ---------------------------------------------------------------

  private void preferences(String settings) {
    files.preferences(settings + "\n[workspace]\nroots = [\"" + files.root() + "\"]\n" + ALL);
  }

  /** Follows new preferences: they are of the next change. */
  private void change(String settings, Predicate<SessionState> until) {
    preferences(settings);
    session.refresh();
    TestWorkspace.await(session, until);
  }

  private Optional<EntryRow> row(String title) {
    return fx(() ->
        workbench.list().list().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .filter(row -> row.plainTitle().equals(title))
            .findFirst());
  }

  private String keyword(String title) {
    return row(title).orElseThrow().keyword().map(word -> word.word()).orElse("");
  }

  private void openList(String text, String settings) {
    open(text, settings);
    HeadlessFx.click(
        fx(() ->
            scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof SidebarModel.Row row
                        && row.label().equals("All"))
                .findFirst()
                .orElseThrow()));
    HeadlessFx.waitUntil("list", () -> workbench.list().list().listProperty().get().size() > 0);
    HeadlessFx.awaitLayout(scene);
  }

  private void select(String title) {
    HeadlessFx.waitUntil(title, () -> row(title).isPresent());
    HeadlessFx.run(() -> {
      workbench.list().list().requestFocus();
      assertTrue(workbench.list().list().select(row -> row.plainTitle().equals(title)));
    });
    HeadlessFx.waitUntil(
        "inspector",
        () ->
            workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().title().equals(title))
                .isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private void choose(String state) {
    ChoiceButton button =
        fx(() ->
            all(scene.getRoot())
                .filter(ChoiceButton.class::isInstance)
                .map(ChoiceButton.class::cast)
                .filter(node -> "State".equals(node.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() ->
        button.getItems().stream()
            .filter(item -> item.getText().equals(state))
            .findFirst()
            .orElseThrow()
            .fire());
  }

  private <T extends Node> Optional<T> shown(Class<T> type) {
    return fx(() -> all(scene.getRoot()).filter(type::isInstance).map(type::cast).findFirst());
  }

  private <T extends Node> T awaitSheet(Class<T> type) {
    HeadlessFx.waitUntil(type.getSimpleName(), () -> shown(type).isPresent());
    HeadlessFx.awaitLayout(scene);
    return shown(type).orElseThrow();
  }

  private <T extends Node> void awaitNo(Class<T> type) {
    HeadlessFx.waitUntil("no " + type.getSimpleName(), () -> shown(type).isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private Button button(String key) {
    return fx(() ->
        all(scene.getRoot())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(node -> messages.text(key).equals(node.getText()))
            // The sheet comes after what it covers.
            .reduce((_, last) -> last)
            .orElseThrow(() -> new AssertionError("no button " + key)));
  }

  private void press(String key) {
    HeadlessFx.waitUntil(key, () -> !button(key).isDisabled());
    HeadlessFx.run(button(key)::fire);
  }

  private void awaitFile(String text) {
    HeadlessFx.waitUntil("file", () -> files.read(file).equals(text));
  }

  private static List<String> changed(DiffView view) {
    return fx(() ->
        view.rows().rows().stream()
            .filter(TextRow.class::isInstance)
            .map(TextRow.class::cast)
            .filter(line -> line.kind() != LineDiff.Kind.KEPT)
            .map(line -> (line.kind() == LineDiff.Kind.ADDED ? "+" : "-") + line.text())
            .toList());
  }

  private void assertUnchanged(Map<Path, String> before) {
    Map<Path, String> now = files.disk();
    assertEquals(
        List.of(),
        Stream.concat(before.keySet().stream(), now.keySet().stream())
            .filter(path -> !before.containsKey(path) || !now.containsKey(path))
            .toList());
    assertEquals(
        List.of(),
        before.keySet().stream()
            .filter(path -> !before.get(path).equals(now.get(path)))
            .map(path -> path + ": " + before.get(path) + " -> " + now.get(path))
            .toList());
  }

  // --- Dry run ---------------------------------------------------------------

  /** Neither the file, nor its time, nor the journal, nor the backups. */
  @Test
  void aDryRunShowsTheChangeAndLeavesTheDiskAsItIs() {
    openList("* TODO A\nText\n* TODO B\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    awaitFile("* DONE A\nText\n* TODO B\n");
    HeadlessFx.waitUntil("undo", () -> !window.commands().get(CommandId.UNDO).disabled().get());
    change("safety.dry_run = true", state -> state.preferences().safety().dryRun());
    // The folder is opened again with the new preferences, which takes the lock of the instance.
    select("B");
    showBackups();
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(BackupSheet.class);
    Map<Path, String> before = files.disk();
    assertTrue(before.keySet().stream().anyMatch(path -> path.toString().contains("journal")));
    assertTrue(before.keySet().stream().anyMatch(path -> path.toString().contains("backups")));

    select("B");
    run(CommandId.MARK_DONE);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    assertEquals(List.of("-* TODO B", "+* DONE B"), changed(sheet.diff()));
    assertTrue(fx(() -> texts().anyMatch("Dry run: nothing was written"::equals)));
    assertTrue(fx(() -> texts().anyMatch(messages.text("change.allowed")::equals)));
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
    assertUnchanged(before);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(ChangeSheet.class);
    // An undo is no exception.
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("banner", () -> !window.banners().banners().isEmpty());
    assertUnchanged(before);
    assertEquals("TODO", keyword("B"));
  }

  @ParameterizedTest
  @EnumSource
  void aDryRunSaysWhatStandsInTheWay(Language language) {
    messages = Messages.load(language);
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    files.write("a.org", "");
    String text =
        "* TODO A\n"
            + "A paragraph that is much longer than the sheet is wide. ".repeat(4)
            + "\nTwo\nThree\nFour\nFive\n* TODO B\n";
    openList(text, "safety.dry_run = true");
    select("A");
    run(CommandId.MARK_DONE);
    awaitSheet(ChangeSheet.class);
    assertTrue(
        fx(() ->
            texts()
                .anyMatch(
                    messages.text(
                            "change.refused", messages.text("policy.emacs.locked", "/x/.#a.org"))
                        ::equals)));
    Snapshots.save("dry-run" + suffix(language), scene);
    assertEquals(text, files.read(file));
  }

  @Test
  void theChangesOfSeveralEntriesAreInOneSheet() {
    files.write("b.org", "* TODO B\n");
    openList("* TODO A\n", "safety.dry_run = true");
    HeadlessFx.run(() -> workbench.list().list().requestFocus());
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.typeShortcut(KeyCode.A);
    HeadlessFx.waitUntil("both", () -> workbench.selectedEntriesProperty().get().size() == 2);
    run(CommandId.MARK_DONE);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    HeadlessFx.waitUntil("two", () -> sheet.pages().size() == 2);
    awaitText("Change 1 of 2");
    assertEquals(List.of("-* TODO A", "+* DONE A"), changed(sheet.diff()));
    press("change.next");
    assertEquals(List.of("-* TODO B", "+* DONE B"), changed(sheet.diff()));
    assertFalse(sheet.pages().toString().contains("a.org"));
  }

  // --- The last change -------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theLastChangeIsShownWithItsDetails(Language language) throws Exception {
    messages = Messages.load(language);
    openList("* TODO A\n* TODO B\n", "");
    assertTrue(fx(() -> window.commands().get(CommandId.SHOW_LAST_CHANGE).disabled().get()));
    select("A");
    run(CommandId.MARK_DONE);
    awaitFile("* DONE A\n* TODO B\n");
    run(CommandId.SHOW_LAST_CHANGE);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    assertEquals(List.of("-* TODO A", "+* DONE A"), changed(sheet.diff()));
    ChangeSheet.Page page = sheet.pages().getFirst();
    assertEquals(file.toRealPath().toString(), page.facts().get(1));
    assertTrue(page.facts().get(2).contains(sha256("* TODO A\n* TODO B\n")));
    assertTrue(page.facts().get(3).contains(sha256("* DONE A\n* TODO B\n")));
    Snapshots.save("last-change" + suffix(language), scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(ChangeSheet.class);

    run(CommandId.UNDO);
    awaitFile("* TODO A\n* TODO B\n");
    HeadlessFx.waitUntil("redo", () -> !window.commands().get(CommandId.REDO).disabled().get());
    run(CommandId.SHOW_LAST_CHANGE);
    assertEquals(List.of("-* DONE A", "+* TODO A"), changed(awaitSheet(ChangeSheet.class).diff()));
  }

  private static String sha256(String text) throws Exception {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  void theLastChangeSaysWhenItsTextIsGone() {
    openList("* TODO A\n", "");
    select("A");
    run(CommandId.MARK_DONE);
    awaitFile("* DONE A\n");
    HeadlessFx.waitUntil("undo", () -> !window.commands().get(CommandId.UNDO).disabled().get());
    files.edit(file, "DONE A", "DONE A, by Emacs");
    run(CommandId.SHOW_LAST_CHANGE);
    awaitSheet(ChangeSheet.class);
    awaitText(messages.text("change.no-diff"));
  }

  // --- Backups ---------------------------------------------------------------

  private static final String FIRST = "* TODO A\nText\n* TODO B\n";
  private static final String SECOND = "* DONE A\nText\n* TODO B\n";
  private static final String THIRD = "* DONE A\nText\n* DONE B\n";

  /** Makes two changes, and shows the backups that they have left. */
  private BackupSheet openBackups(String settings) {
    openList(FIRST, settings);
    for (String title : List.of("A", "B")) {
      select(title);
      run(CommandId.MARK_DONE);
      awaitFile(title.equals("A") ? SECOND : THIRD);
      HeadlessFx.waitUntil("shown", () -> keyword(title).equals("DONE"));
    }
    return showBackups();
  }

  private BackupSheet showBackups() {
    run(CommandId.SHOW_BACKUPS);
    BackupSheet sheet = awaitSheet(BackupSheet.class);
    HeadlessFx.waitUntil("backups", () -> !sheet.list().getItems().isEmpty());
    HeadlessFx.awaitLayout(scene);
    return sheet;
  }

  /** Selects the oldest backup, by the keyboard. */
  private void chooseOldest(BackupSheet sheet) {
    HeadlessFx.run(sheet::requestFocus);
    HeadlessFx.type(KeyCode.END);
    awaitDiff(sheet, List.of("-* DONE A", "+* TODO A", "-* DONE B", "+* TODO B"));
  }

  private void awaitDiff(BackupSheet sheet, List<String> lines) {
    HeadlessFx.waitUntil("" + lines.size(), () -> changed(sheet.diff()).equals(lines));
    HeadlessFx.awaitLayout(scene);
  }

  @ParameterizedTest
  @EnumSource
  void aBackupIsComparedRestoredAndTheRestorationUndone(Language language) {
    messages = Messages.load(language);
    BackupSheet sheet = openBackups("");
    assertEquals(2, fx(() -> sheet.list().getItems().size()));
    awaitDiff(sheet, List.of("-* DONE B", "+* TODO B"));
    chooseOldest(sheet);
    assertTrue(fx(() -> texts().noneMatch(messages.text("change.allowed")::equals)));
    Snapshots.save("backups" + suffix(language), scene);
    assertEquals(THIRD, files.read(file));

    press("backups.restore");
    awaitFile(FIRST);
    awaitNo(BackupSheet.class);
    HeadlessFx.waitUntil("shown", () -> keyword("A").equals("TODO"));
    assertEquals(List.of(), fx(() -> window.banners().banners()));

    // It made a backup of its own.
    BackupSheet after = showBackups();
    assertEquals(3, fx(() -> after.list().getItems().size()));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(BackupSheet.class);
    run(CommandId.UNDO);
    awaitFile(THIRD);
    run(CommandId.REDO);
    awaitFile(FIRST);
  }

  /** The file is compared again, the reason stays, and the restoration can then be made. */
  @ParameterizedTest
  @EnumSource
  void aRestorationIsRefusedWhenTheFileHasChanged(Language language) {
    messages = Messages.load(language);
    BackupSheet sheet = openBackups("");
    chooseOldest(sheet);
    files.edit(file, "Text\n", "Text of Emacs\n");
    String foreign = files.read(file);
    press("backups.restore");
    awaitText(messages.text("restore.changed-since"));
    assertEquals(foreign, files.read(file));
    awaitDiff(
        sheet,
        List.of("-* DONE A", "-Text of Emacs", "-* DONE B", "+* TODO A", "+Text", "+* TODO B"));
    assertTrue(fx(() -> texts().anyMatch(messages.text("restore.changed-since")::equals)));
    Snapshots.save("backups-refused" + suffix(language), scene);

    press("backups.restore");
    awaitFile(FIRST);
    awaitNo(BackupSheet.class);
    run(CommandId.UNDO);
    awaitFile(foreign);
  }

  @Test
  void aRestorationHeedsTheLockOfEmacs() throws IOException {
    BackupSheet sheet = openBackups("emacs.lock_files = \"refuse\"");
    Path lock = files.root().toRealPath().resolve(".#a.org");
    Files.createSymbolicLink(lock, Path.of("ann@elsewhere.invalid.7:1"));
    chooseOldest(sheet);
    assertTrue(fx(() -> texts().anyMatch(text -> text.contains(".#a.org"))));
    press("backups.restore");
    HeadlessFx.waitUntil("anyway", () -> button("backups.anyway").isVisible());
    assertEquals(THIRD, files.read(file));
    press("backups.anyway");
    awaitFile(FIRST);
    awaitNo(BackupSheet.class);
    // Written, with a remark.
    HeadlessFx.waitUntil("remark", () -> window.banners().banners().size() == 1);
    assertTrue(Files.isSymbolicLink(lock));
  }

  @Test
  void aDryRunRestoresNothing() {
    BackupSheet sheet = openBackups("");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(BackupSheet.class);
    change("safety.dry_run = true", state -> state.preferences().safety().dryRun());
    BackupSheet dry = showBackups();
    Map<Path, String> before = files.disk();
    chooseOldest(dry);
    press("backups.restore");
    awaitText(messages.text("write.dry-run.title"));
    assertUnchanged(before);
    assertFalse(sheet.toString().contains("Text"));
  }

  @Test
  void aBackupThatIsGoneIsSaidToBe() throws IOException {
    BackupSheet sheet = openBackups("");
    chooseOldest(sheet);
    Files.delete(fx(() -> sheet.list().getItems().getLast().location()));
    press("backups.restore");
    awaitText(messages.text("restore.backup-gone"));
    assertEquals(THIRD, files.read(file));
    assertTrue(fx(() -> button("backups.restore").isDisabled()));
  }

  /** The last newline of the backup is missing, and that of the file was removed as well. */
  @Test
  void aBackupThatTheGateRefusesIsShownWithItsPlace() {
    openList("* TODO A\n* TODO B", "");
    select("A");
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("written", () -> files.read(file).startsWith("* DONE A"));
    HeadlessFx.waitUntil("shown", () -> keyword("A").equals("DONE"));
    files.write(file, "* DONE A\n* TODO C".getBytes(StandardCharsets.UTF_8));
    BackupSheet sheet = showBackups();
    HeadlessFx.waitUntil("compared", () -> !sheet.diff().rows().rows().isEmpty());
    String place = fx(() -> sheet.list().getItems().getFirst().location().toString());
    assertTrue(fx(() -> texts().anyMatch(text -> text.contains(place))));
    assertTrue(fx(() -> button("backups.restore").isDisabled()));
  }

  @Test
  void aFileWithoutBackupSaysSo() {
    openList("* TODO A\n", "");
    select("A");
    run(CommandId.SHOW_BACKUPS);
    awaitSheet(BackupSheet.class);
    awaitText(messages.text("backups.none"));
    assertTrue(fx(() -> button("backups.restore").isDisabled()));
  }

  // --- A note whose change is refused ----------------------------------------

  private static final String NOTED = "#+TODO: TODO WAIT(w@) | DONE\n";

  private NoteSheet typeNote(String text) {
    choose("WAIT");
    NoteSheet sheet = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> sheet.text().setText(text));
    return sheet;
  }

  private NoteSheet awaitReturn(NoteSheet first) {
    HeadlessFx.waitUntil(
        "note again", () -> shown(NoteSheet.class).filter(sheet -> sheet != first).isPresent());
    HeadlessFx.awaitLayout(scene);
    return shown(NoteSheet.class).orElseThrow();
  }

  /** What another program wrote is neither lost nor in the way of a second attempt. */
  @Test
  void aNoteComesBackWithTheReasonAndCanBeSavedAgain() {
    openList(NOTED + "* TODO A\nText\n* TODO B\n", "");
    select("A");
    NoteSheet first = typeNote("Two hours\nof typing.");
    files.edit(file, "Text\n", "Other text\n");
    String foreign = files.read(file);
    HeadlessFx.typeShortcut(KeyCode.ENTER);

    NoteSheet again = awaitReturn(first);
    assertEquals("Two hours\nof typing.", fx(() -> again.text().getText()));
    assertTrue(
        fx(() -> texts().anyMatch(messages.text("operation.entry-content-changed")::equals)));
    assertEquals(foreign, files.read(file));
    assertEquals("TODO", keyword("A"));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    Snapshots.save("note-refused", scene);

    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("of typing."));
    awaitNo(NoteSheet.class);
    String text = files.read(file);
    assertTrue(text.contains("* WAIT A\n"));
    assertTrue(text.contains("Other text\n"));
    assertTrue(text.contains("Two hours"));
  }

  @Test
  void aNoteThatIsGivenUpLeavesTheRowAsItIs() {
    openList(NOTED + "* TODO A\nText\n", "");
    select("A");
    NoteSheet first = typeNote("Typed");
    files.edit(file, "Text\n", "Other text\n");
    String foreign = files.read(file);
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    awaitReturn(first);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNo(NoteSheet.class);
    assertEquals(foreign, files.read(file));
    assertEquals("TODO", keyword("A"));
  }

  @Test
  void aNoteThatThePolicyRefusesCanBeWrittenAnyway() {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    openList(NOTED + "* TODO A\n", "");
    select("A");
    NoteSheet first = typeNote("Typed");
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    awaitReturn(first);
    assertEquals(NOTED + "* TODO A\n", files.read(file));
    press("write.anyway");
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("Typed"));
    awaitNo(NoteSheet.class);
  }

  /** While the preferences have an error nothing is written, and the text waits. */
  @Test
  void aNoteOutlivesAnErrorOfThePreferences() {
    openList(NOTED + "* TODO A\n", "");
    select("A");
    NoteSheet first = typeNote("Typed");
    change("agenda = 3", SessionState::hasInvalidPreferences);
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    NoteSheet second = awaitReturn(first);
    assertTrue(
        fx(() -> texts().anyMatch(messages.text("write.blocked.invalid-preferences")::equals)));
    change("", state -> !state.hasInvalidPreferences());
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil("written", () -> files.read(file).contains("Typed"));
    awaitNo(NoteSheet.class);
    assertFalse(second.toString().contains("Typed"));
  }
}
