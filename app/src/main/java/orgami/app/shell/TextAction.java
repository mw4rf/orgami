package orgami.app.shell;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCombination;
import orgami.app.command.Shortcuts;
import orgami.app.editor.EditorControl;

/**
 * What can be asked of the text field or the editor that has the focus. These are no commands of
 * the registry: the fields handle the keys of the system themselves, so their shortcuts are only
 * shown.
 */
enum TextAction {
  CUT("menu.edit.cut", "Cmd-X", TextInputControl::cut, EditorControl::cut),
  COPY("menu.edit.copy", "Cmd-C", TextInputControl::copy, EditorControl::copy),
  PASTE("menu.edit.paste", "Cmd-V", TextInputControl::paste, EditorControl::paste),
  SELECT_ALL(
      "menu.edit.select-all", "Cmd-A", TextInputControl::selectAll, EditorControl::selectAll);

  private final String messageKey;
  private final String shortcut;
  private final Consumer<TextInputControl> action;
  private final Consumer<EditorControl> inEditor;

  TextAction(
      String messageKey,
      String shortcut,
      Consumer<TextInputControl> action,
      Consumer<EditorControl> inEditor) {
    this.messageKey = messageKey;
    this.shortcut = shortcut;
    this.action = action;
    this.inEditor = inEditor;
  }

  String messageKey() {
    return messageKey;
  }

  Optional<KeyCombination> shortcut() {
    return Shortcuts.parse(shortcut);
  }

  /** Whether a node has a text that these can be asked of. */
  static boolean apply(Node node) {
    return node instanceof TextInputControl || node instanceof EditorControl;
  }

  /** Does it in the node that has the focus; nothing if that one has no text. */
  void run(Node node) {
    switch (node) {
      case TextInputControl field -> action.accept(field);
      case EditorControl editor -> inEditor.accept(editor);
      case null, default -> {}
    }
  }
}
