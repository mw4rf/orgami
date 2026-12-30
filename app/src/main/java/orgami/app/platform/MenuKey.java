package orgami.app.platform;

import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/**
 * The key of the menu: the one of that name, or Shift-F10. Windows asks for the menu of what has
 * the focus when it is pressed, and JavaFX passes that on. On macOS and on Linux nobody does.
 */
public final class MenuKey {
  private MenuKey() {}

  public static void install(Scene scene, OperatingSystem system) {
    if (system != OperatingSystem.WINDOWS) {
      scene.addEventHandler(KeyEvent.KEY_PRESSED, MenuKey::pressed);
    }
  }

  private static void pressed(KeyEvent event) {
    boolean asks =
        event.getCode() == KeyCode.CONTEXT_MENU
            || (event.getCode() == KeyCode.F10 && event.isShiftDown());
    if (!asks || !(event.getTarget() instanceof Node node)) {
      return;
    }
    Bounds inScene = node.localToScene(node.getLayoutBounds());
    Bounds onScreen = node.localToScreen(node.getLayoutBounds());
    if (onScreen != null) {
      event.consume();
      Event.fireEvent(
          node,
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              inScene.getMinX(),
              inScene.getMinY(),
              onScreen.getMinX(),
              onScreen.getMinY(),
              true,
              null));
    }
  }
}
