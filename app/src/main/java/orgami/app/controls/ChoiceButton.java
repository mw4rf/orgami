package orgami.app.controls;

import java.util.List;
import java.util.function.Consumer;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;

/**
 * A value and the menu of those that can take its place. A choice changes nothing here: it is
 * handed on, and the button shows it once it is told to.
 */
public final class ChoiceButton extends MenuButton {
  /**
   * A line of the menu.
   *
   * @param current whether it is the value that the button shows
   */
  public record Choice(String name, boolean current, Runnable chosen) {}

  private final String name;

  /**
   * @param name what the value is, for a screen reader, which reads the value after it
   */
  public ChoiceButton(String name) {
    getStyleClass().add("choice-button");
    setMnemonicParsing(false);
    this.name = name;
    setAccessibleText(name);
    setMaxWidth(Double.MAX_VALUE);
  }

  /** Shows a value and what can be chosen. */
  public void show(String value, List<Choice> choices) {
    setText(value);
    setItems(getItems()::setAll, choices);
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    if (attribute != AccessibleAttribute.TEXT) {
      return super.queryAccessibleAttribute(attribute, parameters);
    }
    String value = getText();
    return value == null || value.isEmpty() || value.equals(name) ? name : name + ", " + value;
  }

  /** Makes a menu of its own out of choices. */
  public static ContextMenu menu(List<Choice> choices) {
    ContextMenu menu = new ContextMenu();
    setItems(menu.getItems()::setAll, choices);
    return menu;
  }

  private static void setItems(Consumer<List<MenuItem>> items, List<Choice> choices) {
    items.accept(items(choices));
  }

  /** Makes the items of a menu that has others too. */
  static List<MenuItem> items(List<Choice> choices) {
    return choices.stream()
        .map(choice -> {
          CheckMenuItem item = new CheckMenuItem(choice.name());
          // A name of the user may contain an underscore, which is not a mnemonic.
          item.setMnemonicParsing(false);
          item.setSelected(choice.current());
          item.setOnAction(_ -> choice.chosen().run());
          return (MenuItem) item;
        })
        .toList();
  }
}
