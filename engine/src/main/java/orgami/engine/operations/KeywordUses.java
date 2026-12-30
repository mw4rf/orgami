package orgami.engine.operations;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;

/**
 * Where a file has a task keyword.
 *
 * @param entries how many headlines have it
 * @param lines how many lines declare it
 */
public record KeywordUses(int entries, int lines) {
  /** Returns the keywords that a file writes, sorted. */
  public static SortedMap<String, KeywordUses> of(OrgFile file) {
    SortedMap<String, KeywordUses> uses = new TreeMap<>();
    SourceText source = file.document().source();
    file.document().allEntries().stream()
        .flatMap(entry -> entry.headline().keyword().stream())
        .forEach(word -> uses.merge(source.text(word), new KeywordUses(1, 0), KeywordUses::plus));
    SettingLines lines = new SettingLines(file.document());
    List<String> declared = lines.values(RenameKeyword.DECLARATIONS);
    for (String word : new LinkedHashSet<>(file.settings().keywords().words())) {
      int count =
          (int)
              declared.stream()
                  .filter(value -> !RenameKeyword.replaced(value, word, "").equals(value))
                  .count();
      if (count > 0) {
        uses.merge(word, new KeywordUses(0, count), KeywordUses::plus);
      }
    }
    return uses;
  }

  public KeywordUses plus(KeywordUses other) {
    return new KeywordUses(entries + other.entries, lines + other.lines);
  }
}
