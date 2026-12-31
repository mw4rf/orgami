package orgami.engine.operations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.CheckboxState;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.StructureDigest.Planning;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/**
 * The lines of a new entry at a level, as {@code org-capture} fills a template of level one and
 * then shifts it. Both the change and its preview come from here.
 *
 * <p>The structure is made from the arguments; the lines are then read, and refused if they give
 * another one.
 */
final class EntryLines {
  private static final int TAB = 8;
  private static final Pattern HEADLINE = Pattern.compile("\\*+ .*", Pattern.DOTALL);
  private static final Pattern LINE_BREAK = Pattern.compile("\r\n|\n");

  /** Lines that Emacs indents in another way than text, or not at all. */
  private static final Pattern UNUSUAL_INDENTATION =
      Pattern.compile(
          "(?im)^(?:\\[fn:|[ \t]*#\\+begin_(?:src|example)\\b.* -i\\b"
              + "|\\*+ .*\n[ \t]*(?:(?:scheduled|deadline|closed|clock):|:))");

  private static final Pattern LOGBOOK =
      Pattern.compile("(?i)[ \t]*:logbook:[ \t]*(?:\n.*)?", Pattern.DOTALL);

  private static final String COOKIE_DATA = "COOKIE_DATA";

  private static final BodyOutline NO_BODY =
      new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of());

  /** Stands above a body that is read alone, so that nothing in it is read as metadata. */
  private static final String GUARD = "* \ntext\n";

  private final NewEntry entry;
  private final int level;
  private final OrgFile file;
  private final Preferences preferences;
  private final SyntaxSettings syntax;

  private final List<String> lines = new ArrayList<>();
  private final List<EntryOutline> outlines = new ArrayList<>();
  private Optional<Refusal> refusal = Optional.empty();
  private String title = "";

  /**
   * @param level the number of stars
   */
  EntryLines(NewEntry entry, int level, OrgFile file, Preferences preferences) {
    this.entry = entry;
    this.level = level;
    this.file = file;
    this.preferences = preferences;
    this.syntax = file.settings().syntax();
    check();
    if (refusal.isEmpty()) {
      build();
    }
  }

  Optional<Refusal> refusal() {
    return refusal;
  }

  /** Returns the lines without their endings; the last one is not blank. */
  List<String> lines() {
    return lines;
  }

  /** Returns the structure of the entry and of those that its body has. */
  List<EntryOutline> outlines() {
    return outlines;
  }

  private void refuse(Refusal reason) {
    if (refusal.isEmpty()) {
      refusal = Optional.of(reason);
    }
  }

  private void check() {
    if (PropertyRules.hasLineBreak(entry.title())) {
      refuse(Refusal.TITLE_OF_SEVERAL_LINES);
    }
    if (entry.keyword().filter(word -> !file.settings().keywords().contains(word)).isPresent()) {
      refuse(Refusal.UNKNOWN_STATE);
    }
    if (LINE_BREAK.matcher(entry.body()).replaceAll("").indexOf('\r') >= 0) {
      refuse(Refusal.CARRIAGE_RETURN);
    }
    if ((entry.scheduled().isPresent() || entry.deadline().isPresent())
        && !new Stamps(preferences.format()).canWriteDayNames()) {
      refuse(Refusal.DAY_NAMES_MISSING);
    }
    Stream.of(entry.scheduled(), entry.deadline())
        .flatMap(date -> date.flatMap(planned -> planned.when().defect()).stream())
        .forEach(this::refuse);
    FileOutline outline = FileOutline.of(file);
    Set<String> ids = new HashSet<>(Identifiers.in(file));
    for (Property property : entry.properties()) {
      PropertyRules.refusal(property.key()).ifPresent(this::refuse);
      String value = PropertyDrawer.trimmed(property.value());
      if (PropertyRules.hasLineBreak(value)) {
        refuse(Refusal.PROPERTY_VALUE_OF_SEVERAL_LINES);
      } else if (PropertyDrawer.isSameKey(property.key(), Identifiers.KEY)) {
        if (!Identifiers.isValid(value)) {
          refuse(Refusal.INVALID_ID);
        } else if (!ids.add(value)) {
          refuse(Refusal.ID_ALREADY_USED);
        }
      } else if (!value.isEmpty()
          && !PropertyRules.extendsValue(property.key())
          && PropertyDefinition.of(outline, property.key()).parse(value).isEmpty()) {
        refuse(Refusal.INVALID_PROPERTY_VALUE);
      }
    }
  }

  private void build() {
    int shift = level - 1;
    FormatPreferences format = preferences.format();
    // Nothing is indented at the top level (oracle capture-adapt-indentation-top-level).
    int column = format.adaptIndentation() && shift > 0 ? level + 1 : 0;

    Headline line = shifted(headline(headlineText()), shift);
    title = line.title();
    lines.add(line.text());

    List<Planning> planning = planning(format);
    if (!planning.isEmpty()) {
      List<String> items =
          planning.stream().map(item -> item.keyword() + ": " + item.timestamp()).toList();
      boolean byCommand =
          Stream.of(entry.scheduled(), entry.deadline())
              .flatMap(Optional::stream)
              .anyMatch(NewEntry.PlannedDate::byCommand);
      lines.add(
          indented(
              String.join(" ", items),
              byCommand && format.adaptIndentation() ? level + 1 : column));
    }
    List<Property> properties =
        entry.properties().stream()
            .map(property -> new Property(property.key(), PropertyDrawer.trimmed(property.value())))
            .toList();
    drawer(properties, column, format);

    List<String> body = body();
    if (column > 0 && isIndentedOtherwise(body)) {
      refuse(Refusal.UNUSUAL_INDENTATION);
    }
    for (String text : body) {
      if (HEADLINE.matcher(text).matches()) {
        lines.add(shifted(headline(text), shift).text());
      } else {
        lines.add(column > 0 ? indentedBy(text, shift) : text);
      }
    }
    if (refusal.isPresent()) {
      return;
    }

    DocumentOutline alone =
        DocumentOutline.of(
            parse(GUARD + joined(lines.subList(lines.size() - body.size(), lines.size()))));
    BodyOutline own = alone.entries().getFirst().body();
    fillCookies(properties);
    outlines.add(
        new EntryOutline(
            level,
            entry.keyword(),
            entry.priority().map(value -> "[#" + value + "]"),
            false,
            title,
            entry.tags(),
            planning,
            own.withProperties(properties)));
    outlines.addAll(alone.entries().subList(1, alone.entries().size()));

    List<EntryOutline> read = DocumentOutline.of(parse(joined(lines))).entries();
    if (read.isEmpty() || !headlineOf(read.getFirst()).equals(headlineOf(outlines.getFirst()))) {
      refuse(Refusal.HEADLINE_READ_DIFFERENTLY);
    } else if (!read.equals(outlines)) {
      refuse(Refusal.BODY_READ_DIFFERENTLY);
    }
  }

  /** The headline as the template has it, at the first level. */
  private String headlineText() {
    String tags = entry.tags().isEmpty() ? "" : " :" + String.join(":", entry.tags()) + ":";
    return untabified(
        "* "
            + entry.keyword().map(word -> word + " ").orElse("")
            + entry.priority().map(value -> "[#" + value + "] ").orElse("")
            + PropertyDrawer.trimmed(entry.title())
            + tags);
  }

  private Headline headline(String text) {
    Document document = parse(text);
    return Headline.of(document.source(), document.allEntries().getFirst(), syntax);
  }

  /** Adds stars; that aligns the tags, which else stay (oracle {@code capture-top-level-tags}). */
  private Headline shifted(Headline line, int shift) {
    return shift == 0
        ? line
        : line.changed(0, 0, "*".repeat(shift)).aligned(preferences.tags().column());
  }

  /** The deadline comes first (oracle {@code capture-full}). */
  private List<Planning> planning(FormatPreferences format) {
    Stamps stamps = new Stamps(format);
    List<Planning> items = new ArrayList<>();
    entry.deadline().ifPresent(date -> items.add(item(PlanningKeyword.DEADLINE, date, stamps)));
    entry.scheduled().ifPresent(date -> items.add(item(PlanningKeyword.SCHEDULED, date, stamps)));
    return items;
  }

  private static Planning item(PlanningKeyword keyword, NewEntry.PlannedDate date, Stamps stamps) {
    return new Planning(
        keyword,
        true,
        stamps
            .stamp(
                true,
                date.when().date().toLocalDate().orElseThrow(),
                date.when().start(),
                date.when().end(),
                date.repeater(),
                date.delay())
            .format());
  }

  private void drawer(List<Property> properties, int column, FormatPreferences format) {
    Optional<List<String>> drawer = PropertyDrawer.newLines(properties, column, format);
    if (drawer.isEmpty()) {
      refuse(Refusal.PROPERTY_READ_DIFFERENTLY);
      return;
    }
    List<String> texts = new ArrayList<>(drawer.get());
    for (int i = 0; i < properties.size(); i++) {
      Property property = properties.get(i);
      if (property.value().isEmpty() && column == 0) {
        // Emacs leaves the blanks of the format there (oracle capture-property-long-key).
        String filled =
            PropertyDrawer.newLines(List.of(new Property(property.key(), "x")), column, format)
                .map(lines -> lines.get(1))
                .orElse("");
        if (filled.endsWith("x")) {
          texts.set(i + 1, filled.substring(0, filled.length() - 1));
        }
      }
    }
    lines.addAll(texts);
  }

  /** The lines of the body without the blank ones at its end, and with spaces for tabs. */
  private List<String> body() {
    List<String> texts = new ArrayList<>(List.of(LINE_BREAK.split(entry.body(), -1)));
    while (!texts.isEmpty() && PropertyDrawer.trimmed(texts.getLast()).isEmpty()) {
      texts.removeLast();
    }
    texts.replaceAll(EntryLines::untabified);
    return texts;
  }

  /** {@code untabify}: spaces up to the next multiple of eight columns. */
  private static String untabified(String line) {
    String text = line;
    for (int tab = text.indexOf('\t'); tab >= 0; tab = text.indexOf('\t')) {
      int column = DisplayWidth.column(text.substring(0, tab));
      text = text.substring(0, tab) + " ".repeat(TAB - column % TAB) + text.substring(tab + 1);
    }
    return text;
  }

  private static String indented(String text, int column) {
    return "\t".repeat(column / TAB) + " ".repeat(column % TAB) + text;
  }

  /** {@code indent-line-to}, one column more for each level; blank lines stay. */
  private static String indentedBy(String line, int shift) {
    int start = 0;
    while (start < line.length() && line.charAt(start) == ' ') {
      start++;
    }
    if (start == line.length()) {
      return line;
    }
    String blanks = line.substring(0, start);
    int column = start;
    for (int i = 0; i < shift; i++) {
      column++;
      blanks = column % TAB == 0 ? blanks.replaceAll(" +$", "") + "\t" : blanks + " ";
    }
    return blanks + line.substring(start);
  }

  private static boolean isIndentedOtherwise(List<String> body) {
    String text = String.join("\n", body);
    return UNUSUAL_INDENTATION.matcher(text).find()
        || !body.isEmpty() && LOGBOOK.matcher(text).matches();
  }

  /**
   * Fills the cookies of the title and of the text with the checkboxes of the text, as {@code
   * org-update-checkbox-count} does when an entry is stored (oracle {@code capture-title-cookie*},
   * {@code capture-body-cookie}).
   */
  private void fillCookies(List<Property> properties) {
    String data =
        properties.stream()
            .filter(property -> PropertyDrawer.isSameKey(property.key(), COOKIE_DATA))
            .map(property -> property.value().toLowerCase(Locale.ROOT))
            .findFirst()
            .orElse("");
    if (data.matches("(?s).*\\btodo\\b.*")) {
      return;
    }
    Document document = parse(joined(lines));
    if (document.allEntries().isEmpty()) {
      return;
    }
    Entry own = document.allEntries().getFirst();
    SourceText source = document.source();
    Statistics.Count count =
        checkboxes(own, source, Statistics.countsEveryBox(Optional.of(data), preferences));

    List<StatisticsCookie> cookies =
        own.section().map(part -> cookies(part, source)).orElse(List.of());
    for (StatisticsCookie cookie : cookies.reversed()) {
      if (!isInPlainParagraph(document, cookie.span().start())) {
        refuse(Refusal.COOKIES_IN_BODY);
        return;
      }
      int line = source.positionAt(cookie.span().start()).line();
      int start = source.lineStart(line);
      String text = lines.get(line);
      lines.set(
          line,
          text.substring(0, cookie.span().start() - start)
              + count.fill(cookie)
              + text.substring(cookie.span().end() - start));
    }
    Headline line = headline(lines.getFirst());
    if (line.hasCookies()) {
      Headline filled = line.withCookies(count::fill).aligned(preferences.tags().column());
      lines.set(0, filled.text());
      title = filled.title();
    }
  }

  private static Statistics.Count checkboxes(Entry entry, SourceText source, boolean nested) {
    if (entry.section().isEmpty()) {
      return new Statistics.Count(0, 0);
    }
    List<PlainList> lists = Trees.all(entry.section().get(), PlainList.class);
    List<CheckboxState> states =
        lists.stream()
            .filter(list ->
                nested
                    || lists.stream()
                        .noneMatch(other -> other != list && other.span().contains(list.span())))
            .flatMap(list -> list.items().stream())
            .flatMap(item -> item.checkboxState(source).stream())
            .toList();
    return new Statistics.Count(
        (int) states.stream().filter(state -> state == CheckboxState.CHECKED).count(),
        states.size());
  }

  private static List<StatisticsCookie> cookies(Container part, SourceText source) {
    return Stream.of(
            Trees.all(part, Paragraph.class).stream().map(Paragraph::span),
            Trees.all(part, ListItem.class).stream().flatMap(item -> item.term().stream()),
            Trees.all(part, TableRow.class).stream().flatMap(row -> row.cells().stream()))
        .flatMap(spans -> spans)
        .flatMap(text -> InlineParser.all(source, text).stream())
        .filter(StatisticsCookie.class::isInstance)
        .map(StatisticsCookie.class::cast)
        .sorted(Comparator.comparingInt(cookie -> cookie.span().start()))
        .toList();
  }

  /** Whether an offset is in a paragraph that no list, drawer or block contains. */
  private static boolean isInPlainParagraph(Document document, int offset) {
    return Trees.path(document, offset).stream()
        .allMatch(node ->
            node instanceof Document
                || node instanceof Entry
                || node instanceof Section
                || node instanceof Paragraph);
  }

  private static EntryOutline headlineOf(EntryOutline outline) {
    return outline.withPlanning(List.of()).withBody(NO_BODY);
  }

  private Document parse(String text) {
    return OrgParser.parse(SourceText.of(text), syntax);
  }

  private static String joined(List<String> lines) {
    return lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "EntryLines[lines=" + lines.size() + "]";
  }
}
