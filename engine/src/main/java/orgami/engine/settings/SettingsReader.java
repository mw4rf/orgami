package orgami.engine.settings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TodoPreferences.SequenceType;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * Merges the preferences with the keyword lines of a file (plan/ORG-FORMAT.md §7).
 *
 * <p>Total and pure: any text gives settings, and nothing is opened. Keyword lines are found
 * whatever the task keywords are, so a file is parsed a first time to find them and, with the
 * result, a second time. {@link #syntax} does the first part for whoever loads files.
 *
 * <p>Immutable; it may be used by several threads.
 */
public final class SettingsReader {
  private static final String MARK = "#+";
  private static final List<String> TODO_KEYS = List.of("TODO", "SEQ_TODO", "TYP_TODO");
  private static final Pattern QUOTED_LINK =
      Pattern.compile("\"(.+[^\\\\])\"[ \\t]+(.+)", Pattern.DOTALL);
  private static final Pattern LINK = Pattern.compile("(\\S+)[ \\t]+(.+)", Pattern.DOTALL);

  private final Preferences preferences;
  private final TodoKeywords standardKeywords;
  private final SyntaxSettings standardSyntax;

  public SettingsReader(Preferences preferences) {
    this.preferences = preferences;
    this.standardKeywords =
        new TodoKeywords(
            preferences.todo().sequences().stream()
                .map(sequence ->
                    new KeywordSequence(sequence.type(), sequence.active(), sequence.done()))
                .toList(),
            preferences.todo().keywords());
    this.standardSyntax = Settings.syntax(standardKeywords);
  }

  /**
   * Returns the settings with which a text must be parsed. A file with a {@code #+TODO:}, {@code
   * #+SEQ_TODO:} or {@code #+TYP_TODO:} line has the keywords of these lines and no other; it is
   * the only one that this method parses.
   *
   * @param path the file that has the text; nothing depends on it today
   */
  public SyntaxSettings syntax(Path path, SourceText text) {
    return mayDeclareKeywords(text.text())
        ? Settings.syntax(keywords(new KeywordLines(OrgParser.parse(text, standardSyntax))))
        : standardSyntax;
  }

  /** Parses a text with its own settings. */
  public OrgFile read(Path path, SourceText text) {
    Document document = OrgParser.parse(text, syntax(path, text));
    return new OrgFile(path, document, settings(document));
  }

  /**
   * Returns the settings of a document. The task keywords with which it was parsed do not matter
   * here.
   */
  public Settings settings(Document document) {
    KeywordLines lines = new KeywordLines(document);
    StartupOptions startup = new StartupOptions(preferences);
    lines.values("STARTUP").forEach(startup::add);
    List<String> titles = lines.values("TITLE").stream().filter(title -> !title.isEmpty()).toList();
    return new Settings(
        keywords(lines),
        priorities(lines),
        tags(lines, startup),
        titles.isEmpty() ? Optional.empty() : Optional.of(String.join(" ", titles)),
        lines.values("CATEGORY").reversed().stream().findFirst(),
        propertyDefaults(lines),
        preferences.properties(),
        startup.folded(),
        startup.log(),
        lines.values("ARCHIVE").stream().findFirst().orElse(preferences.archive().location()),
        linkAbbreviations(lines),
        lines.spans("SETUPFILE").stream().filter(value -> !value.isEmpty()).toList());
  }

  /** Returns whether a text has the characters of a keyword declaration, perhaps not as a line. */
  private static boolean mayDeclareKeywords(String text) {
    for (int at = text.indexOf(MARK); at >= 0; at = text.indexOf(MARK, at + 1)) {
      for (String key : TODO_KEYS) {
        int start = at + MARK.length();
        if (text.regionMatches(true, start, key, 0, key.length())
            && text.startsWith(":", start + key.length())) {
          return true;
        }
      }
    }
    return false;
  }

  /** The kinds of lines come in this order, whatever their order in the file (V-05). */
  private TodoKeywords keywords(KeywordLines lines) {
    if (TODO_KEYS.stream().allMatch(key -> lines.spans(key).isEmpty())) {
      return standardKeywords;
    }
    TodoKeywords.Lines sequences = new TodoKeywords.Lines(preferences.todo().keywords());
    lines.values("TYP_TODO").forEach(value -> sequences.add(SequenceType.TYPE, value));
    lines.values("TODO").forEach(value -> sequences.add(SequenceType.SEQUENCE, value));
    lines.values("SEQ_TODO").forEach(value -> sequences.add(SequenceType.SEQUENCE, value));
    return sequences.read();
  }

  /** Only the first line counts; Org ignores it when it has fewer than three values. */
  private PriorityRange priorities(KeywordLines lines) {
    return lines.values("PRIORITIES").stream()
        .findFirst()
        .map(Words::of)
        .filter(values -> values.size() >= 3)
        .map(values ->
            new PriorityRange(
                PriorityRange.read(values.get(0)),
                PriorityRange.read(values.get(1)),
                PriorityRange.read(values.get(2))))
        .orElseGet(() -> PriorityRange.of(preferences.priorities()));
  }

  private TagSettings tags(KeywordLines lines, StartupOptions startup) {
    List<String> fileTags = new ArrayList<>();
    for (String value : lines.values("FILETAGS")) {
      for (String word : Words.of(value)) {
        for (String tag : word.split(":")) {
          if (!tag.isEmpty()) {
            fileTags.add(tag);
          }
        }
      }
    }
    TagLines offered = new TagLines();
    if (startup.persistentTags()) {
      offered.add(preferences.tags());
    }
    lines.values("TAGS").forEach(offered::add);
    return new TagSettings(
        fileTags,
        preferences.tags().inherit(),
        Set.copyOf(preferences.tags().excludeFromInheritance()),
        offered.offered(),
        offered.groups());
  }

  private static Map<String, String> propertyDefaults(KeywordLines lines) {
    Map<String, String> defaults = new LinkedHashMap<>();
    for (String line : lines.values("PROPERTY")) {
      int keyEnd = 0;
      while (keyEnd < line.length() && !OrgCharacters.isWhitespace(line.charAt(keyEnd))) {
        keyEnd++;
      }
      int valueStart = keyEnd;
      while (valueStart < line.length() && OrgCharacters.isBlank(line.charAt(valueStart))) {
        valueStart++;
      }
      if (keyEnd == 0 || valueStart == keyEnd) {
        continue;
      }
      String value = line.substring(valueStart);
      boolean appended = keyEnd > 1 && line.charAt(keyEnd - 1) == '+';
      String key = Settings.propertyKey(line.substring(0, appended ? keyEnd - 1 : keyEnd));
      if (appended) {
        defaults.merge(key, value, (old, more) -> old + " " + more);
      } else {
        defaults.put(key, value);
      }
    }
    return defaults;
  }

  /** An abbreviation with spaces is between quotes. The last definition of one wins. */
  private static Map<String, String> linkAbbreviations(KeywordLines lines) {
    Map<String, String> abbreviations = new LinkedHashMap<>();
    for (String line : lines.values("LINK")) {
      Matcher quoted = QUOTED_LINK.matcher(line);
      Matcher link = quoted.lookingAt() ? quoted : LINK.matcher(line);
      if (link == quoted || link.lookingAt()) {
        abbreviations.put(link.group(1), link.group(2));
      }
    }
    return abbreviations;
  }
}
