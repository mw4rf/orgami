package orgami.app.controls;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyEvent;

/**
 * A value and the menu of those that can take its place. A choice changes nothing here: it is
 * handed on, and the button shows it once it is told to.
 */
public final class ChoiceButton extends MenuButton {
  /**
   * A line of the menu.
   *
   * @param key the character that chooses it while the menu is open; shown beside the name
   * @param current whether it is the value that the button shows
   */
  public record Choice(String name, Optional<String> key, boolean current, Runnable chosen) {
    public Choice(String name, boolean current, Runnable chosen) {
      this(name, Optional.empty(), current, chosen);
    }
  }

  /** What is chosen by a key while the menu of the button is open. */
  private List<Choice> choices = List.of();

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
    addEventHandler(
        KeyEvent.KEY_TYPED,
        event -> {
          if (isShowing()) {
            choose(event, choices, this::hide);
          }
        });
  }

  /** Shows a value and what can be chosen. */
  public void show(String value, List<Choice> choices) {
    setText(value);
    this.choices = List.copyOf(choices);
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

  /**
   * Makes a menu of its own out of choices. While a {@link #submenu} of it is open, the keys are
   * those of that one.
   */
  public static ContextMenu menu(List<Choice> choices) {
    ContextMenu menu = new ContextMenu();
    setItems(menu.getItems()::setAll, choices);
    menu.addEventHandler(
        KeyEvent.KEY_TYPED,
        event ->
            choose(
                event,
                menu.getItems().stream()
                    .filter(Submenu.class::isInstance)
                    .map(Submenu.class::cast)
                    .filter(Menu::isShowing)
                    .findFirst()
                    .map(open -> open.choices)
                    .orElse(choices),
                menu::hide));
    return menu;
  }

  /** Makes a line of a {@link #menu} that opens other choices. */
  public static Menu submenu(String name, List<Choice> choices) {
    return new Submenu(name, choices);
  }

  private static final class Submenu extends Menu {
    private final List<Choice> choices;

    Submenu(String name, List<Choice> choices) {
      super(name);
      this.choices = List.copyOf(choices);
      setMnemonicParsing(false);
      setItems(getItems()::setAll, choices);
    }
  }

  /** Runs the first choice that has the character typed, as a click on it would. */
  private static void choose(KeyEvent event, List<Choice> choices, Runnable hide) {
    if (event.isShortcutDown() || event.isControlDown()) {
      return;
    }
    choices.stream()
        .filter(choice -> choice.key().filter(event.getCharacter()::equals).isPresent())
        .findFirst()
        .ifPresent(choice -> {
          event.consume();
          hide.run();
          choice.chosen().run();
        });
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
          choice.key().ifPresent(key -> item.setGraphic(keyLabel(key)));
          item.setOnAction(_ -> choice.chosen().run());
          return (MenuItem) item;
        })
        .toList();
  }

  /** A screen reader does not say it: a menu gives it the name of a check item alone. */
  private static Label keyLabel(String key) {
    Label label = new Label(key);
    label.getStyleClass().add("choice-key");
    return label;
  }
}
