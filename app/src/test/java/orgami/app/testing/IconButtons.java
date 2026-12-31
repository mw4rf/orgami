package orgami.app.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;

/**
 * Checks the buttons that show an icon and no text. JavaFX gives them the least height of the text
 * that they do not show, which it rounds or not from one time to the next: what is beside such a
 * button or under it moves by a pixel, unless the button says that it is as high as its icon.
 */
public final class IconButtons {
  private IconButtons() {}

  /** Checks those in sight in a part of a window, and returns them. */
  public static List<ButtonBase> check(Node part) {
    HeadlessFx.awaitLayout(HeadlessFx.call(part::getScene));
    return HeadlessFx.call(() -> {
      List<ButtonBase> buttons = inSight(part).filter(IconButtons::hasOnlyAnIcon).toList();
      for (ButtonBase button : buttons) {
        double height =
            button.getGraphic().prefHeight(-1)
                + button.getInsets().getTop()
                + button.getInsets().getBottom();
        String name = button.getStyleClass() + " in " + button.getParent().getStyleClass();
        assertEquals(height, button.minHeight(-1), 0.01, () -> "least height of " + name);
        assertEquals(height, button.prefHeight(-1), 0.01, () -> "height of " + name);
      }
      return buttons;
    });
  }

  private static Stream<ButtonBase> inSight(Node node) {
    if (!node.isVisible()) {
      return Stream.of();
    }
    if (node instanceof ButtonBase button) {
      return Stream.of(button);
    }
    return node instanceof Parent parent
        ? parent.getChildrenUnmodifiable().stream().flatMap(IconButtons::inSight)
        : Stream.of();
  }

  private static boolean hasOnlyAnIcon(ButtonBase button) {
    return button.getGraphic() != null
        && (button.getContentDisplay() == ContentDisplay.GRAPHIC_ONLY
            || button.getText() == null
            || button.getText().isEmpty());
  }
}
