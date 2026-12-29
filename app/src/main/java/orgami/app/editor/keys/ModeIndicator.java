package orgami.app.editor.keys;

import javafx.beans.binding.Bindings;
import javafx.scene.control.Label;
import orgami.app.i18n.Messages;

/**
 * Shows the mode of the keys and the command that is not complete, such as {@code Normal 2d}. Takes
 * no room when there is nothing to tell, which is most of the time without modes.
 */
public final class ModeIndicator extends Label {
  public ModeIndicator(KeyLayer layer, Messages messages) {
    getStyleClass().add("mode-indicator");
    getStylesheets().add(PromptBar.stylesheet());
    setMnemonicParsing(false);
    textProperty()
        .bind(
            Bindings.createStringBinding(
                () -> text(layer, messages), layer.modeProperty(), layer.pendingProperty()));
    visibleProperty().bind(textProperty().isNotEmpty());
    managedProperty().bind(visibleProperty());
  }

  private static String text(KeyLayer layer, Messages messages) {
    String mode = layer.mode() == KeyMode.TEXT ? "" : messages.text(layer.mode().message());
    return (mode + " " + layer.pending()).strip();
  }
}
