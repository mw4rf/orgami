package orgami.engine.preferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The changes of a preferences file that give a task keyword another name. Pure. */
public final class KeywordChanges {
  private static final PreferencePath SEQUENCES = PreferencePath.of("todo", "sequence");
  private static final PreferencePath KEYWORDS = PreferencePath.of("todo", "keyword");

  private KeywordChanges() {}

  /**
   * Returns the changes of section {@code todo}: the word in the sequences, and its settings. A
   * file without sequences gets the built-in ones with the new word.
   *
   * @return nothing if the preferences do not have the keyword
   */
  public static List<PreferencesChange> renaming(
      PreferencesDocument document, String from, String to) {
    List<PreferencesChange> changes = new ArrayList<>();
    Object sequences = document.value(SEQUENCES).orElse(null);
    if (sequences instanceof List<?> items) {
      for (int i = 0; i < items.size(); i++) {
        for (String key : List.of("active", "done")) {
          PreferencePath path = SEQUENCES.item(i).key(key);
          if (document.value(path).orElse(null) instanceof List<?> words && words.contains(from)) {
            changes.add(PreferencesChange.set(path, replaced(words, from, to)));
          }
        }
      }
    } else {
      List<TodoPreferences.Sequence> standard = TodoPreferences.DEFAULTS.sequences();
      if (standard.stream()
          .anyMatch(one -> one.active().contains(from) || one.done().contains(from))) {
        for (TodoPreferences.Sequence one : standard) {
          Map<String, Object> table = new LinkedHashMap<>();
          table.put("active", replaced(one.active(), from, to));
          table.put("done", replaced(one.done(), from, to));
          changes.add(new PreferencesChange.Insert(SEQUENCES, changes.size(), table));
        }
      }
    }
    if (changes.isEmpty()) {
      return changes;
    }
    if (document.value(KEYWORDS.key(from)).orElse(null) instanceof Map<?, ?> settings) {
      settings.forEach((key, value) ->
          changes.add(new PreferencesChange.Set(KEYWORDS.key(to).key(key.toString()), value)));
      changes.add(new PreferencesChange.Remove(KEYWORDS.key(from)));
    }
    return changes;
  }

  private static List<String> replaced(List<?> words, String from, String to) {
    return words.stream().map(word -> word.equals(from) ? to : word.toString()).toList();
  }
}
