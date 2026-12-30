package orgami.app.shell;

import java.util.function.Predicate;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import orgami.app.model.SidebarModel.Row;
import orgami.app.testing.HeadlessFx;

/**
 * Clicks lines of the sidebar. The files may be read again at any time, and the list then gives its
 * cells to other lines: a line is looked up and clicked at once.
 */
final class SidebarLines {
  private SidebarLines() {}

  /** Clicks the first line with a label. */
  static void click(Scene scene, String label) {
    click(scene, row -> row.label().equals(label));
  }

  /** Clicks the first line that a condition is true of. */
  static void click(Scene scene, Predicate<Row> wanted) {
    HeadlessFx.click(scene, () -> find(scene, wanted));
  }

  private static Node find(Scene scene, Predicate<Row> wanted) {
    return scene.getRoot().lookupAll(".sidebar-row").stream()
        .filter(node ->
            node.isVisible()
                && node instanceof ListCell<?> cell
                && cell.getItem() instanceof Row row
                && wanted.test(row))
        .findFirst()
        .orElseThrow();
  }
}
