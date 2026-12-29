package orgami.engine.editing.tables;

import java.nio.file.Path;
import java.util.List;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;

/** A text and a caret, as an editor has them. */
record Buffer(String text, int caret) {

  /** Reads a text with {@link TableCase#CARET} in it. */
  static Buffer of(String marked) {
    int caret = marked.indexOf(TableCase.CARET);
    return new Buffer(marked.replace(TableCase.CARET, ""), caret);
  }

  String marked() {
    return text.substring(0, caret) + TableCase.CARET + text.substring(caret);
  }

  TableResult run(TableCommand command) {
    return command.run(text, caret, settings(text));
  }

  private static Settings settings(String text) {
    return new SettingsReader(Preferences.DEFAULTS)
        .read(Path.of("case.org"), SourceText.of(text))
        .settings();
  }

  Buffer after(TableResult.Edits result) {
    StringBuilder after = new StringBuilder(text);
    List<TextEdit> edits = result.edits();
    for (TextEdit edit : edits.reversed()) {
      after.replace(edit.start(), edit.end(), edit.replacement());
    }
    return new Buffer(after.toString(), result.caret());
  }

  /** Runs a command that must change something, and gives the text with its caret. */
  static String after(TableCommand command, String marked) {
    Buffer buffer = of(marked);
    return switch (buffer.run(command)) {
      case TableResult.Edits edits -> buffer.after(edits).marked();
      case TableResult other -> throw new AssertionError(other);
    };
  }
}
