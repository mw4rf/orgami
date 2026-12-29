package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DiffRows;
import orgami.app.model.DiffRows.Ending;
import orgami.app.model.DiffRows.Gap;
import orgami.app.model.DiffRows.TextRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.text.SourceText;

@ExtendWith(HeadlessFx.class)
class DiffViewTest {
  private DiffView view;
  private Scene scene;

  private static LineDiff diff(String before, String after) {
    return LineDiff.between(SourceText.of(before), SourceText.of(after));
  }

  private void show(Language language, LineDiff diff) {
    HeadlessFx.run(() -> {
      view = new DiffView(Messages.load(language));
      view.show(diff);
    });
    scene = Snapshots.show(view, 600, 400);
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> spoken() {
    return HeadlessFx.call(() ->
        view.lookupAll(".diff-line").stream()
            .map(node -> (ListCell<?>) node)
            .filter(cell -> !cell.isEmpty())
            .sorted(Comparator.comparingInt((ListCell<?> cell) -> cell.getIndex()))
            .map(cell -> cell.getAccessibleText())
            .toList());
  }

  private static long nodes(Node node) {
    return node instanceof Parent parent
        ? 1 + parent.getChildrenUnmodifiable().stream().mapToLong(DiffViewTest::nodes).sum()
        : 1;
  }

  /** The words say what the signs and the colours show. */
  @Test
  void eachLineIsSaidInWords() {
    LineDiff diff = diff("a\nb\nc\nd\ne\nold\r\nend", "a\nb\nc\nd\ne\nnew\n\nend");
    show(Language.ENGLISH, diff);
    assertEquals(
        List.of(
            "2 unchanged lines",
            "Unchanged, line 3, c",
            "Unchanged, line 4, d",
            "Unchanged, line 5, e",
            "Removed, line 6, old, ends with CRLF",
            "Added, line 6, new",
            "Added, line 7, empty line",
            "Unchanged, line 8, end, no newline at the end"),
        spoken());
    Snapshots.save("diff-endings", scene);
    show(Language.FRENCH, diff);
    assertEquals("Retirée, ligne 6, old, finit par CRLF", spoken().get(4));
  }

  @Test
  void theKeyboardGoesFromLineToLine() {
    show(Language.ENGLISH, diff("a\n", "b\nc\n"));
    HeadlessFx.run(() -> view.requestFocus());
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN);
    ListView<?> list = (ListView<?>) HeadlessFx.call(() -> view.lookup(".diff-list"));
    assertEquals(2, HeadlessFx.call(() -> list.getSelectionModel().getSelectedIndex()));
    assertTrue(HeadlessFx.call(list::isFocused));
  }

  @Test
  void aLongFileWithOneChangeHasFewRowsAndNodes() {
    String before =
        IntStream.range(0, 5_000).mapToObj(i -> "line " + i + "\n").collect(Collectors.joining());
    show(Language.ENGLISH, diff(before, before.replace("line 2500\n", "changed\n")));
    DiffRows rows = HeadlessFx.call(view::rows);
    // Two gaps, three lines on each side, one removed and one added.
    assertEquals(10, rows.rows().size());
    assertEquals(new Gap(2_497), rows.rows().getFirst());
    assertEquals(new Gap(2_496), rows.rows().getLast());
    long few = HeadlessFx.call(() -> nodes(view));
    assertTrue(few < 400, "nodes: " + few);

    // All of the lines change: only those in sight have nodes.
    show(Language.ENGLISH, diff(before, before.replace("line", "LINE")));
    assertEquals(10_000, HeadlessFx.call(view::rows).rows().size());
    long many = HeadlessFx.call(() -> nodes(view));
    assertTrue(many < 1_000, "nodes: " + many);
  }

  @Test
  void aVeryLongLineIsCutBetweenCharacters() {
    String line = "x".repeat(1_999) + "\uD83D\uDE00" + "y".repeat(50);
    show(Language.ENGLISH, diff("", line + "\n"));
    TextRow row = (TextRow) HeadlessFx.call(view::rows).rows().getFirst();
    assertEquals("x".repeat(1_999), row.text());
    assertEquals(52, row.cut());
    assertEquals(Ending.LF, row.ending());
    assertTrue(spoken().getFirst().endsWith("… and 52 more characters"));
    Snapshots.save("diff-long-line", scene);
  }

  @Test
  void nothingDescribesTheText() {
    show(Language.ENGLISH, diff("Secret\n", "Secret too\n"));
    DiffRows rows = HeadlessFx.call(view::rows);
    assertFalse((rows + " " + rows.rows() + view).contains("Secret"));
  }
}
