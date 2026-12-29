package orgami.app.views.preferences;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.css.PseudoClass;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import orgami.app.command.Shortcuts;
import orgami.app.i18n.Messages;

/**
 * Shows the shortcut of a command. Pressed, it waits for other keys: Escape or a click elsewhere
 * leaves things as they are, the backspace key takes the shortcut away.
 */
final class ShortcutButton extends Button {
  private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");

  private final Messages messages;
  private final String command;
  private final Consumer<String> chosen;
  private final Runnable unusable;
  private Optional<KeyCombination> keys = Optional.empty();
  private boolean waiting;

  /**
   * @param chosen takes the shortcut as the file writes it, empty for none
   * @param unusable is told that the keys are no shortcut
   */
  ShortcutButton(Messages messages, String command, Consumer<String> chosen, Runnable unusable) {
    this.messages = messages;
    this.command = command;
    this.chosen = chosen;
    this.unusable = unusable;
    getStyleClass().add("shortcut-button");
    setOnAction(_ -> wait(!waiting));
    focusedProperty()
        .addListener((_, _, focused) -> {
          if (!focused) {
            wait(false);
          }
        });
    addEventFilter(KeyEvent.ANY, this::receive);
  }

  void show(Optional<KeyCombination> shortcut) {
    keys = shortcut;
    update();
  }

  boolean isWaiting() {
    return waiting;
  }

  private void wait(boolean value) {
    waiting = value;
    pseudoClassStateChanged(WAITING, value);
    update();
  }

  private void update() {
    String text =
        waiting
            ? messages.text("preferences.shortcuts.press")
            : keys.map(KeyCombination::getDisplayText)
                .orElseGet(() -> messages.text("preferences.shortcuts.none"));
    setText(text);
    setAccessibleText(messages.text("preferences.shortcuts.button", command, text));
  }

  /** While it waits, no key does anything else, those of the window included. */
  private void receive(KeyEvent event) {
    if (!waiting) {
      return;
    }
    boolean bare =
        !event.isShortcutDown()
            && !event.isControlDown()
            && !event.isAltDown()
            && !event.isShiftDown();
    if (bare && event.getCode() == KeyCode.TAB) {
      return;
    }
    event.consume();
    if (event.getEventType() != KeyEvent.KEY_PRESSED || event.getCode().isModifierKey()) {
      return;
    }
    wait(false);
    if (bare && event.getCode() == KeyCode.ESCAPE) {
      return;
    }
    if (bare && (event.getCode() == KeyCode.BACK_SPACE || event.getCode() == KeyCode.DELETE)) {
      chosen.accept("");
      return;
    }
    Shortcuts.of(event).ifPresentOrElse(chosen, unusable);
  }
}
