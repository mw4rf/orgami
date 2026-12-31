package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.Marking;
import orgami.app.session.SyncRecord;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitException;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.VersionName;
import orgami.engine.sync.VersionNames;

/** The sheet that asks for the words of a version, and the list of those that have some. */
@ExtendWith(HeadlessFx.class)
class NamedVersionSheetsTest {
  private static final Messages MESSAGES = Messages.load(Language.ENGLISH);

  private final List<String> taken = new ArrayList<>();
  private final AtomicInteger closed = new AtomicInteger();
  private Consumer<Marking> end;
  private MarkVersionSheet sheet;
  private Scene scene;

  private void ask(boolean isUnsaved) {
    sheet =
        HeadlessFx.call(() ->
            new MarkVersionSheet(
                MESSAGES,
                new VersionNames("{summary}"),
                isUnsaved,
                (name, done) -> {
                  taken.add(name.words());
                  end = done;
                },
                closed::incrementAndGet));
    show(sheet);
  }

  private void show(Parent node) {
    scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(node)), 600, 500);
    HeadlessFx.run(node::requestFocus);
    HeadlessFx.awaitLayout(scene);
  }

  private void type(String words) {
    HeadlessFx.run(() -> sheet.field().setText(words));
  }

  private void enter() {
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
  }

  private String said() {
    return HeadlessFx.call(() ->
        sheet.lookupAll(".label").stream()
            .filter(node -> node.isVisible() && node.getParent() == sheet)
            .map(node -> ((Label) node).getText())
            .reduce("", (one, other) -> one + "\n" + other));
  }

  @Test
  void anEmptyNameIsRefusedInWords() {
    ask(false);
    for (String typed : List.of("", "   ", "\u00a0")) {
      type(typed);
      enter();
      assertTrue(said().contains("Write a few words"), said());
    }
    assertEquals(List.of(), taken);
    assertEquals(0, closed.get());
    type("x");
    assertFalse(said().contains("Write a few words"));
  }

  @Test
  void aNameThatIsTooLongIsSaidToBeWhileItIsTyped() {
    ask(false);
    type("é".repeat(VersionName.MAX) + "  ");
    assertFalse(said().contains("too many"));
    type("é".repeat(VersionName.MAX + 1));
    assertTrue(said().contains("1 character too many"), said());
    type("é".repeat(VersionName.MAX + 3));
    assertTrue(said().contains("3 characters too many"), said());
    enter();
    assertEquals(List.of(), taken);
  }

  @Test
  void wordsOfTheVersionsWithoutANameAreRefused() {
    ask(false);
    type("3 states, 1 capture");
    enter();
    assertTrue(said().contains("words like these"), said());
    assertEquals(List.of(), taken);
  }

  @Test
  void aLineBreakIsNotTakenAndAnOptionIsAWord() {
    ask(false);
    HeadlessFx.run(() -> sheet.field().insertText(0, " --amend\n--all "));
    enter();
    assertEquals(1, taken.size());
    assertFalse(taken.getFirst().contains("\n"));
    assertTrue(taken.getFirst().startsWith("--amend"));
  }

  @Test
  void whatWasTypedStaysWhenGitMakesNoVersion() {
    ask(true);
    assertTrue(said().contains("not saved yet"), said());
    type("Before the move");
    enter();
    assertTrue(said().contains("being made"), said());
    enter();
    assertEquals(List.of("Before the move"), taken, "once");

    HeadlessFx.run(() -> end.accept(new Marking.Failed(SyncFailure.IDENTITY_MISSING)));
    assertTrue(said().contains("git does not know who commits"), said());
    assertEquals("Before the move", HeadlessFx.call(() -> sheet.field().getText()));
    for (Marking other :
        List.of(
            new Marking.NotStarted(SyncRecord.Reason.DRY_RUN),
            new Marking.ConflictWaits(),
            new Marking.NoGit())) {
      enter();
      HeadlessFx.run(() -> end.accept(other));
      assertTrue(said().contains("Version not marked: "), said());
    }
    assertEquals(0, closed.get());
    enter();
    HeadlessFx.run(() -> end.accept(new Marking.Marked()));
    assertEquals(1, closed.get());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(2, closed.get());
  }

  // --- The list ------------------------------------------------------------------

  private final FakeVersions versions = new FakeVersions();
  private final List<VersionId> chosen = new ArrayList<>();
  private NamedVersionsSheet names;

  private void add(String... words) {
    for (String name : words) {
      versions.older(new Version.Origin.ThisMachine(), "* A\n");
      Version last = versions.versions.removeLast();
      versions.versions.add(
          new Version(
              last.id(),
              last.instant(),
              last.origin(),
              Optional.of(name).filter(text -> !text.isEmpty()),
              Optional.empty()));
    }
  }

  private void list(boolean mayMark) {
    names =
        HeadlessFx.call(() ->
            new NamedVersionsSheet(
                MESSAGES,
                Path.of("a.org").toAbsolutePath(),
                "House",
                mayMark,
                HistoryPreferences.DEFAULTS,
                versions,
                TestWorkspace.background(),
                LocalDate.of(2026, 12, 13),
                ZoneOffset.UTC,
                chosen::add,
                closed::incrementAndGet));
    show(names);
  }

  private ListView<?> rows() {
    return (ListView<?>) names.lookup(".backup-list");
  }

  private String state() {
    return HeadlessFx.call(this::stateNow);
  }

  private String stateNow() {
    return names.lookupAll(".sheet-text").stream()
        .filter(node -> node.isVisible())
        .map(node -> ((Label) node).getText())
        .reduce("", (one, other) -> one + "\n" + other);
  }

  @Test
  void onlyTheVersionsWithANameAreListedAndOneIsChosen() {
    add("", "Second plan", "", "First plan");
    list(true);
    HeadlessFx.waitUntil("list", () -> rows().getItems().size() == 2);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.type(KeyCode.DOWN, KeyCode.ENTER);
    assertEquals(List.of(versions.versions.get(3).id()), chosen);
    HeadlessFx.run(() -> ((Button) names.lookup(".primary-button")).fire());
    assertEquals(2, chosen.size());
    assertEquals(
        List.of("Second plan", "First plan"),
        HeadlessFx.call(() ->
            names.lookupAll(".backup-time").stream()
                .map(node -> ((Label) node).getText())
                .filter(text -> !text.isEmpty())
                .distinct()
                .toList()));
    HeadlessFx.run(() -> scene.getWindow().hide());
    HeadlessFx.waitUntil("closed", () -> versions.open.get() == 0);
  }

  @Test
  void theListIsUsedWhileItGrows() {
    versions.held = new CountDownLatch(1);
    versions.heldAfter = 50;
    add("Newest");
    for (int i = 0; i < 59; i++) {
      add("");
    }
    add("Oldest");
    list(true);
    HeadlessFx.waitUntil("first", () -> rows().getItems().size() == 1);
    assertTrue(state().contains(MESSAGES.text("history.loading")), state());
    versions.held.countDown();
    HeadlessFx.waitUntil("all", () -> rows().getItems().size() == 2);
    assertFalse(state().contains(MESSAGES.text("history.loading")), state());
    assertEquals(0, HeadlessFx.call(() -> rows().getSelectionModel().getSelectedIndex()));
  }

  @Test
  void thereMayBeNoneAndGitMayGiveNoAnswer() {
    add("", "");
    list(true);
    HeadlessFx.waitUntil("none", () -> stateNow().contains("No version has a name yet"));
    assertTrue(state().contains("Mark This Version"));
    HeadlessFx.run(() -> scene.getWindow().hide());
    list(false);
    HeadlessFx.waitUntil("none", () -> stateNow().contains("No version has a name yet"));
    assertFalse(state().contains("Mark This Version"));
    HeadlessFx.run(() -> scene.getWindow().hide());
    versions.broken = GitException.Kind.TIMEOUT;
    list(true);
    HeadlessFx.waitUntil("failed", () -> stateNow().contains(MESSAGES.text("history.failed")));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(1, closed.get());
  }
}
