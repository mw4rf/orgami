package orgami.app.session;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceWord;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** Writes a saved search as a view of the preferences (plan/CONFIG.md §7). */
final class SavedView {
  private static final PreferencePath VIEWS = PreferencePath.of("view");

  private SavedView() {}

  /**
   * Returns the change that puts a view after those of a document.
   *
   * @param view its blocks have a query, and grouping and order as only presentation
   */
  static PreferencesChange added(PreferencesDocument document, ViewPreferences view) {
    int views = document.value(VIEWS).orElse(null) instanceof List<?> written ? written.size() : 0;
    return new PreferencesChange.Insert(
        VIEWS,
        views,
        table("name", view.name(), "block", view.blocks().stream().map(SavedView::block).toList()));
  }

  private static Map<String, Object> block(ViewPreferences.Block block) {
    Map<String, Object> table = table("query", block.query());
    if (block.groupBy() != NamedGroup.NONE && block.groupBy() instanceof PreferenceWord word) {
      table.put("group_by", word.word());
    }
    if (!block.sort().isEmpty()) {
      table.put("sort", block.sort());
    }
    ViewPreferences.Block written =
        new ViewPreferences.Block(
            "",
            block.query(),
            Optional.empty(),
            table.containsKey("group_by") ? block.groupBy() : NamedGroup.NONE,
            block.sort(),
            List.of(),
            Optional.empty());
    if (!written.equals(block)) {
      throw new IllegalArgumentException("not a saved search");
    }
    return table;
  }

  private static Map<String, Object> table(Object... keysAndValues) {
    Map<String, Object> table = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      table.put((String) keysAndValues[i], keysAndValues[i + 1]);
    }
    return table;
  }
}
