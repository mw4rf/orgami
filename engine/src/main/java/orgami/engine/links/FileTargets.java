package orgami.engine.links;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.notes.Notes;
import orgami.engine.settings.Settings;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Target;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Trees;
import orgami.orgcore.tree.ZerothSection;

/**
 * What a link can lead to in one file, by the text that a link has for it. Immutable, and a pure
 * function of the file.
 *
 * <p>Letter case never matters inside a file. In a title, a target and a name, only the words
 * matter, not the blanks between them (oracle {@code links/fuzzy}, {@code links/headings}).
 */
final class FileTargets {
  /**
   * Something that a link can lead to.
   *
   * @param entry the entry, or the one that holds the place
   */
  record Spot(Optional<EntryInfo> entry, Span span) {
    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Spot[span=" + span + "]";
    }
  }

  private static final Pattern BLANKS = Pattern.compile("[ \\f\\t\\n\\r\\x0B]+");
  private static final Pattern COOKIE = Pattern.compile("\\[[0-9]*(?:%|/[0-9]*)\\]");
  private static final String CUSTOM_ID = "CUSTOM_ID";
  private static final String NAME = "name";
  private static final String CAPTION = "caption";
  private static final String EXTENSION = ".org";

  /** The keywords that say something of the element below them, in lower case. */
  private static final List<String> AFFILIATED =
      List.of(
          CAPTION, "data", "header", "headers", "label", NAME, "plot", "resname", "result",
          "results", "source", "srcname", "tblname");

  /** The other names of {@link #NAME}: the last line of all counts, but only it is looked for. */
  private static final List<String> NAMING =
      List.of("data", "label", NAME, "resname", "source", "srcname", "tblname");

  private final SourceText source;
  private final Map<String, List<Spot>> customIds = new HashMap<>();
  private final Map<String, List<Spot>> titles = new HashMap<>();
  private final Map<String, List<Spot>> targets = new HashMap<>();
  private final Map<String, List<Spot>> names = new HashMap<>();

  /** What a link of another file can call this one, if it is a note. */
  private final Set<String> noteNames;

  private FileTargets(FileOutline outline) {
    this.source = outline.file().document().source();
    this.noteNames = noteNames(outline);
    Optional<ZerothSection> zeroth = outline.file().document().zerothSection();
    zeroth
        .flatMap(ZerothSection::propertyDrawer)
        .ifPresent(drawer -> readProperties(drawer, Optional.empty(), new Span(0, 0)));
    zeroth.ifPresent(section -> readBody(section, Optional.empty()));
    for (EntryInfo entry : outline.entries()) {
      Optional<EntryInfo> holder = Optional.of(entry);
      Span span = entry.entry().span();
      add(titles, wordsKey(title(entry)), new Spot(holder, span));
      entry.entry().headline().title().ifPresent(title -> readObjects(title, holder));
      entry.entry().propertyDrawer().ifPresent(drawer -> readProperties(drawer, holder, span));
      entry.entry().section().ifPresent(section -> readBody(section, holder));
    }
    for (var table : List.of(customIds, titles, targets, names)) {
      table.replaceAll((_, spots) ->
          spots.stream().sorted(Comparator.comparingInt(spot -> spot.span().start())).toList());
    }
  }

  static FileTargets of(FileOutline outline) {
    return new FileTargets(outline);
  }

  /**
   * Returns the title of a file and its name without {@code .org}, as {@link #nameKey} has them.
   */
  private static Set<String> noteNames(FileOutline outline) {
    String file = outline.file().path().getFileName().toString();
    return Stream.of(
            Notes.title(outline),
            file.endsWith(EXTENSION) ? file.substring(0, file.length() - EXTENSION.length()) : file)
        .map(FileTargets::nameKey)
        .filter(key -> !key.isEmpty())
        .collect(Collectors.toUnmodifiableSet());
  }

  Set<String> noteNames() {
    return noteNames;
  }

  /**
   * Returns what is compared of the name of a note: its words, in one letter case. Accents have one
   * form, as the names of files have another one on some systems.
   */
  static String nameKey(String text) {
    String composed = Normalizer.normalize(wordsKey(text), Normalizer.Form.NFC);
    // Another letter case may have its accents composed otherwise.
    return Normalizer.normalize(OrgCharacters.foldCase(composed), Normalizer.Form.NFC);
  }

  /** Returns the first entry, or the file, with a custom identifier; blanks in it matter. */
  Optional<Spot> customId(String id, Span scope) {
    return first(customIds, OrgCharacters.foldCase(id), scope);
  }

  Optional<Spot> title(String text, Span scope) {
    return first(titles, wordsKey(text), scope);
  }

  Optional<Spot> target(String text, Span scope) {
    return first(targets, wordsKey(text), scope);
  }

  Optional<Spot> name(String text, Span scope) {
    return first(names, wordsKey(text), scope);
  }

  /** The first one in the text wins. */
  private static Optional<Spot> first(Map<String, List<Spot>> table, String key, Span scope) {
    return table.getOrDefault(key, List.of()).stream()
        .filter(spot -> spot.span().start() >= scope.start() && spot.span().end() <= scope.end())
        .findFirst();
  }

  /**
   * Returns the title that a link must have: without keyword, {@code COMMENT}, tags and statistics
   * cookies. A priority that is not directly after the keyword is part of it.
   */
  static String title(EntryInfo entry) {
    SourceText source = entry.file().document().source();
    String title = entry.entry().headline().title().map(source::text).orElse("");
    return withoutCookies(title);
  }

  static String withoutCookies(String title) {
    return COOKIE.matcher(title).replaceAll(" ");
  }

  /**
   * Every line {@code :CUSTOM_ID:} counts, and by itself: the search of Org does not join the
   * values that {@code :CUSTOM_ID+:} adds, nor prefer the last line (oracle {@code
   * links/custom-ids}).
   */
  private void readProperties(PropertyDrawer drawer, Optional<EntryInfo> entry, Span span) {
    drawer.properties().stream()
        .filter(property -> !property.extendsValue(source) && property.value().isPresent())
        .forEach(property -> {
          String name = Settings.propertyKey(source.text(property.name(source).orElseThrow()));
          String value = source.text(property.value().orElseThrow());
          if (name.equals(CUSTOM_ID)) {
            add(customIds, OrgCharacters.foldCase(value), new Spot(entry, span));
          }
        });
  }

  private void readBody(Node body, Optional<EntryInfo> holder) {
    if (has(body.span(), "<<")) {
      ObjectTexts.of(body).forEach(text -> readObjects(text, holder));
    }
    if (has(body.span(), "#+")) {
      Trees.walk(
          body,
          node -> {
            if (node instanceof Container container && !(node instanceof KeywordLine)) {
              readKeywords(container, holder);
            }
            return true;
          });
    }
  }

  private boolean has(Span span, String mark) {
    return source.text().indexOf(mark, span.start(), span.end()) >= 0;
  }

  private void readObjects(Span text, Optional<EntryInfo> holder) {
    if (has(text, "<<")) {
      InlineParser.all(source, text).stream()
          .filter(Target.class::isInstance)
          .map(Target.class::cast)
          .filter(target -> !target.radio())
          .forEach(target ->
              add(targets, wordsKey(source.text(target.name())), new Spot(holder, target.span())));
    }
  }

  /** Reads the runs of keyword lines that say something of the element directly below them. */
  private void readKeywords(Container container, Optional<EntryInfo> holder) {
    List<KeywordLine> run = new ArrayList<>();
    for (Node node : container.children()) {
      if (node instanceof KeywordLine line && AFFILIATED.contains(key(line))) {
        run.add(line);
        continue;
      }
      // Org forgets the lines above a blank line, a comment or a clock.
      if (node instanceof Element
          && !(node instanceof BlankLines || node instanceof Comment || node instanceof Clock)) {
        run.stream()
            .filter(line -> NAMING.contains(key(line)))
            .reduce((_, last) -> last)
            .filter(this::isName)
            .ifPresent(line ->
                add(
                    names,
                    wordsKey(line.value().map(source::text).orElseThrow()),
                    new Spot(holder, line.span())));
        run.stream()
            .filter(line -> key(line).equals(CAPTION))
            .forEach(line -> line.value().ifPresent(value -> readObjects(value, holder)));
      }
      run.clear();
    }
  }

  /** The search wants {@code #+NAME:}, no other keyword, then spaces and no tab. */
  private boolean isName(KeywordLine line) {
    if (!key(line).equals(NAME) || line.value().isEmpty()) {
      return false;
    }
    int colon = line.key().orElseThrow().end();
    int value = line.value().get().start();
    return value > colon + 1
        && source.text().substring(colon + 1, value).chars().allMatch(c -> c == ' ');
  }

  private String key(KeywordLine line) {
    return line.key().map(source::text).map(OrgCharacters::foldCase).orElse("");
  }

  /** Returns the words of a text, one blank between them, in one letter case. */
  private static String wordsKey(String text) {
    return OrgCharacters.foldCase(words(text));
  }

  /** Returns the words of a text, one blank between them. */
  static String words(String text) {
    String words = BLANKS.matcher(text).replaceAll(" ");
    int start = words.startsWith(" ") ? 1 : 0;
    int end = words.endsWith(" ") ? Math.max(start, words.length() - 1) : words.length();
    return words.substring(start, end);
  }

  private static void add(Map<String, List<Spot>> table, String key, Spot spot) {
    table.computeIfAbsent(key, _ -> new ArrayList<>(1)).add(spot);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FileTargets[titles=" + titles.size() + ", targets=" + targets.size() + "]";
  }
}
