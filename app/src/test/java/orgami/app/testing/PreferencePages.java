package orgami.app.testing;

import java.util.stream.Stream;
import javafx.scene.Scene;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;

/** Goes to a page of the window of the preferences, for the tests that only see its scene. */
public final class PreferencePages {
  private PreferencePages() {}

  /**
   * Selects a page in the tree, on the JavaFX Application Thread.
   *
   * @param id such as {@code tasks/states}
   */
  public static void show(Scene scene, String id) {
    select((TreeView<?>) scene.lookup(".preference-navigation"), id);
  }

  private static <T> void select(TreeView<T> tree, String id) {
    TreeItem<T> page =
        lines(tree.getRoot())
            .filter(item -> item.getValue() != null && item.getValue().toString().equals(id))
            .findFirst()
            .orElseThrow();
    page.getParent().setExpanded(true);
    tree.getSelectionModel().select(page);
  }

  private static <T> Stream<TreeItem<T>> lines(TreeItem<T> item) {
    return Stream.concat(
        Stream.of(item), item.getChildren().stream().flatMap(PreferencePages::lines));
  }
}
