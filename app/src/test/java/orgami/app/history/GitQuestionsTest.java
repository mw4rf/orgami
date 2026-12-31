package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.controls.SheetPane;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.git.Questions.Kind;
import orgami.engine.git.Questions.Question;

/** A question of ssh on a sheet, and what git gets for each way to leave it. */
@ExtendWith(HeadlessFx.class)
class GitQuestionsTest {
  private static final String PASSPHRASE =
      "Enter passphrase for key '/Users/someone/.ssh/id_ed25519': ";
  private static final String HOST =
      "The authenticity of host 'git.example.invalid (192.0.2.7)' can't be established.\n"
          + "ED25519 key fingerprint is SHA256:abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG.\n"
          + "This key is not known by any other names.\n"
          + "Are you sure you want to continue connecting (yes/no/[fingerprint])? ";

  private final BooleanProperty shown = new SimpleBooleanProperty(true);
  private final List<String> events = new ArrayList<>();
  private Messages messages = Messages.load(Language.ENGLISH);
  private SheetPane sheets;
  private Scene scene;
  private Thread thread;

  @BeforeEach
  void prepare() {
    show(1000, 700);
  }

  private void show(double width, double height) {
    sheets = HeadlessFx.call(() -> new SheetPane(new StackPane(new Button("behind"))));
    scene = Snapshots.show(sheets, width, height);
  }

  private CompletableFuture<Optional<char[]>> ask(Kind kind, String text) {
    GitQuestions asker = new GitQuestions(sheets, shown, messages, () -> events.add("room"));
    CompletableFuture<Optional<char[]>> answer = new CompletableFuture<>();
    thread =
        Thread.ofPlatform()
            .daemon()
            .start(() -> {
              try {
                answer.complete(asker.ask(new Question(kind, text)));
              } catch (InterruptedException e) {
                answer.completeExceptionally(e);
              }
            });
    return answer;
  }

  private void open(Kind kind, String text) {
    HeadlessFx.waitUntil("the sheet", () -> sheet().isPresent());
    HeadlessFx.awaitLayout(scene);
    assertTrue(texts().contains(messages.text("git.question.title." + name(kind))));
    assertTrue(texts().contains(text.strip()), "the words of ssh as they are");
  }

  private static String name(Kind kind) {
    return kind.name().toLowerCase(Locale.ROOT);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(GitQuestionsTest::all))
        : Stream.of(node);
  }

  private Optional<GitQuestionSheet> sheet() {
    return all(sheets)
        .filter(GitQuestionSheet.class::isInstance)
        .map(GitQuestionSheet.class::cast)
        .findFirst();
  }

  private List<String> texts() {
    return HeadlessFx.call(() ->
        all(sheets).filter(Label.class::isInstance).map(node -> ((Label) node).getText()).toList());
  }

  private void press(String key) {
    HeadlessFx.click(
        scene,
        () ->
            all(sheets)
                .filter(node ->
                    node instanceof Button button && button.getText().equals(messages.text(key)))
                .findFirst()
                .orElseThrow());
  }

  private static Optional<char[]> get(CompletableFuture<Optional<char[]>> answer) throws Exception {
    return answer.get(20, TimeUnit.SECONDS);
  }

  private void assertClosed() {
    HeadlessFx.waitUntil("no sheet", () -> sheet().isEmpty() && !sheets.openProperty().get());
  }

  @Test
  void aSecretIsTypedUnreadAndGiven() throws Exception {
    CompletableFuture<Optional<char[]>> answer = ask(Kind.SECRET, PASSPHRASE);
    open(Kind.SECRET, PASSPHRASE);
    TextField field = HeadlessFx.call(() -> sheet().orElseThrow().field().orElseThrow());
    assertInstanceOf(PasswordField.class, field);
    assertTrue(HeadlessFx.call(field::isFocused));

    HeadlessFx.type(KeyCode.A, KeyCode.B);
    HeadlessFx.type(KeyCode.ENTER);

    assertArrayEquals(new char[] {'a', 'b'}, get(answer).orElseThrow());
    assertClosed();
    assertEquals("", HeadlessFx.call(field::getText));
    assertEquals(List.of("room"), events);
  }

  @Test
  void theKeyPressedWhenTheSheetAppearsTrustsNoHost() throws Exception {
    for (KeyCode key : List.of(KeyCode.ENTER, KeyCode.SPACE, KeyCode.ESCAPE)) {
      CompletableFuture<Optional<char[]>> answer = ask(Kind.CONFIRM, HOST);
      open(Kind.CONFIRM, HOST);

      HeadlessFx.type(key);

      assertTrue(get(answer).isEmpty(), key::toString);
      assertClosed();
    }
  }

  @Test
  void aYesIsAnAnswer() throws Exception {
    CompletableFuture<Optional<char[]>> answer = ask(Kind.CONFIRM, HOST);
    open(Kind.CONFIRM, HOST);

    press("git.question.give.confirm");

    assertTrue(get(answer).isPresent());
    assertClosed();
  }

  @ParameterizedTest
  @EnumSource(Kind.class)
  void whatIsRefusedIsNoAnswer(Kind kind) throws Exception {
    CompletableFuture<Optional<char[]>> answer = ask(kind, "Some words: ");
    open(kind, "Some words: ");

    press("git.question.refuse." + name(kind));

    assertTrue(get(answer).isEmpty());
    assertClosed();
  }

  @Test
  void theSheetGoesWhenNobodyWaitsForTheAnswer() throws Exception {
    CompletableFuture<Optional<char[]>> answer = ask(Kind.NOTICE, "Touch the key");
    open(Kind.NOTICE, "Touch the key");

    thread.interrupt();

    HeadlessFx.waitUntil("the end", answer::isDone);
    assertInstanceOf(InterruptedException.class, answer.exceptionNow());
    assertClosed();
  }

  @Test
  void withoutAWindowThereIsNoAnswer() throws Exception {
    HeadlessFx.run(() -> shown.set(false));

    assertTrue(get(ask(Kind.SECRET, PASSPHRASE)).isEmpty());
    assertFalse(HeadlessFx.call(() -> sheets.openProperty().get()));

    HeadlessFx.run(() -> shown.set(true));
    CompletableFuture<Optional<char[]>> answer = ask(Kind.SECRET, PASSPHRASE);
    open(Kind.SECRET, PASSPHRASE);
    HeadlessFx.run(() -> shown.set(false));
    assertTrue(get(answer).isEmpty());
    assertClosed();
  }

  @Test
  void aVeryLongTextIsCut() throws Exception {
    CompletableFuture<Optional<char[]>> answer = ask(Kind.SECRET, "a".repeat(5_000));
    HeadlessFx.waitUntil("the sheet", () -> sheet().isPresent());

    assertTrue(texts().stream().allMatch(text -> text.length() <= 2_000));

    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(get(answer).isEmpty());
  }

  /** Images for whoever reviews the sheets. */
  @ParameterizedTest
  @EnumSource(Language.class)
  void looks(Language language) throws Exception {
    messages = Messages.load(language);
    String code = language == Language.FRENCH ? "fr" : "en";
    AccessibilityAudit audit = new AccessibilityAudit();
    for (int width : List.of(1000, 760)) {
      show(width, 700);
      for (Kind kind : Kind.values()) {
        String text =
            switch (kind) {
              case SECRET -> PASSPHRASE;
              case TEXT -> "Username for 'https://git.example.invalid': ";
              case CONFIRM -> HOST;
              case NOTICE -> "Confirm user presence for key ED25519-SK SHA256:abcdefghijklmnopqrs";
            };
        CompletableFuture<Optional<char[]>> answer = ask(kind, text);
        open(kind, text);
        String page = "git-question-" + name(kind) + "-" + code + "-" + width;
        Snapshots.save(page, scene);
        GitQuestionSheet sheet = HeadlessFx.call(() -> sheet().orElseThrow());
        HeadlessFx.run(() -> audit.readNames(page, sheet));
        // It takes a text of several lines for one that is cut.
        if (kind != Kind.CONFIRM) {
          HeadlessFx.run(() -> audit.readSizes(page, sheet));
        }
        audit.measure(page, scene, () -> sheet);
        HeadlessFx.type(KeyCode.ESCAPE);
        assertTrue(get(answer).isEmpty());
        assertClosed();
      }
    }
    assertEquals(Set.of(), audit.names());
    assertEquals(Set.of(), audit.sizes());
    assertEquals(List.of(), audit.unreadable());
  }
}
