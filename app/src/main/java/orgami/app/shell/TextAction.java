package orgami.app.shell;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCombination;
import orgami.app.command.Shortcuts;

/**
 * What can be asked of the text field that has the focus. These are no commands of the registry:
 * the fields handle the keys of the system themselves, so their shortcuts are only shown.
 */
enum TextAction {
  CUT("menu.edit.cut", "Cmd-X", TextInputControl::cut),
  COPY("menu.edit.copy", "Cmd-C", TextInputControl::copy),
  PASTE("menu.edit.paste", "Cmd-V", TextInputControl::paste),
  SELECT_ALL("menu.edit.select-all", "Cmd-A", TextInputControl::selectAll);

  private final String messageKey;
  private final String shortcut;
  private final Consumer<TextInputControl> action;

  TextAction(String messageKey, String shortcut, Consumer<TextInputControl> action) {
    this.messageKey = messageKey;
    this.shortcut = shortcut;
    this.action = action;
  }

  String messageKey() {
    return messageKey;
  }

  Optional<KeyCombination> shortcut() {
    return Shortcuts.parse(shortcut);
  }

  void run(TextInputControl field) {
    action.accept(field);
  }
}
