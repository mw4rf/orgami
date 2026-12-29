package orgami.engine.operations;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeVisitor;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.Trees;

/**
 * The list items of a {@link Part} and their checkboxes, whose states can be changed before the
 * text is. Used by one thread.
 *
 * <p>Org works on a <em>structure</em>: a list with those nested in its items, but without those of
 * a block or a drawer inside an item, which are structures of their own (oracle {@code
 * checkbox-in-item-block}).
 */
final class Checklists {
  /** The state of an item without checkbox. */
  static final char NONE = 0;

  static final char EMPTY = ' ';
  static final char CHECKED = 'X';
  static final char PARTIAL = '-';

  private static final String STATES = " X-x";

  /** An item. Items are numbered from 0 in text order. */
  static final class Item {
    private final ListItem node;
    private final int index;
    private final int line;
    private final int column;
    private final int parent;
    private final int structure;
    private final PlainList list;
    private final PlainList outermost;
    private final int counterEnd;
    private final Optional<Span> box;
    private final char before;
    private final List<Item> children = new ArrayList<>();
    private char state;

    private Item(
        SourceText source,
        ListItem node,
        int index,
        int parent,
        int structure,
        PlainList list,
        PlainList outermost) {
      this.node = node;
      this.index = index;
      this.parent = parent;
      this.structure = structure;
      this.list = list;
      this.outermost = outermost;
      int start = node.span().start();
      this.line = source.positionAt(start).line();
      this.column = DisplayWidth.column(source.text().substring(start, node.bullet().start()));
      this.counterEnd = node.counter().map(Span::end).orElse(node.bullet().end());
      this.box = box(source, line, counterEnd);
      this.before = box.map(span -> source.charAt(span.start() + 1)).orElse(NONE);
      this.state = before;
    }

    /**
     * Finds the checkbox. The parser does not report one with a small {@code x}, in which Org sees
     * a box that is not checked (oracle {@code checkbox-lower-case-x}).
     */
    private static Optional<Span> box(SourceText source, int line, int after) {
      int end = source.lineContentEnd(line);
      int at = blanksEnd(source, after, end);
      boolean found =
          at + 3 <= end
              && source.charAt(at) == '['
              && STATES.indexOf(source.charAt(at + 1)) >= 0
              && source.charAt(at + 2) == ']'
              && (at + 3 == end || OrgCharacters.isBlank(source.charAt(at + 3)));
      return found ? Optional.of(new Span(at, at + 3)) : Optional.empty();
    }

    int line() {
      return line;
    }

    int column() {
      return column;
    }

    ListItem node() {
      return node;
    }

    /** Returns the list that directly contains the item. */
    PlainList list() {
      return list;
    }

    int structure() {
      return structure;
    }

    char state() {
      return state;
    }

    void setState(char state) {
      this.state = state;
    }
  }

  private final Part part;
  private final List<Item> items = new ArrayList<>();
  private final Map<ListItem, Item> byNode = new IdentityHashMap<>();
  private final List<List<Item>> structures = new ArrayList<>();
  private boolean listsTouch;

  private Checklists(Part part) {
    this.part = part;
  }

  static Checklists of(Part part) {
    Checklists lists = new Checklists(part);
    part.section().ifPresent(section -> Trees.walk(section, lists.new Reader()));
    return lists;
  }

  private final class Reader implements NodeVisitor {
    private final Deque<Container> open = new ArrayDeque<>();
    private final Deque<PlainList> lists = new ArrayDeque<>();
    private final Deque<Integer> numbers = new ArrayDeque<>();

    @Override
    public boolean enter(Node node) {
      if (node instanceof PlainList list) {
        if (open.peek() instanceof ListItem above) {
          numbers.push(byNode.get(above).structure);
        } else {
          numbers.push(structures.size());
          structures.add(new ArrayList<>());
        }
        lists.push(list);
      } else if (node instanceof ListItem item) {
        add(item);
      }
      if (node instanceof Container container) {
        open.push(container);
      }
      return true;
    }

    private void add(ListItem node) {
      // The list is on top; an item under it is the parent, unless a block is between them.
      Container list = open.pop();
      Item parent = open.peek() instanceof ListItem above ? byNode.get(above) : null;
      open.push(list);
      int structure = numbers.peek();
      Item item =
          new Item(
              part.source(),
              node,
              items.size(),
              parent == null ? -1 : parent.index,
              structure,
              lists.peek(),
              lists.peekLast());
      items.add(item);
      byNode.put(node, item);
      if (parent != null) {
        parent.children.add(item);
      }
      structures.get(structure).add(item);
    }

    @Override
    public void leave(Container container) {
      open.pop();
      if (container instanceof PlainList) {
        lists.pop();
        numbers.pop();
      }
      List<? extends Node> children = container.children();
      for (int i = 0; i + 1 < children.size(); i++) {
        if (children.get(i) instanceof PlainList) {
          int next = isOneBlankLine(children.get(i + 1)) ? i + 2 : i + 1;
          listsTouch |= next < children.size() && children.get(next) instanceof PlainList;
        }
      }
    }
  }

  private boolean isOneBlankLine(Node node) {
    return node instanceof BlankLines(Span span)
        && part.source().text(span).indexOf('\n') == span.length() - 1;
  }

  Part part() {
    return part;
  }

  List<Item> items() {
    return items;
  }

  Optional<Item> itemAt(int line) {
    return items.stream().filter(item -> item.line == line).findFirst();
  }

  Item item(ListItem node) {
    return byNode.get(node);
  }

  List<Item> structure(Item item) {
    return structures.get(item.structure);
  }

  List<Item> structure(int structure) {
    return structures.get(structure);
  }

  /** Returns the items directly under one, in one or several lists of the same structure. */
  List<Item> children(Item item) {
    return item.children;
  }

  /** Returns the items of a structure that are in no other item of it. */
  List<Item> top(int structure) {
    return structures.get(structure).stream().filter(item -> item.parent < 0).toList();
  }

  /** Returns the offset after the last item of the structure of an item. */
  int structureEnd(Item item) {
    return structure(item).stream().mapToInt(one -> one.node.span().end()).max().orElseThrow();
  }

  /** Returns the offset after the outermost list that an item is in, through blocks too. */
  int outermostEnd(Item item) {
    return item.outermost.span().end();
  }

  /**
   * Returns whether Org finds other parents for some items than their lists say, because of an
   * unusual indentation: an item to the left of the first one of its list.
   */
  boolean isUnusual() {
    return listsTouch || structures.stream().anyMatch(items -> !hasUsualParents(items));
  }

  private boolean hasUsualParents(List<Item> structure) {
    List<EmacsList.Line> lines =
        structure.stream().map(item -> new EmacsList.Line(item.line, item.column)).toList();
    return parentLines(structure).equals(EmacsList.parents(lines));
  }

  /** Returns whether Org finds the same items and parents when it reads the list of an item. */
  boolean isReadBy(EmacsList reader, Item item) {
    List<Item> structure = structure(item);
    List<EmacsList.Line> lines = reader.structure(item.line);
    return lines.equals(
            structure.stream().map(one -> new EmacsList.Line(one.line, one.column)).toList())
        && parentLines(structure).equals(EmacsList.parents(lines));
  }

  private List<Integer> parentLines(List<Item> structure) {
    return structure.stream()
        .map(item -> item.parent < 0 ? -1 : items.get(item.parent).line)
        .toList();
  }

  /**
   * Makes the boxes of a structure agree, as {@code org-list-struct-fix-box}: a box above others
   * follows them, and in an ordered list nothing is checked after an empty box.
   *
   * @return the empty box because of which others were unchecked, if any
   */
  Optional<Item> fix(List<Item> structure, boolean ordered) {
    structure.stream()
        .sorted(Comparator.comparingInt((Item item) -> item.column).reversed())
        .filter(item -> item.state != NONE)
        .forEach(this::follow);
    if (!ordered) {
      return Optional.empty();
    }
    OptionalInt empty = first(structure, 0, EMPTY);
    if (empty.isEmpty() || first(structure, empty.getAsInt(), CHECKED).isEmpty()) {
      return Optional.empty();
    }
    structure.stream()
        .skip(empty.getAsInt())
        .filter(item -> item.state != NONE)
        .forEach(item -> item.state = EMPTY);
    fix(structure, false);
    return Optional.of(structure.get(empty.getAsInt()));
  }

  private static OptionalInt first(List<Item> structure, int from, char state) {
    for (int i = from; i < structure.size(); i++) {
      if (structure.get(i).state == state) {
        return OptionalInt.of(i);
      }
    }
    return OptionalInt.empty();
  }

  private void follow(Item item) {
    boolean empty = false;
    boolean checked = false;
    boolean partial = false;
    for (Item child : children(item)) {
      empty |= child.state == EMPTY;
      checked |= child.state == CHECKED;
      partial |= child.state == PARTIAL;
    }
    if (partial || empty && checked) {
      item.state = PARTIAL;
    } else if (checked) {
      item.state = CHECKED;
    } else if (empty) {
      item.state = EMPTY;
    }
  }

  /** Writes the states that have changed. */
  void write(PartEdits edits) {
    for (Item item : items) {
      if (item.state != item.before) {
        write(item, edits);
      }
    }
  }

  /**
   * Rewrites an item from its bullet to its box, as {@code org-list-struct-apply-struct}: one space
   * is left after the bullet (oracle {@code checkbox-spaces-after-bullet}); a box goes away with
   * the blanks before it (oracle {@code checkbox-remove-box-spaces}), and comes with a space after
   * it unless it follows a counter (oracle {@code checkbox-add-box-counter}).
   */
  private void write(Item item, PartEdits edits) {
    SourceText source = part.source();
    int contentEnd = source.lineContentEnd(item.line);
    Span bullet = item.node.bullet();
    Optional<Span> counter = item.node.counter();
    int blanksEnd = blanksEnd(source, bullet.end(), contentEnd);
    int end = item.box.map(Span::end).orElse(counter.map(Span::end).orElse(blanksEnd));

    String box = item.state == NONE ? "" : "[" + item.state + "]";
    String start = source.text(bullet) + " ";
    String text;
    if (counter.isPresent()) {
      String between =
          item.box.isPresent() && item.state != NONE
              ? source.text().substring(counter.get().end(), item.box.get().start())
              : "";
      text = start + source.text(counter.get()) + between + box;
    } else if (item.state == NONE) {
      text = source.text(bullet);
    } else {
      text = start + box + (item.box.isPresent() ? "" : " ");
    }
    edits.replace(new Span(bullet.start(), end), text);
  }

  private static int blanksEnd(SourceText source, int start, int limit) {
    int at = start;
    while (at < limit && OrgCharacters.isBlank(source.charAt(at))) {
      at++;
    }
    return at;
  }
}
