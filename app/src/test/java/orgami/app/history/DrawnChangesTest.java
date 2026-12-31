package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.EditorControl;
import orgami.app.editor.LineMarks;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.history.NoteChanges;
import orgami.engine.operations.GeneratedChanges;

/** What is on the screen for the generated pairs of versions, compared with what changed. */
@ExtendWith(HeadlessFx.class)
class DrawnChangesTest {
  private static final int MOST_LINES = 22;

  @Test
  void whatIsDrawnIsWhatChanged() {
    EditorControl editor =
        HeadlessFx.call(() -> new EditorControl(Messages.load(Language.ENGLISH)));
    Scene scene = Snapshots.show(editor, 1000, 1000);
    int pairs = 0;
    int tinted = 0;
    int struck = 0;
    for (long seed = 1; seed <= 400 && pairs < 150; seed++) {
      for (GeneratedChanges.Change change : GeneratedChanges.of(seed)) {
        // Not those with signs in the place of characters.
        if (change.before().lines().count() > MOST_LINES
            || change.after().lines().count() > MOST_LINES
            || !isPlain(change.before() + change.after())) {
          continue;
        }
        Comparison comparison =
            MarkBuilderTest.compare(change.preferences(), change.before(), change.after());
        LineMarks marks = MarkBuilderTest.marks(comparison);
        HeadlessFx.run(() -> {
          editor.load(change.after());
          editor.setMarks(marks);
          // All that opens is open.
          for (int line = 0; line < editor.document().lineCount(); line++) {
            editor.goToChange(line);
            editor.openRemovedAtCaret();
          }
        });
        HeadlessFx.awaitLayout(scene);
        String where = "seed " + seed + ", " + change.operation();
        tinted += HeadlessFx.call(() -> checkTint(editor, comparison.changes(), where));
        struck += HeadlessFx.call(() -> checkStruck(editor, comparison.changes(), where));
        pairs++;
      }
    }
    assertTrue(pairs >= 150 && tinted > 500 && struck > 40, pairs + " " + tinted + " " + struck);
  }

  private static boolean isPlain(String text) {
    return text.chars().allMatch(c -> c >= ' ' && c < 0x7f || c == '\n');
  }

  private static int checkTint(EditorControl editor, NoteChanges changes, String where) {
    Path tint = (Path) editor.lookup(".change-added");
    Path line = (Path) editor.lookup(".change-added-line");
    boolean[] added = new boolean[editor.document().length()];
    changes
        .added()
        .forEach(one -> java.util.Arrays.fill(added, one.span().start(), one.span().end(), true));
    int count = 0;
    String text = editor.text();
    for (int at = 0; at < added.length; at++) {
      if (text.charAt(at) == '\n') {
        continue;
      }
      Bounds[] boxes =
          (Bounds[]) editor.queryAccessibleAttribute(AccessibleAttribute.BOUNDS_FOR_RANGE, at, at);
      if (boxes.length == 0 || boxes[0].getWidth() < 2) {
        continue;
      }
      Point2D middle = tint.screenToLocal(boxes[0].getCenterX(), boxes[0].getCenterY());
      assertEquals(added[at], tint.contains(middle), where + ", character " + at);
      boolean under = false;
      for (double y = 0; y < boxes[0].getHeight() / 2 + 2; y += 0.5) {
        under |= line.contains(middle.add(0, y));
      }
      assertEquals(added[at], under, where + ", under character " + at);
      count += added[at] ? 1 : 0;
    }
    return count;
  }

  private static int checkStruck(EditorControl editor, NoteChanges changes, String where) {
    List<Text> texts = new ArrayList<>();
    for (Node node : editor.lookupAll(".change-removed")) {
      Text text = (Text) node;
      assertTrue(text.isStrikethrough(), where);
      if (!text.getText().equals(MarkBuilder.LINE_END)) {
        texts.add(text);
      }
    }
    texts.sort(
        Comparator.<Text>comparingDouble(one -> Math.round(one.localToScene(0, 0).getY()))
            .thenComparing(one -> one.localToScene(0, 0).getX()));
    String struck = texts.stream().map(Text::getText).collect(Collectors.joining());
    String gone = changes.removed().stream().map(changes::text).collect(Collectors.joining());
    assertEquals(gone.replace("\n", ""), struck, where);
    return changes.removed().size();
  }
}
