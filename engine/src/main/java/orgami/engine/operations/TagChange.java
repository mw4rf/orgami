package orgami.engine.operations;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Puts a tag in the place of another one wherever a file writes it, or takes it away: on headlines,
 * as {@code org-set-tags} does with the new list (oracle {@code tags-everywhere-*}), and in the
 * lines {@code #+FILETAGS:} and {@code #+TAGS:}. A tag that an entry inherits is changed where it
 * is written and nowhere else.
 */
final class TagChange {
  private static final String FILE_TAGS = "FILETAGS";
  private static final String OFFERED_TAGS = "TAGS";
  private static final List<String> LINES = List.of(FILE_TAGS, OFFERED_TAGS);

  private static final Pattern FILE_TAG = Pattern.compile("[^: \\t\\n\\x0B\\f\\r]+");
  private static final Pattern WORD = Pattern.compile("[^ \\t\\n\\x0B\\f\\r]+");

  /** A tag of a {@code #+TAGS:} line with the key that selects it. */
  private static final Pattern OFFERED = Pattern.compile("(.+?)(\\(.\\))?");

  private final String from;
  private final Optional<String> to;

  /** Whether the file has the new tag for itself, as far as its lines are changed. */
  private boolean isFileTag;

  /** Whether the new tag is offered, as far as the lines are changed. */
  private boolean isOffered;

  private TagChange(String from, Optional<String> to) {
    this.from = from;
    this.to = to;
  }

  /**
   * @param to nothing to take the tag away
   */
  static Outcome plan(Situation situation, String from, Optional<String> to) {
    Document document = situation.file().document();
    PlanBuilder plan = new PlanBuilder(document);
    if (to.isPresent() && !SetTags.isTag(to.get())) {
      plan.refuse(Refusal.INVALID_TAG, 0);
      return plan.build();
    }
    if (to.filter(from::equals).isPresent()) {
      return new Outcome.NoChange();
    }
    new TagChange(from, to).change(situation, plan);
    return plan.build();
  }

  /** Returns where each tag of a file is written. */
  static SortedMap<String, TagUses> uses(OrgFile file) {
    SortedMap<String, TagUses> uses = new TreeMap<>();
    SourceText source = file.document().source();
    for (Entry entry : file.document().allEntries()) {
      new HashSet<>(entry.headline().tagNames(source))
          .forEach(tag -> uses.merge(tag, new TagUses(1, 0), TagUses::plus));
    }
    SettingLines lines = new SettingLines(file.document());
    for (String key : LINES) {
      for (String value : lines.values(List.of(key))) {
        words(key.equals(FILE_TAGS) ? FILE_TAG : WORD, value).stream()
            .map(word -> key.equals(FILE_TAGS) ? word.written : word.tag)
            .filter(SetTags::isTag)
            .distinct()
            .forEach(tag -> uses.merge(tag, new TagUses(0, 1), TagUses::plus));
      }
    }
    return uses;
  }

  private void change(Situation situation, PlanBuilder plan) {
    Document document = situation.file().document();
    SourceText source = document.source();
    int column = situation.preferences().tags().column();
    List<Entry> entries = document.allEntries();
    for (int i = 0; i < entries.size(); i++) {
      List<String> own = entries.get(i).headline().tagNames(source);
      if (own.contains(from)) {
        List<String> tags = changed(own);
        plan.outline(i, outline -> outline.withTags(tags));
        plan.headline(
            i,
            Headline.of(source, entries.get(i), situation.file().settings().syntax())
                .withTags(tags)
                .aligned(column));
      }
    }
    SettingLines lines = new SettingLines(document);
    isFileTag =
        lines.values(List.of(FILE_TAGS)).stream()
            .flatMap(value -> words(FILE_TAG, value).stream())
            .anyMatch(word -> to.filter(word.written::equals).isPresent());
    isOffered =
        lines.values(List.of(OFFERED_TAGS)).stream()
            .flatMap(value -> words(WORD, value).stream())
            .anyMatch(this::isNew);
    lines.rewrite(plan, LINES, this::changed);
  }

  /** The tag that is there already keeps its place, and is there once. */
  private List<String> changed(List<String> own) {
    boolean had = to.isPresent() && own.contains(to.get());
    List<String> tags = new ArrayList<>();
    for (String tag : own) {
      String now = tag.equals(from) && !had ? to.orElse(from) : tag;
      if (!now.equals(from) && !(to.filter(now::equals).isPresent() && tags.contains(now))) {
        tags.add(now);
      }
    }
    return tags;
  }

  private String changed(String key, String value) {
    return key.equals(FILE_TAGS) ? fileTags(value) : offered(value);
  }

  // --- The lines of the file ------------------------------------------------

  /** A word of a line. */
  private static final class Word {
    private final int start;
    private final int end;
    private String tag;

    /** The key that selects the tag, in parentheses; may be empty. */
    private final String key;

    /** The place of the opening bracket of its group, or -1. */
    private final int group;

    private String written;
    private boolean gone;

    Word(int start, int end, String text, int group) {
      this.start = start;
      this.end = end;
      this.group = group;
      this.written = text;
      Matcher parts = OFFERED.matcher(text);
      boolean matches = parts.matches();
      this.tag = matches ? parts.group(1) : text;
      this.key = matches && parts.group(2) != null ? parts.group(2) : "";
    }

    boolean is(String text) {
      return written.equals(text);
    }

    void rename(String name) {
      tag = name;
      written = name + key;
    }

    boolean isMark() {
      return is("{") || is("}") || is("[") || is("]") || is(":");
    }
  }

  private static List<Word> words(Pattern pattern, String value) {
    List<Word> words = new ArrayList<>();
    Matcher word = pattern.matcher(value);
    int group = -1;
    while (word.find()) {
      String text = word.group();
      if (text.equals("{") || text.equals("[")) {
        group = words.size();
      }
      words.add(new Word(word.start(), word.end(), text, group));
      if (text.equals("}") || text.equals("]")) {
        group = -1;
      }
    }
    return words;
  }

  /** Returns the line with the words that are left, and what was before each of them. */
  private static String written(String value, List<Word> words) {
    if (words.stream().allMatch(word -> word.gone)) {
      return "";
    }
    StringBuilder text = new StringBuilder(value.substring(0, words.getFirst().start));
    boolean any = false;
    for (int i = 0; i < words.size(); i++) {
      Word word = words.get(i);
      if (!word.gone) {
        text.append(any ? value.substring(words.get(i - 1).end, word.start) : "")
            .append(word.written);
        any = true;
      }
    }
    return text.append(value.substring(words.getLast().end)).toString();
  }

  private boolean isNew(Word word) {
    return to.filter(word.tag::equals).isPresent();
  }

  /** The value has tags between colons or blanks. The file has each once. */
  private String fileTags(String value) {
    List<Word> words = words(FILE_TAG, value);
    List<Word> ours = words.stream().filter(word -> word.written.equals(from)).toList();
    for (Word word : ours) {
      if (to.isEmpty() || isFileTag) {
        word.gone = true;
      } else {
        word.rename(to.get());
        isFileTag = true;
      }
    }
    return ours.isEmpty() ? value : written(value, words);
  }

  /**
   * A tag is offered once by itself, and once in each group that has it. The name of a group stays
   * in its place; without it, the group is one of plain tags. A group without tags goes away.
   */
  private String offered(String value) {
    List<Word> words = words(WORD, value);
    List<Word> ours =
        words.stream().filter(word -> word.tag.equals(from) && !word.isMark()).toList();
    if (ours.isEmpty()) {
      return value;
    }
    for (Word word : ours) {
      int after = words.indexOf(word) + 1;
      boolean named =
          after == word.group + 2
              && word.group >= 0
              && after < words.size()
              && words.get(after).is(":");
      List<Word> alike =
          words.stream()
              .filter(other -> other != word && other.group == word.group && !other.gone)
              .filter(this::isNew)
              .toList();
      if (to.isEmpty()) {
        word.gone = true;
        if (named) {
          words.get(after).gone = true;
        }
      } else if (named) {
        alike.forEach(other -> other.gone = true);
        word.rename(to.get());
      } else if (word.group < 0 ? isOffered : !alike.isEmpty()) {
        word.gone = true;
      } else {
        word.rename(to.get());
        isOffered = true;
      }
    }
    for (int i = 0; i < words.size(); i++) {
      int group = i;
      List<Word> inside = words.stream().filter(word -> word.group == group).toList();
      if (inside.stream().anyMatch(word -> word.gone)
          && inside.stream().allMatch(word -> word.gone || word.isMark())) {
        inside.forEach(word -> word.gone = true);
      }
    }
    return written(value, words);
  }
}
