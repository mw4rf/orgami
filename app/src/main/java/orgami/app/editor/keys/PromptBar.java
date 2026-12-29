package orgami.app.editor.keys;

import java.net.URL;
import javafx.scene.control.Label;

/** The line under the text while something is searched, and for a short message after it. */
final class PromptBar extends Label {
  static final String STYLESHEET = "/orgami/app/editor/keys/keys.css";

  PromptBar() {
    getStyleClass().add("editor-prompt");
    getStylesheets().add(stylesheet());
    setMnemonicParsing(false);
  }

  static String stylesheet() {
    URL url = PromptBar.class.getResource(STYLESHEET);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + STYLESHEET);
    }
    return url.toExternalForm();
  }
}
