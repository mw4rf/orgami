package orgami.engine.history;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PropertyDrawer;

/**
 * The entries of one of two versions, by their place in {@code allEntries}, with what is needed to
 * recognise them. {@link EntryPairs#TOP} is the text before the first headline, the parent of the
 * entries that are in no other. Not safe for several threads.
 */
final class Side {
  /** A cookie in a title is computed: it says nothing of which entry this is. */
  private static final Pattern COOKIE = Pattern.compile("\\[\\d*(?:%|/\\d*)\\]");

  private static final Pattern BLANKS = Pattern.compile("\\s+");
  private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}\\p{M}]+");

  private final SourceText source;
  private final List<Entry> entries;
  private final int[] parents;
  private final int[] ends;

  /** The children of each entry, those of the top first. */
  private final List<List<Integer>> children;

  private final List<Optional<String>> ids;
  private final List<String> titles;
  private final int[][] titleWords;
  private final int[][] bodyWords;

  Side(Document document) {
    this.source = document.source();
    this.entries = document.allEntries();
    int count = entries.size();
    this.parents = new int[count];
    this.ends = new int[count];
    this.children = new ArrayList<>(count + 1);
    this.ids = new ArrayList<>(count);
    this.titles = new ArrayList<>(count);
    this.titleWords = new int[count][];
    this.bodyWords = new int[count][];
    children.add(new ArrayList<>());
    int above = EntryPairs.TOP;
    for (int i = 0; i < count; i++) {
      Entry entry = entries.get(i);
      while (above != EntryPairs.TOP && entries.get(above).level() >= entry.level()) {
        ends[above] = i;
        above = parents[above];
      }
      parents[i] = above;
      children.get(above + 1).add(i);
      children.add(new ArrayList<>());
      ids.add(entry.propertyDrawer().flatMap(this::id));
      titles.add(BLANKS.matcher(plainTitle(title(i))).replaceAll(" ").strip());
      above = i;
    }
    for (; above != EntryPairs.TOP; above = parents[above]) {
      ends[above] = count;
    }
  }

  private Optional<String> id(PropertyDrawer drawer) {
    return drawer.properties().stream()
        .filter(property ->
            property.key().filter(key -> source.text(key).equalsIgnoreCase("ID")).isPresent())
        .map(NodeProperty::value)
        .flatMap(Optional::stream)
        .map(value -> source.text(value).strip())
        .filter(value -> !value.isEmpty())
        .findFirst();
  }

  SourceText source() {
    return source;
  }

  int count() {
    return entries.size();
  }

  Entry entry(int place) {
    return entries.get(place);
  }

  int parent(int place) {
    return parents[place];
  }

  List<Integer> children(int place) {
    return children.get(place + 1);
  }

  Optional<String> id(int place) {
    return ids.get(place);
  }

  int level(int place) {
    return place == EntryPairs.TOP ? 0 : entries.get(place).level();
  }

  /** Returns the text of an entry without its children. */
  Span own(int place) {
    if (place != EntryPairs.TOP) {
      return entries.get(place).ownSpan();
    }
    return new Span(0, entries.isEmpty() ? source.length() : entries.getFirst().span().start());
  }

  /** Returns the title as in the file, with the word that comments the entry out. */
  String title(int place) {
    HeadlineLine headline = entries.get(place).headline();
    String title = headline.title().map(source::text).orElse("");
    // With mixed line endings the carriage return is a character of the line.
    title = title.endsWith("\r") ? title.substring(0, title.length() - 1) : title;
    boolean before = headline.commented() && headline.commentInTitle().isEmpty();
    return before ? "COMMENT " + title : title;
  }

  /** Returns a title without its cookies. */
  static String plainTitle(String title) {
    return title.indexOf('[') < 0 ? title : COOKIE.matcher(title).replaceAll("");
  }

  /** Returns a title with its cookies as if they had counted nothing. */
  static String withoutCounts(String title) {
    return title.indexOf('[') < 0 ? title : COOKIE.matcher(title).replaceAll("[]");
  }

  /** Returns the title by which an entry is recognised: no cookies, single spaces. */
  String name(int place) {
    return titles.get(place);
  }

  /** Returns the titles from the first level down to an entry, itself left out. */
  List<String> pathAbove(int place) {
    List<String> path = new ArrayList<>();
    for (int at = parents[place]; at != EntryPairs.TOP; at = parents[at]) {
      path.addFirst(titles.get(at));
    }
    return List.copyOf(path);
  }

  /** Returns the text of an entry and of those in it, equal wherever the entry is. */
  String subtree(int place) {
    return subtree(place, titles.get(place));
  }

  /** As {@link #subtree(int)}, whatever the title of the entry itself. */
  String subtreeWithoutTitle(int place) {
    return subtree(place, "");
  }

  private String subtree(int place, String title) {
    StringBuilder text = new StringBuilder(content(place, title));
    for (int i = place + 1; i < ends[place]; i++) {
      text.append('\n').append(level(i) - level(place)).append(content(i, titles.get(i)));
    }
    return text.toString();
  }

  /**
   * The own text of an entry without its stars, and without the blanks of its heading: another
   * level puts the tags elsewhere. The last line of a file may have no newline.
   */
  private String content(int place, String title) {
    HeadlineLine headline = entries.get(place).headline();
    String heading =
        String.join(
            "\n",
            headline.keyword().map(source::text).orElse(""),
            headline.priority().map(source::text).orElse(""),
            title,
            headline.tagNames(source).toString(),
            "");
    return heading + source.text(new Span(headline.span().end(), own(place).end())).stripTrailing();
  }

  /** Returns the words of a title, sorted, as numbers. */
  int[] titleWords(int place) {
    if (titleWords[place] == null) {
      titleWords[place] = words(titles.get(place));
    }
    return titleWords[place];
  }

  /**
   * Returns the words of the text of an entry and of all that is in it, sorted, as numbers. Its
   * title, dates, properties and log are left out: two entries that have only these in common are
   * two.
   */
  int[] bodyWords(int place) {
    if (bodyWords[place] == null) {
      StringBuilder text = new StringBuilder();
      for (int i = place; i < ends[place]; i++) {
        if (i > place) {
          text.append(titles.get(i)).append('\n');
        }
        BodyText.of(source, entries.get(i).section())
            .lines()
            .forEach(line -> text.append(line).append('\n'));
      }
      bodyWords[place] = words(text.toString());
    }
    return bodyWords[place];
  }

  private static int[] words(String text) {
    int[] words =
        NOT_WORD
            .splitAsStream(text)
            .filter(word -> !word.isEmpty())
            .mapToInt(String::hashCode)
            .toArray();
    Arrays.sort(words);
    return words;
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "Side[entries=" + entries.size() + "]";
  }
}
