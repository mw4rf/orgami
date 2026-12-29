package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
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
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Findings;
import orgami.app.model.Findings.Finding;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.OutlinePage;
import orgami.app.work.Background;
import orgami.engine.preferences.InterfacePreferences;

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
          new Workbench(window, session, Background.standard(), messages, (_, _, _, _) -> {});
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

  // --- Diagnostics -----------------------------------------------------------

  private Findings awaitFindings() {
    HeadlessFx.waitUntil("findings", () -> workbench.diagnostics().panel().findings().count() > 0);
    HeadlessFx.awaitLayout(scene);
    return fx(() -> workbench.diagnostics().panel().findings());
  }

  private SessionState state() {
    return fx(() -> session.stateProperty().get());
  }

  /** The number of the smoke check, of the status bar and of the page is one. */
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
    assertEquals(47, Findings.count(state()));
    Snapshots.save("notices-demo" + suffix(language), scene);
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
            + "\"]\n[[property]]\nkey = \"PRICE\"\ntype = \"decimal\"\n"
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
        EnumSet.allOf(Findings.Kind.class),
        findings.groups().stream().map(Findings.Group::kind).collect(Collectors.toSet()));
    assertEquals(Findings.count(state()), findings.count());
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
}
