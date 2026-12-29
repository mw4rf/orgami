package orgami.cli.corpus;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.FileKeyword;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;
import orgami.orgcore.tree.Trees;

/**
 * What the documents of a corpus contain, as counts (DEC-017). A label is a word of Org's syntax or
 * of the settings; every other name goes to {@link HiddenNames}.
 */
final class Inventory {
  /** Deeper levels share a label. */
  private static final int DEEPEST_LEVEL = 9;

  private static final String LOGBOOK = "LOGBOOK";
  private static final String PROPERTIES = "PROPERTIES";
  private static final String ID = "ID";
  private static final String CATEGORY = "CATEGORY";

  /** Settings of a file that the parser has no constant for (plan/ORG-FORMAT.md §7). */
  private static final Set<String> OTHER_SETTINGS = Set.of("SETUPFILE");

  final Tally nodes = new Tally();
  final Tally levels = new Tally();
  final Tally keywords;
  final Tally headlines =
      new Tally().with("without keyword", "with a priority", "with tags", "commented out");
  final HiddenNames undeclaredWords = new HiddenNames();
  final Tally planning = new Tally().with("CLOSED", "DEADLINE", "SCHEDULED", "without timestamp");
  final Tally drawers = new Tally().with(LOGBOOK, PROPERTIES);
  final HiddenNames otherDrawers = new HiddenNames();
  final Tally properties = new Tally().with(ID, CATEGORY);
  final HiddenNames otherProperties = new HiddenNames();
  final Tally settings = new Tally();
  final HiddenNames otherKeywordLines = new HiddenNames();
  final Tally timestamps =
      new Tally()
          .with("active, date", "active, date and time", "active, time range")
          .with("inactive, date", "inactive, date and time", "inactive, time range")
          .with("active, date range", "inactive, date range", "diary expression");
  final Tally timestampParts =
      new Tally()
          .with("with a repeater", "with a warning or a delay", "without day name")
          .with("with other text", "not in the calendar");
  final Tally links = new Tally().with("bracket", "angle", "plain");
  long entries;

  Inventory(Keywords declared) {
    keywords = new Tally().with(declared.words().toArray(String[]::new));
  }

  void add(Document document) {
    SourceText source = document.source();
    Trees.walk(
        document,
        node -> {
          nodes.add(node.getClass().getSimpleName());
          addNode(source, node);
          return true;
        });
  }

  private void addNode(SourceText source, Node node) {
    switch (node) {
      case Entry entry -> {
        entries++;
        int level = entry.level();
        levels.add(level < DEEPEST_LEVEL ? "level " + level : "level 9 and more");
      }
      case HeadlineLine headline -> addHeadline(source, headline);
      case PlanningPair pair -> {
        planning.add(pair.keyword().name());
        if (pair.timestamp().isEmpty()) {
          planning.add("without timestamp");
        }
      }
      case Drawer drawer ->
          addName(source, drawer.name(), Set.of(LOGBOOK, PROPERTIES), drawers, otherDrawers);
      case NodeProperty property ->
          addName(source, property.name(source), Set.of(ID, CATEGORY), properties, otherProperties);
      case KeywordLine line -> addSetting(source, line);
      case TimestampNode stamp -> addTimestamp(stamp.value());
      case Paragraph paragraph -> addObjects(source, paragraph.span());
      case TableRow row -> row.cells().forEach(cell -> addObjects(source, cell));
      case Token(Span span, TokenKind kind) -> {
        if (kind == TokenKind.TITLE || kind == TokenKind.TERM) {
          addObjects(source, span);
        }
      }
      default -> {}
    }
  }

  private void addHeadline(SourceText source, HeadlineLine headline) {
    Optional<Span> keyword = headline.keyword();
    if (keyword.isPresent()) {
      keywords.add(source.text(keyword.get()));
    } else {
      headlines.add("without keyword");
      boolean titleIsFirst = !headline.priorityIsFirst() && !headline.commented();
      headline
          .title()
          .filter(_ -> titleIsFirst)
          .map(title -> firstWord(source.text(title)))
          .filter(Inventory::looksLikeKeyword)
          .ifPresent(undeclaredWords::add);
    }
    if (headline.priority().isPresent()) {
      headlines.add("with a priority");
    }
    if (headline.tags().isPresent()) {
      headlines.add("with tags");
    }
    if (headline.commented()) {
      headlines.add("commented out");
    }
  }

  private static String firstWord(String title) {
    int end = 0;
    while (end < title.length() && title.charAt(end) != ' ' && title.charAt(end) != '\t') {
      end++;
    }
    return title.substring(0, end);
  }

  /** Two characters or more, of which the letters are capitals, and the first one is a letter. */
  private static boolean looksLikeKeyword(String word) {
    return word.length() >= 2
        && Character.isUpperCase(word.codePointAt(0))
        && word.codePoints()
            .allMatch(
                c -> Character.isUpperCase(c) || Character.isDigit(c) || c == '-' || c == '_');
  }

  /** Counts a name under its own label only if it is one of Org's, whatever its letter case. */
  private static void addName(
      SourceText source, Optional<Span> span, Set<String> known, Tally tally, HiddenNames others) {
    String name = span.map(source::text).orElse("").toUpperCase(Locale.ROOT);
    if (known.contains(name)) {
      tally.add(name);
    } else {
      others.add(name);
    }
  }

  private void addSetting(SourceText source, KeywordLine line) {
    Optional<FileKeyword> keyword = line.fileKeyword(source);
    if (keyword.isPresent()) {
      settings.add(keyword.get().name());
    } else {
      addName(source, line.key(), OTHER_SETTINGS, settings, otherKeywordLines);
    }
  }

  private void addObjects(SourceText source, Span span) {
    List<InlineObject> objects = InlineParser.all(source, span);
    for (InlineObject object : objects) {
      switch (object) {
        case InlineTimestamp stamp -> addTimestamp(stamp.value());
        case Link link -> links.add(link.form().name().toLowerCase(Locale.ROOT));
        default -> {}
      }
    }
  }

  private void addTimestamp(OrgTimestamp value) {
    String kind = value.active() ? "active, " : "inactive, ";
    switch (value) {
      case DateStamp stamp -> {
        String form =
            stamp.end().isPresent()
                ? "time range"
                : stamp.start().isPresent() ? "date and time" : "date";
        timestamps.add(kind + form);
        addParts(stamp);
      }
      case DateRange range -> {
        timestamps.add(kind + "date range");
        addParts(range.start());
        addParts(range.end());
      }
      case DiarySexp _ -> timestamps.add("diary expression");
    }
  }

  private void addParts(DateStamp stamp) {
    if (stamp.repeater().isPresent()) {
      timestampParts.add("with a repeater");
    }
    if (stamp.delay().isPresent()) {
      timestampParts.add("with a warning or a delay");
    }
    if (stamp.dayName().isEmpty()) {
      timestampParts.add("without day name");
    }
    if (!stamp.rest().isEmpty()) {
      timestampParts.add("with other text");
    }
    if (stamp.date().toLocalDate().isEmpty()) {
      timestampParts.add("not in the calendar");
    }
  }
}
