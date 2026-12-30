package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.ListCell;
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
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.Banner.Subject;
import orgami.app.model.Banner.Tone;
import orgami.app.model.Findings;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarModel;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Concern;
import orgami.engine.preferences.InterfacePreferences;

/** Which banners the window shows if there are too many, and where the others are. */
@ExtendWith(HeadlessFx.class)
class BannersTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path work;
  private Path home;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    work = files.write("work/a.org", "* TODO At work\n");
    home = files.write("home/a.org", "* TODO At home\n");
    files.write("work/b.org", "* TODO Other\n");
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open() {
    files.preferences(
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(work.getParent())
            + ", "
            + TestWorkspace.quoted(home.getParent())
            + "]\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n");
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
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private void show(Tone tone, String... titles) {
    for (String title : titles) {
      show(
          new Banner(
              tone,
              new Subject(Subject.Kind.WRITE, Optional.empty(), title),
              title,
              "Why",
              List.of()));
    }
  }

  private static Subject about(Path file, String reason) {
    return Subject.ofReason(file, reason, Concern.ofFile("x"));
  }

  private void show(Banner banner) {
    HeadlessFx.run(() -> window.banners().show(banner));
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> shown() {
    return HeadlessFx.call(() -> window.banners().banners().stream().map(Banner::title).toList());
  }

  private String more() {
    return HeadlessFx.call(() ->
        all(window.banners())
            .filter(Hyperlink.class::isInstance)
            .map(node -> ((Hyperlink) node).getText())
            .findFirst()
            .orElse(""));
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(BannersTest::all))
        : Stream.of(node);
  }

  /** Closes the banner at a place. */
  private void closeBanner(int place) {
    HeadlessFx.click(
        HeadlessFx.call(() -> window.banners().getChildren().get(place).lookup(".icon-button")));
    HeadlessFx.awaitLayout(scene);
  }

  private List<Findings.Finding> notMade() {
    return HeadlessFx.call(() ->
        workbench.diagnostics().panel().findings().groups().stream()
            .filter(group -> group.kind() == Findings.Kind.NOT_MADE)
            .flatMap(group -> group.findings().stream())
            .toList());
  }

  private void awaitNotMade(String... titles) {
    HeadlessFx.waitUntil(
        "notices",
        () ->
            workbench.diagnostics().panel().findings().groups().stream()
                .filter(group -> group.kind() == Findings.Kind.NOT_MADE)
                .flatMap(group -> group.findings().stream())
                .map(Findings.Finding::text)
                .toList()
                .equals(List.of(titles)));
  }

  private boolean statusSays(int count) {
    return HeadlessFx.call(() ->
        all(scene.lookup(".status-bar"))
            .anyMatch(node ->
                node instanceof Hyperlink link
                    && link.isVisible()
                    && link.getText().equals(messages.count("count.diagnostics", count))));
  }

  // --- Which gives way -----------------------------------------------------------

  @Test
  void aFourthRefusalWaitsForAPlace() {
    open();
    show(Tone.REFUSAL, "one", "two", "three");
    assertEquals("", more());
    show(Tone.REFUSAL, "four");
    assertEquals(List.of("four", "three", "two"), shown());
    assertEquals("and 1 more, in the list of notices", more());
    show(Tone.UNCONFIRMED, "five");
    assertEquals(List.of("five", "four", "three"), shown());
    assertEquals("and 2 more, in the list of notices", more());

    // Closed is closed, and the next one comes up.
    closeBanner(1);
    assertEquals(List.of("five", "three", "two"), shown());
    assertEquals("and 1 more, in the list of notices", more());
    closeBanner(0);
    assertEquals(List.of("three", "two", "one"), shown());
    assertEquals("", more());
    closeBanner(0);
    closeBanner(0);
    closeBanner(0);
    assertEquals(List.of(), shown());
    assertEquals(0.0, HeadlessFx.call(() -> window.banners().getHeight()), 0.01);
  }

  @ParameterizedTest
  @EnumSource(names = {"REFUSAL", "UNCONFIRMED"})
  void threeWarningsDoNotDropWhatMustBeSeen(Tone tone) {
    open();
    show(tone, "refused");
    show(Tone.WARNING, "one", "two", "three");
    assertEquals(List.of("three", "two", "refused"), shown());
    // The warning that went is not waiting.
    assertEquals("", more());
    closeBanner(0);
    assertEquals(List.of("two", "refused"), shown());
  }

  @Test
  void theLeastGoesFirstAndTheOldestOfEquals() {
    open();
    show(Tone.WARNING, "warning");
    show(Tone.INFORMATION, "information");
    show(Tone.REMINDER, "reminder");
    show(Tone.WARNING, "two");
    assertEquals(List.of("two", "information", "warning"), shown());
    show(Tone.WARNING, "three");
    assertEquals(List.of("three", "two", "warning"), shown());
    show(Tone.INFORMATION, "late");
    assertEquals(List.of("three", "two", "warning"), shown());
    show(Tone.WARNING, "four");
    assertEquals(List.of("four", "three", "two"), shown());
    show(Tone.REFUSAL, "a", "b", "c", "d");
    assertEquals(List.of("d", "c", "b"), shown());
    show(Tone.WARNING, "five");
    assertEquals(List.of("d", "c", "b"), shown());
    assertEquals("and 1 more, in the list of notices", more());
  }

  @Test
  void informationThatLeavesByItselfTakesNothingWithIt() {
    open();
    show(Tone.REFUSAL, "refused");
    show(Tone.INFORMATION, "one", "two", "three");
    assertEquals(List.of("three", "two", "refused"), shown());
    HeadlessFx.waitUntil(
        "read", Duration.ofSeconds(30), () -> window.banners().banners().size() == 1);
    assertEquals(List.of("refused"), shown());
  }

  /** The information comes last: whatever else had a time would be gone before it. */
  @ParameterizedTest
  @CsvSource({"REMINDER, WARNING", "UNCONFIRMED, REFUSAL"})
  void nothingButInformationLeavesByItself(Tone first, Tone second) {
    open();
    show(first, "first");
    show(second, "second");
    show(Tone.INFORMATION, "information");
    assertEquals(List.of("information", "second", "first"), shown());
    HeadlessFx.waitUntil(
        "read",
        Duration.ofSeconds(30),
        () ->
            window.banners().banners().stream()
                .noneMatch(banner -> banner.tone() == Tone.INFORMATION));
    assertEquals(List.of("second", "first"), shown());
  }

  @Test
  void theFocusStaysOnABannerWhenAnotherComesAndGoes() {
    open();
    show(Tone.REFUSAL, "one", "two");
    Node button =
        HeadlessFx.call(() -> window.banners().getChildren().get(1).lookup(".icon-button"));
    HeadlessFx.run(button::requestFocus);
    show(Tone.REFUSAL, "three", "two");
    assertEquals(List.of("two", "three", "one"), shown());
    closeBanner(0);
    HeadlessFx.run(button::requestFocus);
    show(Tone.WARNING, "four");
    assertEquals(button, HeadlessFx.call(scene::getFocusOwner));
  }

  // --- Where the others are ---------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theNumberOfTheOthersLeadsToTheList(Language language) {
    messages = Messages.load(language);
    open();
    assertFalse(statusSays(1));
    String text = messages.text("write.changed-on-disk");
    for (String name : List.of("1.org", "2.org", "3.org", "4.org")) {
      show(
          new Banner(
              Tone.REFUSAL,
              about(work.resolveSibling(name), text),
              messages.text("write.refused.title", "work/" + name),
              text,
              List.of()));
    }
    show(
        new Banner(
            Tone.REFUSAL,
            about(work, text),
            messages.text("write.refused.title", "work/a.org"),
            text,
            List.of()));
    String two =
        language == Language.ENGLISH
            ? "and 2 more, in the list of notices"
            : "et 2 autres, dans la liste des remarques";
    assertEquals(two, more());
    assertTrue(statusSays(5));

    HeadlessFx.click(HeadlessFx.call(() -> scene.lookup(".banner-more > .hyperlink")));
    HeadlessFx.waitUntil("list", () -> workbench.diagnostics().panel().findings().count() == 5);
    HeadlessFx.awaitLayout(scene);
    List<Findings.Finding> listed = notMade();
    assertEquals(messages.text("write.refused.title", "work/1.org"), listed.getLast().text());
    assertEquals(text, listed.getLast().place());
    Snapshots.save("banners-more-" + language.name().toLowerCase(Locale.ROOT), scene);

    // The list follows what the user closes, and a line leads to the file.
    closeBanner(1);
    HeadlessFx.waitUntil("one less", () -> workbench.diagnostics().panel().findings().count() == 4);
    assertTrue(statusSays(4));
    HeadlessFx.run(() -> {
      workbench.diagnostics().panel().select(listed.getFirst());
      workbench.diagnostics().panel().requestFocus();
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("file", () -> workbench.diagnostics().node().getScene() == null);
  }

  @Test
  void whatIsSaidOfNoFileLeadsNowhere() {
    open();
    show(Tone.REFUSAL, "one");
    show(Tone.WARNING, "warning");
    HeadlessFx.run(window.commands().get(CommandId.SHOW_DIAGNOSTICS)::run);
    awaitNotMade("one");
    HeadlessFx.run(() -> {
      workbench.diagnostics().panel().select(notMadeNow().getFirst());
      workbench.diagnostics().panel().requestFocus();
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
    awaitNotMade("one");
  }

  private List<Findings.Finding> notMadeNow() {
    return workbench.diagnostics().panel().findings().groups().getFirst().findings();
  }

  // --- What a banner is about ----------------------------------------------------------

  private void markDone(String title) {
    HeadlessFx.waitUntil(
        title,
        () ->
            workbench.list().list().listProperty().get().items().stream()
                .anyMatch(item -> item instanceof EntryRow row && row.plainTitle().equals(title)));
    HeadlessFx.run(() -> {
      workbench.list().list().requestFocus();
      assertTrue(workbench.list().list().select(row -> row.plainTitle().equals(title)));
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(window.commands().get(CommandId.MARK_DONE)::run);
  }

  private void openList() {
    HeadlessFx.click(
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof SidebarModel.Row row
                        && row.label().equals("All"))
                .findFirst()
                .orElseThrow()));
    HeadlessFx.awaitLayout(scene);
  }

  @Test
  void twoFilesOfOneNameHaveABannerEach() throws Exception {
    for (Path file : List.of(work, home)) {
      Systems.protect(file, true);
    }
    open();
    openList();
    markDone("At work");
    HeadlessFx.waitUntil("refusal", () -> window.banners().banners().size() == 1);
    markDone("At home");
    HeadlessFx.waitUntil("both", () -> window.banners().banners().size() == 2);
    assertEquals(
        List.of(
            TestWorkspace.shown("home/a.org was not changed"),
            TestWorkspace.shown("work/a.org was not changed")),
        shown());

    // The same again says nothing new; good news of one file is none of the other.
    markDone("At work");
    HeadlessFx.waitUntil(
        "again", () -> window.banners().banners().getFirst().title().startsWith("work"));
    assertEquals(
        List.of(
            TestWorkspace.shown("work/a.org was not changed"),
            TestWorkspace.shown("home/a.org was not changed")),
        shown());
    Systems.protect(work, false);
    session.refresh();
    TestWorkspace.await(
        session, state -> state.content().files().get(work).readOnlyReasons().isEmpty());
    markDone("At work");
    HeadlessFx.waitUntil("written", () -> window.banners().banners().size() == 1);
    assertEquals(List.of(TestWorkspace.shown("home/a.org was not changed")), shown());
  }

  @Test
  void anotherReasonIsNotLostAndTheSameIsSaidOnce() {
    open();
    for (String reason : List.of("locked", "gone", "locked")) {
      show(new Banner(Tone.REFUSAL, about(work, reason), "a.org", reason, List.of()));
    }
    assertEquals(
        List.of("locked", "gone"),
        HeadlessFx.call(() -> window.banners().banners().stream().map(Banner::text).toList()));
    show(new Banner(Tone.UNCONFIRMED, about(work, "flush"), "a.org", "flush", List.of()));
    HeadlessFx.run(() -> window.banners().clearSettled(Concern.ofFile("x"), Optional.of(work)));
    assertEquals(1, shown().size());
  }
}
