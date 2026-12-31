package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import javafx.scene.AccessibleRole;
import javafx.scene.Scene;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

@ExtendWith(HeadlessFx.class)
class LevelChoiceTest {
  private final List<String> asked = new ArrayList<>();
  private final LevelChoice<String> choice =
      HeadlessFx.call(() -> new LevelChoice<>("Level", name -> name, asked::add));

  private List<String> selected() {
    return HeadlessFx.call(() ->
        choice.getChildren().stream()
            .map(ToggleButton.class::cast)
            .filter(ToggleButton::isSelected)
            .map(ToggleButton::getText)
            .toList());
  }

  @Test
  void oneLevelIsNoChoiceAndTakesNoRoom() {
    HBox row = HeadlessFx.call(() -> new HBox(choice));
    Scene scene = Snapshots.show(row, 400, 60);
    HeadlessFx.run(() -> choice.show(List.of("Day"), "Day"));
    assertFalse(HeadlessFx.call(choice::isVisible));
    assertEquals(0.0, HeadlessFx.call(() -> row.prefWidth(-1)));

    HeadlessFx.run(() -> choice.show(List.of("Day", "Week"), "Day"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(HeadlessFx.call(choice::isVisible));
    assertTrue(HeadlessFx.call(() -> row.prefWidth(-1)) > 40);
  }

  @Test
  void thePageSaysWhichLevelIsTheCurrentOne() {
    Scene scene = Snapshots.show(HeadlessFx.call(() -> new HBox(choice)), 400, 60);
    HeadlessFx.run(() -> choice.show(List.of("Day", "Week", "Month"), "Day"));
    HeadlessFx.awaitLayout(scene);
    assertEquals(AccessibleRole.TOOL_BAR, HeadlessFx.call(choice::getAccessibleRole));
    assertEquals(List.of("Day"), selected());

    HeadlessFx.click(scene, () -> choice.getChildren().get(1));
    assertEquals(List.of("Week"), asked);
    assertEquals(List.of("Day"), selected(), "not before the page has it");
    HeadlessFx.run(() -> choice.show(List.of("Day", "Week", "Month"), "Week"));
    assertEquals(List.of("Week"), selected());

    HeadlessFx.run(() -> choice.getChildren().get(2).requestFocus());
    HeadlessFx.type(KeyCode.SPACE);
    assertEquals(List.of("Week", "Month"), asked);
  }
}
