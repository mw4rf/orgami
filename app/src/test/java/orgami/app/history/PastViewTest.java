package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.git.TextContent;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.orgcore.text.Span;

/** The bar and the versions over an editor, with versions that no repository has. */
@ExtendWith(HeadlessFx.class)
class PastViewTest {
  private static final Version.Origin MINE = new Version.Origin.ThisMachine();
  private static final Version.Origin ADA = new Version.Origin.OtherAuthor("Ada");
  private static final String NOW = "* Walk\nThe long way.\n* Read\nTwo pages.\n* Rest\nLate.\n";
  private static final String BEFORE = "* Read\nOne page.\n* Walk\nThe short way.\n";
  private static final String FIRST = "* TODO Walk\nSome way.\n";

  @TempDir private Path directory;
  private final FakeVersions versions = new FakeVersions();
  private final List<Path> opened = new ArrayList<>();
  private TestWorkspace files;
  private Session session;
  private Path file;
  private Path other;
  private OrgEditor today;
  private PastView past;
  private Scene scene;

  @BeforeEach
  void prepare() {
    versions.older(MINE, NOW).older(ADA, BEFORE).older(MINE, FIRST);
    files = new TestWorkspace(directory);
    file = files.write("a.org", NOW);
    other = files.write("b.org", "* Other\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    Messages messages = Messages.load(Language.ENGLISH);
    HeadlessFx.run(() -> {
      Background background = new Background(files.work);
      today = new OrgEditor(messages);
      today.setImages(background, files.root());
      past =
          new PastView(
              today,
              versions,
              background,
              messages,
              Clock.fixed(FakeVersions.LAST, ZoneOffset.UTC),
              new PastView.Host() {
                @Override
                public void edit(Path note, Runnable then) {
                  opened.add(note);
                  put(note);
                  then.run();
                }

                @Override
                public SessionState state() {
                  return session.stateProperty().get();
                }
              });
      past.reader().setImages(background, files.root());
      put(file);
    });
    scene = Snapshots.show((Parent) past.node(), 1000, 500);
    HeadlessFx.run(today::requestFocus);
  }

  @AfterEach
  void close() {
    versions.held.countDown();
    versions.textHeld.countDown();
    HeadlessFx.run(() -> {
      past.forget();
      scene.getWindow().hide();
    });
    files.close();
  }

  private void put(Path note) {
    SessionState state = session.stateProperty().get();
    today.open(Passage.wholeFile(state.content().outline(note).orElseThrow()), state);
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

  private void show() {
    HeadlessFx.run(() -> past.show(file));
  }

  private void showAll() {
    show();
    awaitList(versions.versions.size());
  }

  private void awaitList(int size) {
    HeadlessFx.waitUntil(
        "list", () -> past.versions().size() == size && !past.loadingProperty().get());
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitShown(int index) {
    VersionId id = versions.versions.get(index).id();
    HeadlessFx.waitUntil(
        "version " + index,
        () -> past.shownProperty().get().filter(version -> version.id().equals(id)).isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private void open(int index, Sight sight) {
    HeadlessFx.run(
        () -> past.open(file, versions.versions.get(index).id(), sight, new Against.Before()));
    awaitShown(index);
  }

  private void key(KeyCode code) {
    HeadlessFx.run(() ->
        scene
            .getFocusOwner()
            .fireEvent(
                new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    HeadlessFx.awaitLayout(scene);
  }

  private boolean isPast() {
    return fx(() -> past.pastProperty().get());
  }

  private boolean says(String text) {
    return fx(() ->
        past.bar().lookupAll(".label").stream()
            .filter(node -> node.isVisible() && node.getParent().isVisible())
            .map(node -> ((javafx.scene.control.Labeled) node).getText())
            .anyMatch(said -> said != null && said.contains(text)));
  }

  private void awaitSaid(String text) {
    HeadlessFx.waitUntil("said: " + text, () -> says(text));
  }

  // --- Going through the versions ----------------------------------------------

  @Test
  void theKeysGoThroughTheVersionsAndBack() {
    showAll();
    key(KeyCode.LEFT);
    awaitShown(0);
    key(KeyCode.LEFT);
    awaitShown(1);
    assertEquals(BEFORE, fx(() -> past.reader().text()));
    key(KeyCode.RIGHT);
    awaitShown(0);
    key(KeyCode.HOME);
    awaitShown(2);
    key(KeyCode.LEFT);
    assertEquals(FIRST, fx(() -> past.reader().text()));
    key(KeyCode.END);
    assertFalse(isPast());
    assertTrue(fx(() -> past.isShowing()));
    key(KeyCode.LEFT);
    awaitShown(0);
    key(KeyCode.ESCAPE);
    assertFalse(isPast());
    assertTrue(fx(() -> past.isShowing()));
    key(KeyCode.ESCAPE);
    assertFalse(fx(() -> past.isShowing()));
    assertTrue(fx(() -> today.focusedProperty().get()), "the text has the keyboard again");
    assertEquals(0, versions.open.get());
  }

  @Test
  void aClickOnAMarkGoesToItsVersion() {
    showAll();
    HeadlessFx.click(
        fx(() ->
            past.bar().strip().marks().stream()
                .filter(mark -> mark.index() == 1)
                .findFirst()
                .orElseThrow()));
    awaitShown(1);
    assertEquals(BEFORE, fx(() -> past.textProperty().get().orElseThrow().text()));
  }

  @Test
  void theBarSaysWhichVersionItIsAndWhatItChanged() {
    showAll();
    awaitSaid("no change in the text");
    open(1, new Sight.Nothing());
    awaitSaid("· Ada");
    assertTrue(says("read only"));
    awaitSaid("entry added");
    open(2, new Sight.Nothing());
    awaitSaid("the first version");
  }

  @Test
  void aStepKeepsTheEntryOfTheCaret() {
    showAll();
    HeadlessFx.run(() -> today.select(new Span(NOW.indexOf("long"), NOW.indexOf("long"))));
    key(KeyCode.LEFT);
    awaitShown(0);
    key(KeyCode.LEFT);
    awaitShown(1);
    assertEquals(BEFORE.indexOf("short"), fx(() -> past.reader().caretInFile()));
  }

  @Test
  void anEntryAndARangeAreGoneTo() {
    open(1, new Sight.Entry(Optional.empty(), List.of("Walk")));
    assertEquals(BEFORE.indexOf("* Walk"), fx(() -> past.reader().caretInFile()));
    int at = BEFORE.indexOf("One");
    open(0, new Sight.Range(new Span(at, at + 3)));
    assertTrue(fx(() -> past.reader().caretInFile()) == at + 3);
  }

  @Test
  void anotherNoteIsOpenedFirst() {
    HeadlessFx.run(() -> put(other));
    open(1, new Sight.Nothing());
    assertEquals(List.of(file), opened);
    assertEquals(BEFORE, fx(() -> past.reader().text()));
  }

  @Test
  void aVersionThatIsNotThereIsSaidAndTheNoteStaysAsItIs() {
    HeadlessFx.run(() ->
        past.open(
            file,
            new VersionId.Commit("f".repeat(40), "a.org"),
            new Sight.Nothing(),
            new Against.Before()));
    awaitSaid("was not found");
    assertFalse(isPast());
    assertTrue(fx(() -> today.node().isVisible()));
  }

  /** One that did not touch the note, between the second version and the third. */
  @Test
  void aVersionThatTheBarLeavesOutIsShownUnderItsOwnWords() {
    Version second = versions.versions.get(1);
    Version plan =
        new Version(
            new VersionId.Commit("f".repeat(40), "a.org"),
            second.instant().plusSeconds(60),
            MINE,
            Optional.of("The plan"),
            Optional.empty());
    versions.texts.put(plan.id(), versions.texts.get(second.id()));
    HeadlessFx.run(() -> past.open(file, plan));
    HeadlessFx.waitUntil("shown", () -> past.shownProperty().get().equals(Optional.of(plan)));
    awaitSaid("The plan");
    assertEquals(BEFORE, fx(() -> past.reader().text()));
    assertEquals(OptionalInt.of(1), fx(() -> past.bar().selected()));
    assertEquals(3, fx(() -> past.versions().size()), "the bar has no more versions than before");
    assertEquals(Optional.of(second), fx(() -> past.before(plan)));
    awaitSaid(Messages.load(Language.ENGLISH).text("history.changes.none"));
    HeadlessFx.run(() -> past.bar().focus());
    key(KeyCode.RIGHT);
    awaitShown(0);
    assertFalse(says("The plan"));
  }

  @Test
  void whatAVersionIsComparedWithIsKept() {
    Against given = new Against.Given(versions.versions.get(2).id());
    HeadlessFx.run(
        () -> past.open(file, versions.versions.get(0).id(), new Sight.Nothing(), given));
    awaitShown(0);
    assertEquals(given, fx(() -> past.againstProperty().get()));
    HeadlessFx.run(() -> past.bar().focus());
    key(KeyCode.LEFT);
    awaitShown(1);
    assertEquals(new Against.Before(), fx(() -> past.againstProperty().get()));
    assertEquals(
        Optional.of(versions.versions.get(2)), fx(() -> past.before(versions.versions.get(1))));
  }

  // --- The text ------------------------------------------------------------------

  @Test
  void whatWasTypedAndItsPlaceAreThereAgainAfterAVisit() {
    HeadlessFx.run(() -> today.select(new Span(9, 9)));
    HeadlessFx.run(() -> control().type("very "));
    String typed = fx(() -> today.text());
    int caret = fx(() -> today.caretInFile());
    showAll();
    open(1, new Sight.Nothing());
    assertEquals(BEFORE, fx(() -> past.reader().text()));
    HeadlessFx.run(past::backToNow);
    assertEquals(typed, fx(() -> today.text()));
    assertEquals(caret, fx(() -> today.caretInFile()));
    assertTrue(fx(() -> today.isModified()));
    assertTrue(fx(() -> today.canUndo()));
    assertEquals(NOW, files.read(file));
  }

  private orgami.app.editor.EditorControl control() {
    return (orgami.app.editor.EditorControl) today.node().lookup(".org-editor");
  }

  @Test
  void aContentThatIsNoTextIsSaid() {
    versions.texts.put(versions.versions.get(1).id(), new TextContent.NotText(0));
    showAll();
    open(1, new Sight.Nothing());
    assertTrue(fx(() -> past.textProperty().get().isEmpty()));
    assertTrue(isPast());
    assertFalse(fx(() -> today.node().isVisible()));
    assertTrue(fx(() -> past.reader().node().getScene() == null));
    HeadlessFx.run(past::backToNow);
    assertTrue(fx(() -> today.node().isVisible()));
  }

  @Test
  void aTextThatCannotBeReadLeavesWhatIsShown() {
    showAll();
    open(1, new Sight.Nothing());
    versions.textBroken = true;
    key(KeyCode.LEFT);
    awaitSaid("could not be read");
    assertEquals(versions.versions.get(1), fx(() -> past.shownProperty().get().orElseThrow()));
    assertEquals(1, fx(() -> past.bar().strip().chosen().index()));
  }

  @Test
  void theLastOfManyQuickStepsCounts() {
    showAll();
    versions.textHeld = new CountDownLatch(1);
    key(KeyCode.LEFT);
    key(KeyCode.LEFT);
    key(KeyCode.LEFT);
    assertFalse(isPast(), "the text of today is there until the other one is");
    versions.textHeld.countDown();
    awaitShown(2);
    assertEquals(FIRST, fx(() -> past.reader().text()));
  }

  // --- The list ------------------------------------------------------------------

  @Test
  void theListCanBeUsedWhileItGrows() {
    for (int i = 0; i < 120; i++) {
      versions.older(MINE, FIRST);
    }
    versions.heldAfter = 50;
    versions.held = new CountDownLatch(1);
    show();
    HeadlessFx.waitUntil("some versions", () -> past.versions().size() == 50);
    assertTrue(fx(() -> past.loadingProperty().get()));
    HeadlessFx.run(() -> past.bar().focus());
    key(KeyCode.LEFT);
    awaitShown(0);
    key(KeyCode.LEFT);
    awaitShown(1);
    versions.held.countDown();
    awaitList(123);
    assertEquals(versions.versions.get(1), fx(() -> past.shownProperty().get().orElseThrow()));
    assertEquals(1, fx(() -> past.bar().strip().chosen().index()));
    assertTrue(versions.threads.stream().noneMatch(name -> name.contains("JavaFX")));
  }

  @Test
  void closingEndsWhatIsRead() {
    versions.heldAfter = 0;
    versions.held = new CountDownLatch(1);
    show();
    HeadlessFx.waitUntil("reading", () -> versions.threads.size() == 2);
    HeadlessFx.run(past::close);
    versions.held.countDown();
    HeadlessFx.waitUntil("closed", () -> versions.open.get() == 0);
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> past.versions().isEmpty()));
    assertFalse(fx(() -> past.isShowing()));
  }

  @Test
  void whenGitGivesNoAnswerItCanBeTriedAgain() {
    versions.broken = GitException.Kind.TIMEOUT;
    show();
    awaitSaid("cannot be read");
    assertFalse(isPast());
    versions.broken = null;
    HeadlessFx.run(() ->
        past.bar().lookupAll(".button").stream()
            .map(Button.class::cast)
            .filter(button -> "Try Again".equals(button.getText()) && button.isVisible())
            .findFirst()
            .orElseThrow()
            .fire());
    awaitList(3);
    assertFalse(says("cannot be read"));
    assertEquals(1, versions.open.get());
  }

  @Test
  void theListIsReadAgainButNotUnderAVersion() {
    showAll();
    open(1, new Sight.Nothing());
    versions.versions.addFirst(FakeVersions.version(99, FakeVersions.LAST.plusSeconds(60), MINE));
    HeadlessFx.run(past::refresh);
    HeadlessFx.awaitLayout(scene);
    assertEquals(1, versions.made.get());
    assertEquals(3, fx(() -> past.versions().size()));
    HeadlessFx.run(past::backToNow);
    awaitList(4);
    HeadlessFx.waitUntil("one source", () -> versions.open.get() == 1);
  }

  @Test
  void aNoteWithoutVersionsSaysWhy() {
    versions.versions.clear();
    show();
    awaitSaid("no earlier version yet");
    HeadlessFx.run(past::close);
    versions.inRepository = false;
    show();
    awaitSaid("not in a git repository");
    key(KeyCode.ESCAPE);
    assertFalse(fx(() -> past.isShowing()));
  }

  @Test
  void withoutGitTheBackupsAreThereAndItIsSaidWhy() {
    versions.limit = Optional.of(VersionSource.Limit.NO_GIT);
    showAll();
    assertTrue(says("Git was not found"));
  }

  // --- The places for others -------------------------------------------------------

  @Test
  void anotherActionHasItsPlaceInTheBar() {
    List<String> done = new ArrayList<>();
    SimpleBooleanProperty available = new SimpleBooleanProperty(true);
    Button[] made = new Button[2];
    HeadlessFx.run(() -> {
      made[1] = past.addAction(20, "Second", () -> done.add("second"), available);
      made[0] = past.addAction(10, "First", () -> done.add("first"), past.pastProperty());
    });
    showAll();
    BarActions actions = past.bar().actions();
    assertEquals(List.<Node>of(made), fx(actions::inRow));
    assertTrue(fx(made[0]::isDisabled));
    open(1, new Sight.Nothing());
    HeadlessFx.run(made[0]::fire);
    assertEquals(List.of("first"), done);

    HeadlessFx.run(() -> {
      actions.setMinWidth(40);
      actions.setMaxWidth(40);
    });
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        List.of("First", "Second"),
        fx(() -> actions.inMenu().stream().map(item -> item.getText()).toList()));
    HeadlessFx.run(() -> actions.inMenu().get(1).fire());
    assertEquals(List.of("first", "second"), done);
    assertSame(made[0], fx(() -> made[0]));
  }
}
