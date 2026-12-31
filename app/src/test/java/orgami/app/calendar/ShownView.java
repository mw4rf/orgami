package orgami.app.calendar;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** What the tests of the month and of the year do with a view in a window. */
abstract class ShownView<V extends Control> {
  V view;
  Scene scene;

  void show(Supplier<V> maker, double width, double height) {
    view = HeadlessFx.call(maker::get);
    // In a pane, as in the window: the density is a class of the root.
    scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(view)), width, height);
    on(view::requestFocus);
  }

  void on(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.awaitLayout(scene);
  }

  void type(KeyCode... keys) {
    HeadlessFx.type(keys);
    HeadlessFx.awaitLayout(scene);
  }

  void click(Node node) {
    HeadlessFx.click(node);
    HeadlessFx.awaitLayout(scene);
  }

  static Stream<Node> all(Node node) {
    return Stream.concat(
        Stream.of(node),
        node instanceof Parent parent
            ? parent.getChildrenUnmodifiable().stream().flatMap(ShownView::all)
            : Stream.of());
  }

  /** Returns the nodes of a type that are in sight, in the order of the scene graph. */
  <T extends Node> List<T> visible(Class<T> type) {
    return HeadlessFx.call(() ->
        all(view).filter(type::isInstance).map(type::cast).filter(ShownView::isInSight).toList());
  }

  /** Whether a node is in a window and nothing hides it there. */
  private static boolean isInSight(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return node.getScene() != null;
  }

  Bounds bounds(Node node) {
    return HeadlessFx.call(() -> view.sceneToLocal(node.localToScene(node.getLayoutBounds())));
  }

  static Set<String> states(Node node) {
    Set<String> names = new HashSet<>();
    node.getPseudoClassStates().forEach(state -> names.add(state.getPseudoClassName()));
    return names;
  }

  static boolean hasDashedFrame(EntryChip chip) {
    return HeadlessFx.call(() ->
        chip.getBorder() != null
            && chip.getBorder().getStrokes().stream()
                .anyMatch(stroke -> !stroke.getTopStyle().getDashArray().isEmpty()));
  }

  /** The nodes that the view has, seen or not. */
  long nodes() {
    return HeadlessFx.call(() -> all(view).count());
  }
}
