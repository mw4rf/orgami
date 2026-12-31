package orgami.app.journal;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.scene.AccessibleRole;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;

/**
 * The choice of one of several levels, drawn as the choice of the view of the Agenda: words in a
 * row, the current one in the accent. With one level there is nothing to choose: it is not there
 * and takes no room.
 */
final class LevelChoice<L> extends HBox {
  private final Function<L, String> name;
  private final Consumer<L> choose;
  private List<L> offered = List.of();

  /**
   * @param spoken what the choice is called for a screen reader
   * @param name returns the word of a level
   * @param choose is asked for a level; {@link #show} then says which one it is
   */
  LevelChoice(String spoken, Function<L, String> name, Consumer<L> choose) {
    this.name = name;
    this.choose = choose;
    getStyleClass().addAll("page-views", "level-choice");
    setAccessibleRole(AccessibleRole.TOOL_BAR);
    setAccessibleText(spoken);
    setMinWidth(USE_PREF_SIZE);
    setVisible(false);
    managedProperty().bind(visibleProperty());
  }

  /** Offers some levels, in this order, and marks the one that the page shows. */
  void show(List<L> levels, L current) {
    if (!levels.equals(offered)) {
      offered = List.copyOf(levels);
      List<ToggleButton> buttons = new ArrayList<>();
      offered.forEach(level -> buttons.add(button(level)));
      getChildren().setAll(buttons);
      setVisible(offered.size() > 1);
    }
    for (int i = 0; i < offered.size(); i++) {
      ((ToggleButton) getChildren().get(i)).setSelected(offered.get(i).equals(current));
    }
  }

  private ToggleButton button(L level) {
    ToggleButton button = new ToggleButton(name.apply(level));
    button.setAccessibleText(button.getText());
    button.setMinWidth(USE_PREF_SIZE);
    // The page decides which button is selected, not the click.
    button.setOnAction(_ -> {
      button.setSelected(!button.isSelected());
      choose.accept(level);
    });
    return button;
  }
}
