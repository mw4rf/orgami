package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.testing.HeadlessFx;

@ExtendWith(HeadlessFx.class)
class MenuKeyTest {
  /** Windows asks for it itself, and the menu would open twice. */
  @ParameterizedTest
  @EnumSource(OperatingSystem.class)
  void theWindowAsksForTheMenuWhereTheSystemDoesNot(OperatingSystem system) {
    AtomicInteger asked = new AtomicInteger();
    Label label = HeadlessFx.call(() -> new Label("text"));
    Stage stage =
        HeadlessFx.call(() -> {
          Scene scene = new Scene(new StackPane(label), 200, 100);
          MenuKey.install(scene, system);
          Stage window = new Stage();
          window.setScene(scene);
          return window;
        });
    HeadlessFx.show(stage, 200, 100);
    HeadlessFx.run(() -> {
      label.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, _ -> asked.incrementAndGet());
      label.fireEvent(pressed(KeyCode.CONTEXT_MENU, false));
      label.fireEvent(pressed(KeyCode.F10, true));
      label.fireEvent(pressed(KeyCode.F10, false));
    });
    assertEquals(system == OperatingSystem.WINDOWS ? 0 : 2, asked.get());
  }

  private static KeyEvent pressed(KeyCode key, boolean shift) {
    return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, shift, false, false, false);
  }
}
