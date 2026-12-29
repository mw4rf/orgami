package orgami.engine.editing.structure;

import java.nio.file.Path;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/**
 * A text with its caret written in it as {@code <!>}, the other end of the selection as {@code
 * <@>}.
 */
record MarkedText(String text, Selection selection) {
  private static final String CARET = "<!>";
  private static final String ANCHOR = "<@>";

  static MarkedText of(String marked) {
    int caret = marked.replace(ANCHOR, "").indexOf(CARET);
    int anchor = marked.replace(CARET, "").indexOf(ANCHOR);
    return new MarkedText(
        marked.replace(ANCHOR, "").replace(CARET, ""),
        new Selection(anchor < 0 ? caret : anchor, caret));
  }

  /** Returns the text with the marks; one mark if nothing is selected. */
  static String write(String text, Selection selection) {
    StringBuilder marked = new StringBuilder(text);
    if (selection.isEmpty()) {
      return marked.insert(selection.caret(), CARET).toString();
    }
    boolean caretLast = selection.caret() > selection.anchor();
    marked.insert(selection.end(), caretLast ? CARET : ANCHOR);
    return marked.insert(selection.start(), caretLast ? ANCHOR : CARET).toString();
  }

  static Settings settings(String text, Preferences preferences) {
    return new SettingsReader(preferences)
        .read(Path.of("input.org"), SourceText.of(text))
        .settings();
  }

  EditorText file(Preferences preferences) {
    return EditorText.file(text, settings(text, preferences), preferences);
  }
}
