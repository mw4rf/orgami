package orgami.app.spike.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.spike.editor.text.OrgDrawer;
import orgami.app.spike.editor.text.SampleNote;
import orgami.app.spike.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;

/** The same scenario on every candidate: on the document, and on what the control displays. */
@ExtendWith(HeadlessFx.class)
class OrgEditorTest {
  private static final String NOTE =
      """
      * TODO Water the plants :home:
      :PROPERTIES:
      :ID: sample
      :END:
      Before <2026-05-01 Fri>, été compris.
      | a | b |
      |---+---|
      | c | d |
      last line\
      """;

  private static final Color TODO = Color.web("#d6352b");
  private static final Color HEADLINE = Color.web("#2f6fd6");
  private static final Color TAGS = Color.web("#7a5ba6");
  private static final Color TIMESTAMP = Color.web("#a8653a");
  private static final Color DRAWER = Color.web("#8a8a8f");

  private OrgEditor editor;
  private KeyLayer keys;
  private Scene scene;

  @ParameterizedTest
  @EnumSource
  void loadsFiveThousandLines(Candidate candidate) {
    String text = SampleNote.text();
    show(candidate, text);

    assertEquals(SampleNote.LINES, (int) HeadlessFx.call(editor::lineCount));
    assertEquals(text, text());
    String target = text.split("\n", -1)[3_999];
    moveTo(3_999, target.length());
    assertTrue(displayed().contains(target), "line 4,000 is displayed");
    assertTrue(displayed().size() < 200, "only the visible lines have nodes");
  }

  @ParameterizedTest
  @EnumSource
  void stylesTheTokens(Candidate candidate) {
    show(candidate, NOTE);

    assertEquals(HEADLINE, fillOf("* "));
    assertEquals(TODO, fillOf("TODO"));
    assertEquals(TAGS, fillOf(":home:"));
    assertEquals(DRAWER, fillOf(":PROPERTIES:"));
    assertEquals(TIMESTAMP, fillOf("<2026-05-01 Fri>"));

    replace(0, 2, 0, 6, "DONE");
    assertEquals(Color.web("#4b8a5a"), fillOf("DONE"));
  }

  @ParameterizedTest
  @EnumSource
  void wrapsLongLines(Candidate candidate) {
    show(candidate, "word ".repeat(200) + "\nlast");

    double right =
        HeadlessFx.call(() ->
            visible(Text.class).stream()
                .mapToDouble(text -> text.localToScene(text.getBoundsInLocal()).getMaxX())
                .max()
                .orElseThrow());
    // The space at the end of a wrapped line may stand outside.
    assertTrue(right < scene.getWidth() + 10, "the text ends at " + right);
    assertTrue(displayed().contains("last"));
  }

  @ParameterizedTest
  @EnumSource
  void foldsADrawerWithoutChangingTheText(Candidate candidate) {
    show(candidate, NOTE);
    assertTrue(displayed().contains(":ID: sample"));

    foldDrawer();

    assertFalse(displayed().contains(":ID: sample"));
    // The in-house editor marks the fold after the text of its first line.
    assertTrue(displayed().stream().anyMatch(line -> line.startsWith(":PROPERTIES:")));
    assertTrue(displayed().contains("last line"));
    assertEquals(NOTE, text());
    assertTrue(HeadlessFx.call(() -> editor.isHidden(3)));

    run(() -> editor.unfold(1));
    assertTrue(displayed().contains(":ID: sample"));
    assertEquals(NOTE, text());
  }

  @ParameterizedTest
  @EnumSource
  void replacesARangeAndUndoes(Candidate candidate) {
    show(candidate, NOTE);

    replace(4, 0, 5, 3, "One\ntwo é");
    String changed = NOTE.replace("Before <2026-05-01 Fri>, été compris.\n| a", "One\ntwo é");
    assertEquals(changed, text());
    assertTrue(displayed().contains("two é | b |"));

    run(editor::undo);
    assertEquals(NOTE, text());
    assertTrue(displayed().contains("Before <2026-05-01 Fri>, été compris."));
    run(editor::redo);
    assertEquals(changed, text());
  }

  /** A replacement over a fold must give the hidden lines back when it is undone. */
  @ParameterizedTest
  @EnumSource
  void undoesAReplacementOverAFold(Candidate candidate) {
    show(candidate, NOTE);
    foldDrawer();

    replace(0, 6, 4, 6, "!");
    assertEquals("* TODO!" + NOTE.substring(NOTE.indexOf(" <2026")), text());
    run(editor::undo);
    assertEquals(NOTE, text());
  }

  @ParameterizedTest
  @EnumSource
  void editsAboveAFoldKeepIt(Candidate candidate) {
    show(candidate, NOTE);
    foldDrawer();

    replace(0, 0, 0, 0, "new\n");
    assertEquals("new\n" + NOTE, text());
    assertTrue(HeadlessFx.call(() -> editor.isHidden(3)));
    run(editor::undo);
    assertEquals(NOTE, text());
    assertTrue(HeadlessFx.call(() -> editor.isHidden(2)));
    assertFalse(displayed().contains(":ID: sample"));
  }

  @ParameterizedTest
  @EnumSource
  void typesThroughTheControl(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(8, 9);

    type("é", KeyCode.UNDEFINED);
    type("à", KeyCode.UNDEFINED);
    press(KeyCode.ENTER);
    type("x", KeyCode.X);

    assertEquals(NOTE + "éà\nx", text());
    assertEquals(new TextPoint(9, 1), caret());
  }

  @ParameterizedTest
  @EnumSource
  void theKeyLayerSeesEveryKey(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(4, 3);
    int before = HeadlessFx.call(keys::seen);

    HeadlessFx.type(KeyCode.RIGHT, KeyCode.B, KeyCode.PAGE_DOWN, KeyCode.ESCAPE);

    // Pressed, typed for the letter and released; the headless robot decides what it types.
    assertTrue(HeadlessFx.call(keys::seen) >= before + 8);
  }

  /** In the normal mode of Vim, no key that the control binds itself has an effect. */
  @ParameterizedTest
  @EnumSource
  void theKeyLayerCanStopEveryKey(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(4, 3);
    run(() -> keys.setProfile(KeyProfile.VIM));

    for (KeyCode code : KeyCode.values()) {
      if (!List.of(
              KeyCode.H,
              KeyCode.J,
              KeyCode.K,
              KeyCode.L,
              KeyCode.DIGIT0,
              KeyCode.X,
              KeyCode.U,
              KeyCode.I)
          .contains(code)) {
        press(code);
        type("z", code);
      }
    }
    assertEquals(NOTE, text());
    assertEquals(new TextPoint(4, 3), caret());
  }

  @ParameterizedTest
  @EnumSource
  void switchesBetweenVimModes(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(4, 0);
    run(() -> keys.setProfile(KeyProfile.VIM));

    type("l", KeyCode.L);
    type("x", KeyCode.X);
    assertEquals(NOTE.replace("Before", "Bfore"), text());
    type("i", KeyCode.I);
    type("e", KeyCode.E);
    assertEquals(NOTE, text());
    press(KeyCode.ESCAPE);
    type("j", KeyCode.J);
    assertEquals(new TextPoint(5, 2), caret());
  }

  @ParameterizedTest
  @EnumSource
  void movesWithEmacsKeys(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(4, 2);
    run(() -> keys.setProfile(KeyProfile.EMACS));

    control(KeyCode.E);
    assertEquals(new TextPoint(4, 37), caret());
    control(KeyCode.A);
    control(KeyCode.K);
    assertEquals(NOTE.replace("Before <2026-05-01 Fri>, été compris.", ""), text());
  }

  /** The block must be displayed over the character after the caret, and only there. */
  @ParameterizedTest
  @EnumSource
  void drawsABlockCaret(Candidate candidate) {
    show(candidate, NOTE);
    run(() -> editor.keyTarget().requestFocus());
    moveTo(8, 0);
    assertTrue(blockWidth() < 3, "a bar");

    run(() -> editor.setBlockCaret(true));
    assertTrue(blockWidth() > 5, "a block");
    run(() -> editor.setBlockCaret(false));
    assertTrue(blockWidth() < 3, "a bar again");
  }

  @ParameterizedTest
  @EnumSource
  void movesBetweenTheCellsOfATable(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(5, 2);

    press(KeyCode.TAB);
    assertEquals(new TextPoint(5, 6), caret());
    press(KeyCode.TAB);
    assertEquals(new TextPoint(7, 2), caret());
    assertEquals(NOTE, text());

    // Outside a table the key goes to the control.
    moveTo(8, 0);
    press(KeyCode.TAB);
    assertEquals(NOTE.replace("last line", "\tlast line"), text());
  }

  /** What macOS sends for a dead key: composed text, then the committed character. */
  @ParameterizedTest
  @EnumSource
  void acceptsComposedText(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(8, 4);

    compose("^", "");
    assertTrue(displayed().contains("last^ line"), "the composed text is displayed");
    compose("", "ê");
    assertEquals(NOTE.replace("last line", "lastê line"), text());
    assertEquals(new TextPoint(8, 5), caret());

    compose("に", "");
    compose("にほ", "");
    compose("", "日本");
    assertEquals(NOTE.replace("last line", "lastê日本 line"), text());

    compose("´", "");
    compose("", "");
    assertEquals(NOTE.replace("last line", "lastê日本 line"), text());
  }

  @ParameterizedTest
  @EnumSource
  void composedTextIsStoppedInNormalMode(Candidate candidate) {
    show(candidate, NOTE);
    moveTo(8, 4);
    run(() -> keys.setProfile(KeyProfile.VIM));

    compose("^", "");
    compose("", "ê");
    assertEquals(NOTE, text());
  }

  private void show(Candidate candidate, String text) {
    Stage stage =
        HeadlessFx.call(() -> {
          editor = candidate.create();
          keys = new KeyLayer(editor);
          editor.load(text);
          scene = NoteEditorSpike.scene(editor.view(), 700, 600);
          Stage created = new Stage();
          created.setScene(scene);
          return created;
        });
    HeadlessFx.show(stage, 700, 600);
    run(() -> editor.keyTarget().requestFocus());
  }

  /** Runs an action, then waits for the layout that follows it. */
  private void run(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.run(Platform::requestNextPulse);
    HeadlessFx.awaitLayout(scene);
  }

  private String text() {
    return HeadlessFx.call(editor::text);
  }

  private TextPoint caret() {
    return HeadlessFx.call(editor::caret);
  }

  private void moveTo(int line, int column) {
    run(() -> editor.moveTo(new TextPoint(line, column)));
  }

  private void replace(int line, int column, int endLine, int endColumn, String text) {
    run(() -> editor.replace(new TextPoint(line, column), new TextPoint(endLine, endColumn), text));
  }

  private void foldDrawer() {
    run(() -> editor.fold(1, OrgDrawer.last(editor::line, editor.lineCount(), 1).orElseThrow()));
  }

  private void press(KeyCode code) {
    run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, false);
      fire(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, code, false);
    });
  }

  private void type(String character, KeyCode code) {
    run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, false);
      fire(KeyEvent.KEY_TYPED, character, KeyCode.UNDEFINED, false);
      fire(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, code, false);
    });
  }

  private void control(KeyCode code) {
    run(() -> fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, true));
  }

  private void fire(EventType<KeyEvent> type, String character, KeyCode code, boolean control) {
    editor
        .keyTarget()
        .fireEvent(new KeyEvent(type, character, "", code, false, control, false, false));
  }

  private void compose(String composed, String committed) {
    List<InputMethodTextRun> runs =
        composed.isEmpty()
            ? List.of()
            : List.of(new InputMethodTextRun(composed, InputMethodHighlight.UNSELECTED_RAW));
    run(() ->
        editor
            .keyTarget()
            .fireEvent(
                new InputMethodEvent(
                    InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                    runs,
                    committed,
                    composed.length())));
  }

  /** The lines displayed in the window. */
  private List<String> displayed() {
    return HeadlessFx.call(() ->
        visible(TextFlow.class).stream()
            .map(flow ->
                flow.getChildren().stream()
                    .filter(Text.class::isInstance)
                    .map(node -> ((Text) node).getText())
                    .collect(Collectors.joining()))
            .toList());
  }

  private Color fillOf(String run) {
    return HeadlessFx.call(() ->
        visible(Text.class).stream()
            .filter(text -> text.getText().equals(run))
            .map(text -> (Color) text.getFill())
            .findFirst()
            .orElseThrow(() -> new AssertionError("Not displayed: " + run)));
  }

  /** Width of what stands for the caret, whatever the node. */
  private double blockWidth() {
    return HeadlessFx.call(() ->
        visible(Node.class).stream()
            .filter(node ->
                node.getStyleClass().stream()
                    .anyMatch(List.of("caret", "caret-shape", "block-caret")::contains))
            .mapToDouble(node -> node.getLayoutBounds().getWidth())
            .max()
            .orElse(0));
  }

  private <T extends Node> List<T> visible(Class<T> type) {
    List<T> found = new ArrayList<>();
    collect(editor.view(), type, found);
    return found;
  }

  private <T extends Node> void collect(Node node, Class<T> type, List<T> found) {
    Bounds bounds = node.localToScene(node.getBoundsInLocal());
    if (!node.isVisible() || bounds.getMaxY() < 0 || bounds.getMinY() > scene.getHeight()) {
      return;
    }
    if (type.isInstance(node)) {
      found.add(type.cast(node));
    }
    if (node instanceof Parent parent) {
      parent.getChildrenUnmodifiable().forEach(child -> collect(child, type, found));
    }
  }
}
