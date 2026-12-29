package orgami.engine.operations;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.regex.Pattern;
import orgami.engine.operations.Checklists.Item;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeVisitor;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.Trees;

/**
 * Counts checkboxes for the statistics cookies of a {@link Part}, as {@code
 * org-update-checkbox-count} does (plan/FIDELITY.md, F17, F18).
 *
 * <p>A cookie counts the boxes of what directly contains it: a list item, a drawer, a block, else
 * the whole part (oracle {@code checkbox-cookie-in-containers}). In an item those are the boxes of
 * its children; elsewhere those of the items that are in no other item. {@code recursive} counts
 * every level.
 */
final class CheckboxCookies {
  private static final String CAPTION = "CAPTION";
  private static final String DYNAMIC_BLOCK = "BEGIN";

  /**
   * Objects of Org that the parser here does not know, around a cookie: Emacs then does not see it
   * or, in some, does.
   */
  private static final Pattern UNKNOWN_BEFORE =
      Pattern.compile(
          "\\$|\\\\[(\\[]|\\\\begin\\{|\\\\[a-zA-Z]+\\*?[\\[{]|@@|(?:src|call)_|\\[cite",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern UNKNOWN_AFTER = Pattern.compile("\\$|\\\\[)\\]]|[})]|@@|\\]");

  private final Checklists lists;
  private final Part part;
  private final SourceText source;
  private final boolean recursive;

  /** The items with a box, in text order: no box comes or goes while they are counted. */
  private final List<Item> withBox;

  /** What was counted in the contents of a drawer, a block or the part, for all their cookies. */
  private final Map<Span, Statistics.Count> counts = new HashMap<>();

  /**
   * @param recursive whether what is below what directly counts also does
   */
  CheckboxCookies(Checklists lists, boolean recursive) {
    this.lists = lists;
    this.part = lists.part();
    this.source = part.source();
    this.recursive = recursive;
    this.withBox = lists.items().stream().filter(item -> item.state() != Checklists.NONE).toList();
  }

  /** Returns whether a text has the shape of a cookie somewhere; without one nothing is counted. */
  static boolean mayHaveSome(Part part) {
    return !StatisticsCookie.findAll(part.source(), part.span()).isEmpty();
  }

  /**
   * Fills every cookie of the part, that is those of the headline too. The tags are aligned even if
   * no cookie of the line changes (oracle {@code checkbox-cookie-same-value-realigns}).
   *
   * @param edits receives the changes of the text; those of the headline go to the plan
   */
  void fill(PlanBuilder plan, PartEdits edits, Situation situation) {
    fillText(plan, edits);
    if (part.entry().isPresent()) {
      int entry = part.entry().getAsInt();
      Headline old =
          Headline.of(
              source,
              part.document().allEntries().get(entry),
              situation.file().settings().syntax());
      Headline line = filled(plan, old, situation);
      if (!line.text().equals(old.text())) {
        plan.outline(entry, outline -> outline.withTitle(line.title()));
        plan.headline(entry, line);
      }
    }
  }

  /** Returns the headline with its cookies filled. */
  Headline filled(PlanBuilder plan, Headline line, Situation situation) {
    if (!line.hasCookies()) {
      return line;
    }
    refuseUnusualLists(plan);
    if (isUnclear(line)) {
      plan.refuse(Refusal.COOKIES_IN_BODY, part.span().start());
    }
    return line.withCookies(count(part.span(), Optional.empty())::fill)
        .aligned(situation.preferences().tags().column());
  }

  private void refuseUnusualLists(PlanBuilder plan) {
    if (lists.isUnusual()) {
      plan.refuse(Refusal.UNUSUAL_LIST, part.span().start());
    }
  }

  /** A cookie of the text and what directly contains it. */
  private record Place(StatisticsCookie cookie, Optional<Container> container) {}

  /** Fills the cookies of the text, or refuses if no case shows what Emacs does with one. */
  void fillText(PlanBuilder plan, PartEdits edits) {
    Finder finder = new Finder();
    part.section().ifPresent(section -> Trees.walk(section, finder));
    finder.unclear.ifPresent(place -> plan.refuse(Refusal.COOKIES_IN_BODY, place.start()));
    if (!finder.found.isEmpty()) {
      refuseUnusualLists(plan);
    }
    for (Place place : finder.found) {
      Span region = place.container().map(CheckboxCookies::contents).orElse(part.span());
      Span cookie = place.cookie().span();
      String filled = count(region, place.container()).fill(place.cookie());
      if (!filled.equals(source.text(cookie)) && plan.isLoneDelimiter(part, cookie.start())) {
        plan.refuse(Refusal.COOKIES_IN_BODY, cookie.start());
      }
      edits.replace(cookie, filled);
    }
  }

  private final class Finder implements NodeVisitor {
    private final Deque<Container> containers = new ArrayDeque<>();
    private final List<Place> found = new ArrayList<>();
    private Optional<Span> unclear = Optional.empty();
    private boolean dynamicBlock;

    @Override
    public boolean enter(Node node) {
      switch (node) {
        case ListItem item -> {
          containers.push(item);
          item.term().ifPresent(this::read);
        }
        case Drawer drawer -> containers.push(drawer);
        case Block block -> containers.push(block);
        case Paragraph paragraph -> read(paragraph.span());
        case KeywordLine line -> {
          String key = line.key().map(source::text).orElse("");
          dynamicBlock |= key.equalsIgnoreCase(DYNAMIC_BLOCK);
          if (key.regionMatches(true, 0, CAPTION, 0, CAPTION.length())
              && !StatisticsCookie.findAll(source, line.span()).isEmpty()) {
            refuse(line.span());
          }
        }
        default -> {}
      }
      return true;
    }

    /** A cell of a table has no cookies (oracle {@code checkbox-cookie-in-table}). */
    private void read(Span text) {
      for (StatisticsCookie cookie : cookies(source, text)) {
        found.add(new Place(cookie, Optional.ofNullable(containers.peek())));
        if (dynamicBlock || isUnclear(source.text(text), cookie, text)) {
          refuse(cookie.span());
        }
      }
    }

    private void refuse(Span place) {
      if (unclear.isEmpty()) {
        unclear = Optional.of(place);
      }
    }

    @Override
    public void leave(Container container) {
      if (container == containers.peek()) {
        containers.pop();
      }
    }
  }

  /** Returns whether a cookie of a title may be in an object that the parser here does not know. */
  private static boolean isUnclear(Headline line) {
    SourceText title = SourceText.of(line.title());
    Span all = new Span(0, title.length());
    return cookies(title, all).stream().anyMatch(cookie -> isUnclear(title.text(), cookie, all));
  }

  private static List<StatisticsCookie> cookies(SourceText source, Span text) {
    List<InlineObject> objects = InlineParser.all(source, text);
    return objects.stream()
        .filter(StatisticsCookie.class::isInstance)
        .map(StatisticsCookie.class::cast)
        .toList();
  }

  private static boolean isUnclear(String text, StatisticsCookie cookie, Span place) {
    return UNKNOWN_BEFORE.matcher(text.substring(0, cookie.span().start() - place.start())).find()
        && UNKNOWN_AFTER.matcher(text.substring(cookie.span().end() - place.start())).find();
  }

  private static Span contents(Container container) {
    return switch (container) {
      case ListItem item -> item.contents();
      case Drawer drawer -> drawer.contents();
      case Block block -> block.contents();
      default -> container.span();
    };
  }

  /**
   * Counts as Org does: it looks for a box, counts the structure of that item, and goes on after
   * the outermost list around it. So of a list in a block of an item, and the list around it, only
   * the one with the first box counts (oracle {@code checkbox-cookie-of-item-with-block}, {@code
   * checkbox-cookie-of-item-before-block}).
   */
  private Statistics.Count count(Span region, Optional<Container> container) {
    return container.orElse(null) instanceof ListItem node
        ? count(region, structure -> under(node, structure))
        : counts.computeIfAbsent(
            region, all -> count(all, recursive ? lists::structure : lists::top));
  }

  /**
   * @param counted the items of a structure that count
   */
  private Statistics.Count count(Span region, IntFunction<List<Item>> counted) {
    int done = 0;
    int all = 0;
    int from = region.start();
    for (Item found = firstWithBox(from);
        found != null && found.node().span().start() < region.end();
        found = firstWithBox(from)) {
      for (Item item : counted.apply(found.structure())) {
        all += item.state() == Checklists.NONE ? 0 : 1;
        done += item.state() == Checklists.CHECKED ? 1 : 0;
      }
      from = Math.max(found.node().span().start() + 1, lists.outermostEnd(found));
    }
    return new Statistics.Count(done, all);
  }

  /** Returns the first item with a box that starts at an offset or after it, or null. */
  private Item firstWithBox(int offset) {
    int at = firstFrom(withBox, offset);
    return at < withBox.size() ? withBox.get(at) : null;
  }

  /**
   * Returns the place of the first item that starts at an offset or after it: they are in order.
   */
  private static int firstFrom(List<Item> items, int offset) {
    int low = 0;
    int high = items.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (items.get(middle).node().span().start() < offset) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low;
  }

  /** Returns the items of a structure that count for one of its items. */
  private List<Item> under(ListItem node, int structure) {
    Item item = lists.item(node);
    if (item.structure() != structure) {
      return List.of();
    }
    if (!recursive) {
      return lists.children(item);
    }
    List<Item> items = lists.structure(structure);
    Span span = node.span();
    return items.subList(firstFrom(items, span.start() + 1), firstFrom(items, span.end()));
  }
}
