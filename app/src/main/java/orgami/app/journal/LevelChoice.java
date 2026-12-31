package orgami.app.journal;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.scene.AccessibleRole;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import orgami.app.controls.ChoiceButton;

/**
 * The choice of one of several levels, drawn as the choice of the view of the Agenda: words in a
 * row, the current one in the accent. Where they have no room it is one button with the current
 * one, whose menu has them all. With one level there is nothing to choose: it is not there and
 * takes no room.
 */
final class LevelChoice<L> extends HBox {
  private final Function<L, String> name;
  private final Consumer<L> choose;
  private final List<ToggleButton> buttons = new ArrayList<>();

  /** What there is instead of the words where they have no room. */
  private final ChoiceButton menu;

  private List<L> offered = List.of();
  private boolean compact;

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
    menu = new ChoiceButton(spoken);
    menu.getStyleClass().add("quiet-button");
    menu.setMinWidth(USE_PREF_SIZE);
    setVisible(false);
    managedProperty().bind(visibleProperty());
  }

  /** Offers some levels, in this order, and marks the one that the page shows. */
  void show(List<L> levels, L current) {
    if (!levels.equals(offered)) {
      offered = List.copyOf(levels);
      buttons.clear();
      offered.forEach(level -> buttons.add(button(level)));
      getChildren().setAll(buttons);
      getChildren().add(menu);
      showForm();
      setVisible(offered.size() > 1);
    }
    for (int i = 0; i < offered.size(); i++) {
      buttons.get(i).setSelected(offered.get(i).equals(current));
    }
    menu.show(
        name.apply(current),
        offered.stream()
            .map(level ->
                new ChoiceButton.Choice(
                    name.apply(level), level.equals(current), () -> choose.accept(level)))
            .toList());
  }

  /** Has one button instead of the words, or the words. */
  void setCompact(boolean value) {
    if (value != compact) {
      compact = value;
      showForm();
    }
  }

  private void showForm() {
    for (ToggleButton button : buttons) {
      button.setVisible(!compact);
      button.setManaged(!compact);
    }
    menu.setVisible(compact);
    menu.setManaged(compact);
  }

  /** Returns how wide the words are, in sight or not. */
  double widthOfWords() {
    double width = snappedLeftInset() + snappedRightInset() + (buttons.size() - 1) * getSpacing();
    for (ToggleButton button : buttons) {
      width += Math.ceil(button.prefWidth(-1));
    }
    return width;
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
