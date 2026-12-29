package orgami.app.session;

import java.util.List;
import java.util.stream.Collectors;
import orgami.engine.preferences.PreferenceWord;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** Writes a saved search as a view of the preferences (plan/CONFIG.md §7). */
final class ViewText {
  private ViewText() {}

  /**
   * Returns a preferences text with one view more after everything else. What was there stays as it
   * is. Whoever writes the result reads it first: a list of views written on one line, for
   * instance, takes no other after it.
   *
   * @param view its blocks have a query, and grouping and order as only presentation
   */
  static String appended(String text, ViewPreferences view) {
    String newLine = text.contains("\r\n") ? "\r\n" : "\n";
    StringBuilder added = new StringBuilder(text);
    if (!text.isEmpty()) {
      added.append(text.endsWith("\n") ? newLine : newLine + newLine);
    }
    added.append("[[view]]").append(newLine);
    added.append("name = ").append(quoted(view.name())).append(newLine);
    for (ViewPreferences.Block block : view.blocks()) {
      added.append(newLine).append("  [[view.block]]").append(newLine);
      added.append("  query = ").append(quoted(block.query())).append(newLine);
      if (block.groupBy() != NamedGroup.NONE && block.groupBy() instanceof PreferenceWord word) {
        added.append("  group_by = ").append(quoted(word.word())).append(newLine);
      }
      if (!block.sort().isEmpty()) {
        added.append("  sort = ").append(quoted(block.sort())).append(newLine);
      }
    }
    return added.toString();
  }

  private static String quoted(List<String> texts) {
    return texts.stream().map(ViewText::quoted).collect(Collectors.joining(", ", "[", "]"));
  }

  private static String quoted(String text) {
    StringBuilder quoted = new StringBuilder("\"");
    text.chars()
        .forEach(c -> {
          if (c == '"' || c == '\\') {
            quoted.append('\\').append((char) c);
          } else if (c < 0x20 || c == 0x7f) {
            quoted.append(String.format("\\u%04X", c));
          } else {
            quoted.append((char) c);
          }
        });
    return quoted.append('"').toString();
  }
}
