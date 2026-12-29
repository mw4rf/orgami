package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.editor.KeyStroke.Modifier.CONTROL;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** Blinking, the focus, and the images for review. */
@ExtendWith(HeadlessFx.class)
class EditorCaretTest {
  @Test
  void theCaretBlinksWithTheFocusOnly() {
    EditorDriver driver = EditorDriver.show("one");
    EditorControl editor = driver.editor;
    HeadlessFx.waitUntil("the caret goes", () -> !editor.viewport().caretNode().isVisible());
    HeadlessFx.waitUntil("and comes back", () -> editor.viewport().caretNode().isVisible());

    HeadlessFx.waitUntil("the caret goes", () -> !editor.viewport().caretNode().isVisible());
    HeadlessFx.run(() -> {
      editor.type("x");
      assertTrue(editor.viewport().caretNode().isVisible(), "a key shows it at once");
    });

    HeadlessFx.run(() -> driver.scene.getWindow().hide());
    HeadlessFx.waitUntil("nothing runs in a hidden window", () -> !editor.isBlinking());
  }

  @Test
  void theFocusLeavesByControlTab() {
    Assumptions.assumeTrue(EditorDriver.shortcutIsCommand());
    EditorControl editor =
        HeadlessFx.call(() -> new EditorControl(Messages.load(Messages.Language.ENGLISH)));
    Button button = HeadlessFx.call(() -> new Button("next"));
    var scene = Snapshots.show(HeadlessFx.call(() -> new VBox(editor, button)), 400, 500);
    HeadlessFx.run(editor::requestFocus);
    assertTrue(HeadlessFx.call(editor::isBlinking));
    HeadlessFx.type(KeyCode.TAB);
    assertEquals("\t", HeadlessFx.call(editor::text));

    HeadlessFx.run(() ->
        KeyTable.macos().action(KeyStroke.of(KeyCode.TAB, CONTROL)).orElseThrow().perform(editor));
    HeadlessFx.awaitLayout(scene);
    assertTrue(HeadlessFx.call(button::isFocused));
    assertFalse(HeadlessFx.call(editor::isBlinking));
    assertFalse(HeadlessFx.call(() -> editor.viewport().caretNode().isVisible()));
  }

  /** Colours are written in the tokens of the theme only (plan/UI.md section 9). */
  @Test
  void theStylesheetNamesTokensOnly() throws IOException {
    String css = Files.readString(Path.of("src/main/resources/orgami/app/editor/editor.css"));
    assertFalse(Pattern.compile("#[0-9a-fA-F]{3,8}\\b|\\brgba?\\(").matcher(css).find());
  }

  @Test
  void imagesForReview() {
    EditorDriver driver = EditorDriver.show(SampleText.text(60));
    driver.run(() ->
        driver.editor.setStyler((document, line) ->
            document.line(line).startsWith("* TODO")
                ? new LineStyler.LineStyle(
                    List.of(), List.of(LineStyler.StyledRange.of(0, 6, "composed-selected")))
                : LineStyler.LineStyle.PLAIN));
    driver.select(3, 30, 9, 12);
    Snapshots.save("editor-selection", driver.scene);

    driver.run(() ->
        driver.editor.load(
            "Mixed: abc שלום עולם 123 def\n\tA tab, e\u0301 and 👩🏽‍🚀 🇫🇷\ncontrol\u0007\rsigns\n"
                + "* A folded headline\nhidden\n\n"
                + "A long line. ".repeat(30)));
    driver.run(() -> driver.editor.fold(3, 4));
    driver.moveTo(6, 200);
    driver.compose("にほん", "", 3);
    Snapshots.save("editor-composition", driver.scene);

    driver.compose("", "");
    driver.select(0, 5, 6, 40);
    Snapshots.save("editor-mixed-selection", driver.scene);
    driver.run(() -> driver.editor.setBlockCaret(true));
    driver.moveTo(6, 20);
    Snapshots.save("editor-block-caret", driver.scene);
  }
}
