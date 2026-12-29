package orgami.engine.editing.lists;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.editing.lists.WorkingText.Piece;
import orgami.engine.operations.Indentation;
import orgami.engine.operations.ListReading;
import orgami.orgcore.text.OrgCharacters;

/**
 * A list with those nested in its items, as {@code org-list-struct} describes it, and what the
 * commands of Org do with it. The items are changed first; {@link #apply} then changes the text
 * where it differs from what it was. Used by one thread.
 *
 * <p>The order of the steps is that of {@code org-list.el}, because the text depends on it. Items
 * are named by their place in the list, from 0.
 */
final class ItemList {
  /**
   * The columns between two levels, without the offset of the preferences, while ends are found.
   */
  private static final int SOME_BULLET = 2;

  private static final Pattern NUMBER = Pattern.compile("[0-9]+");
  private static final Pattern FIRST_NUMBER = Pattern.compile("[0-9]+|[A-Za-z]");
  private static final Pattern BOX_WITH_BLANKS = Pattern.compile("[^\\n]*?([ \\t]*\\[[ Xx-]\\])");
  private static final Pattern DRAWER_END =
      Pattern.compile("[ \\t]*:END:[ \\t]*", Pattern.CASE_INSENSITIVE);

  /**
   * An item.
   *
   * @param counter the text of its counter, or {@code null}
   * @param box the character in its checkbox, or {@link ItemLine#NO_BOX}
   */
  private record Item(
      int start, int column, String bullet, String counter, char box, boolean term, int end) {
    Item at(int newStart, int newEnd) {
      return new Item(newStart, column, bullet, counter, box, term, newEnd);
    }

    Item withColumn(int newColumn) {
      return new Item(start, newColumn, bullet, counter, box, term, end);
    }

    Item withBullet(String newBullet) {
      return new Item(start, column, newBullet, counter, box, term, end);
    }

    Item withBox(char newBox) {
      return new Item(start, column, bullet, counter, newBox, term, end);
    }
  }

  private record Ending(int column, int offset) {}

  private final WorkingText text;
  private final int indentOffset;
  private List<Item> items = new ArrayList<>();

  /** The items as the text has them. */
  private List<Item> written;

  ItemList(WorkingText text, ListReading reading, int indentOffset) {
    this.text = text;
    this.indentOffset = indentOffset;
    for (ListReading.Item item : reading.items()) {
      ItemLine line = ItemLine.of(text.line(item.start()));
      items.add(
          new Item(
              item.start(),
              item.column(),
              line.bullet(),
              line.counter(),
              line.box(),
              line.hasTerm(),
              0));
    }
    findEnds(
        reading.endings().stream().map(end -> new Ending(end.column(), end.offset())).toList());
    written = List.copyOf(items);
  }

  int size() {
    return items.size();
  }

  int start(int item) {
    return items.get(item).start();
  }

  int end(int item) {
    return items.get(item).end();
  }

  int column(int item) {
    return items.get(item).column();
  }

  String bullet(int item) {
    return items.get(item).bullet();
  }

  boolean hasLowerCaseBox() {
    return items.stream().anyMatch(item -> item.box() == 'x');
  }

  /** Returns the first item that starts at an offset, or -1. The items are in text order. */
  int itemAt(int start) {
    int low = 0;
    int high = items.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (start(middle) < start) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low < items.size() && start(low) == start ? low : -1;
  }

  // What the items are to each other.

  /** Gives each item its end, as {@code org-list-struct-assoc-end}. */
  private void findEnds(List<Ending> endings) {
    int from = 0;
    for (int i = 0; i < items.size(); i++) {
      Item item = items.get(i);
      while (endings.get(from).offset() <= item.start()) {
        from++;
      }
      int at = from;
      while (endings.get(at).column() > item.column()) {
        at++;
      }
      items.set(i, item.at(item.start(), endings.get(at).offset()));
    }
  }

  /** Returns the end of an item before the blank lines after it, at the end of a line. */
  private int endBeforeBlank(int item) {
    return text.lineEnd(text.skipBlanksBackward(end(item)));
  }

  /** Returns the item before each one in the same list, or -1. */
  int[] previous() {
    Map<Integer, Integer> byEnd = new HashMap<>();
    for (int i = 0; i < items.size(); i++) {
      byEnd.putIfAbsent(end(i), i);
    }
    return items.stream().mapToInt(item -> byEnd.getOrDefault(item.start(), -1)).toArray();
  }

  /** Returns the item after one in the same list, or -1. */
  static int next(int item, int[] previous) {
    for (int i = 0; i < previous.length; i++) {
      if (previous[i] == item) {
        return i;
      }
    }
    return -1;
  }

  /** Returns the first item of the list that one is directly in. */
  static int first(int item, int[] previous) {
    int first = item;
    while (previous[first] >= 0) {
      first = previous[first];
    }
    return first;
  }

  int[] parents() {
    return ListReading.parents(columns());
  }

  private int[] columns() {
    return items.stream().mapToInt(Item::column).toArray();
  }

  boolean hasChild(int item) {
    return item + 1 < items.size() && column(item + 1) > column(item);
  }

  /** Returns whether the list of an item is one of terms, which its first item says. */
  boolean isDescriptive(int item) {
    return items.get(first(item, previous())).term();
  }

  /**
   * Returns the parents after the items from one on have gone to the right, as {@code
   * org-list-struct-indent}; nothing if one of them is the first of its list.
   *
   * @param limit the offset after the last of them
   */
  Optional<int[]> parentsIndented(int first, int limit) {
    int[] parents = parents();
    int[] previous = previous();
    int[] result = parents.clone();
    for (int i = first; i < items.size(); i++) {
      int parent = parents[i];
      if (start(i) >= limit) {
        // What was under one of them goes where that one went.
        result[i] = parent >= first && start(parent) < limit ? result[parent] : parent;
      } else if (previous[i] < 0) {
        if (parent < first) {
          return Optional.empty();
        }
      } else {
        result[i] = previous[i] < first ? previous[i] : result[previous[i]];
      }
    }
    return Optional.of(result);
  }

  /**
   * Returns the parents after the items from one on have gone to the left, as {@code
   * org-list-struct-outdent}; nothing if one of them has no parent.
   *
   * @param limit the offset after the last of them
   */
  Optional<int[]> parentsOutdented(int first, int limit) {
    int[] parents = parents();
    int[] result = parents.clone();
    // The last item that left each parent, which the later children of that one join.
    Map<Integer, Integer> last = new HashMap<>();
    for (int i = first; i < items.size(); i++) {
      int parent = parents[i];
      if (start(i) >= limit) {
        result[i] = last.getOrDefault(parent, parent);
      } else if (parent < 0) {
        return Optional.empty();
      } else {
        last.put(parent, i);
        if (parent < first) {
          result[i] = parents[parent];
        }
      }
    }
    return Optional.of(result);
  }

  // Changes of the items.

  void setBullet(int item, String bullet) {
    items.set(item, items.get(item).withBullet(oneSpace(bullet)));
  }

  /** Moves the whole list to the left or to the right. */
  void shift(int columns) {
    items.replaceAll(item -> item.withColumn(item.column() + columns));
  }

  /** {@code org-list-bullet-string}. */
  static String oneSpace(String bullet) {
    return bullet.strip() + " ";
  }

  /** Continues bullets and numbers from the first item of each list, and heeds the counters. */
  void fixBullets(int[] previous) {
    for (int i = 0; i < items.size(); i++) {
      Item item = items.get(i);
      String number =
          item.counter() != null && NUMBER.matcher(item.counter()).matches()
              ? item.counter()
              : null;
      String bullet;
      if (previous[i] >= 0) {
        String before = bullet(previous[i]);
        Matcher digits = NUMBER.matcher(before);
        if (!digits.find()) {
          bullet = before;
        } else if (number != null) {
          bullet = digits.replaceFirst(number);
        } else {
          bullet =
              digits.replaceFirst(new BigInteger(digits.group()).add(BigInteger.ONE).toString());
        }
      } else if (number != null && NUMBER.matcher(item.bullet()).find()) {
        bullet = NUMBER.matcher(item.bullet()).replaceFirst(number);
      } else {
        bullet = FIRST_NUMBER.matcher(item.bullet()).replaceFirst("1");
      }
      setBullet(i, bullet);
    }
  }

  /** Puts each item under the text of its parent. */
  void fixColumns(int[] parents) {
    fixColumns(parents, 0);
  }

  /**
   * @param bulletSize the length of every bullet, or 0 for the real ones
   */
  private void fixColumns(int[] parents, int bulletSize) {
    for (int i = 1; i < items.size(); i++) {
      int column = column(0);
      if (parents[i] >= 0) {
        Item parent = items.get(parents[i]);
        int size = bulletSize > 0 ? bulletSize : parent.bullet().length();
        column = parent.column() + size + indentOffset;
      }
      items.set(i, items.get(i).withColumn(column));
    }
  }

  /** {@code org-list-struct-fix-item-end}: ends for the present columns. */
  private void fixEnds() {
    List<Ending> endings = new ArrayList<>();
    // The items above that end after those between them and the present one, the last one on top.
    Deque<Ending> above = new ArrayDeque<>();
    for (int i = 0; i < items.size(); i++) {
      Item item = items.get(i);
      while (!above.isEmpty() && above.peek().offset() <= item.end()) {
        above.pop();
      }
      if (itemAt(item.end()) < 0) {
        int column = above.isEmpty() ? 0 : above.peek().column() + 2;
        endings.add(new Ending(column, item.end()));
      }
      endings.add(new Ending(item.column(), item.start()));
      above.push(new Ending(item.column(), item.end()));
    }
    Collections.reverse(endings);
    endings.sort(Comparator.comparingInt(Ending::offset));
    findEnds(endings);
  }

  private void fixBoxes(int[] parents) {
    char[] boxes = new char[items.size()];
    for (int i = 0; i < boxes.length; i++) {
      boxes[i] = items.get(i).box();
    }
    ListReading.fixBoxes(boxes, columns(), parents);
    for (int i = 0; i < boxes.length; i++) {
      items.set(i, items.get(i).withBox(boxes[i]));
    }
  }

  /**
   * Repairs the list and writes it, as {@code org-list-write-struct}.
   *
   * @return false if nothing was written: {@link #apply}
   */
  boolean write(int[] parents) {
    fixColumns(parents, SOME_BULLET);
    fixEnds();
    fixBullets(previous());
    fixColumns(parents);
    fixBoxes(parents);
    return apply();
  }

  // Changes of the text.

  /**
   * Exchanges two items of one list with all that is in them, as {@code org-list-swap-items}. The
   * blank lines at their ends stay in place.
   */
  void swap(int first, int second) {
    int startA = start(first);
    int startB = start(second);
    int endA = end(first);
    int endB = end(second);
    int textEndA = endBeforeBlank(first);
    int textEndB = endBeforeBlank(second);
    int sizeB = textEndB - startB;
    Piece a = text.piece(startA, textEndA);
    Piece between = text.piece(textEndA, startB);
    Piece b = text.piece(startB, textEndB);
    text.delete(startA, textEndB);
    text.insert(startA, a);
    text.insert(startA, between);
    text.insert(startA, b);
    int toEnd = textEndB - textEndA;
    int toStart = startA - startB;
    int grown = sizeB - (textEndA - startA);
    for (int i = first; i < items.size(); i++) {
      Item item = items.get(i);
      if (item.start() < endA) {
        items.set(i, item.at(item.start() + toEnd, item.end() == endA ? endB : item.end() + toEnd));
      } else if (item.start() >= startB && item.start() < endB) {
        items.set(
            i,
            item.at(
                item.start() + toStart,
                item.end() == endB ? startA + sizeB + endA - textEndA : item.end() + toStart));
      } else if (item.start() < startB) {
        items.set(i, item.at(item.start() + grown, item.end() + grown));
      }
    }
    items.sort(Comparator.comparingInt(Item::start));
    written = List.copyOf(items);
  }

  /**
   * Returns whether there is text between the end of the list and a line under it, which {@link
   * #insert} takes for blank: that is so on the last line of a drawer around the list if a line of
   * the last item looks like the start of another one (oracle {@code edit-list-insert-drawer-end}).
   */
  boolean hasTextAfter(int place) {
    int end = end(itemHolding(place));
    return end < place && !text.text(end, text.lineEnd(place)).isBlank();
  }

  /**
   * Adds an item to the text and to the list, as {@code org-list-insert-item}: before the item of
   * the place if that is not after the bullet, else after it, with the text that follows the place.
   *
   * @param place not in a text after the list: {@link #hasTextAfter}
   * @param after the text after the bullet, before the one that is taken along
   * @return the start of the new item
   */
  int insert(int place, boolean box, String after, BlankLines blankLines) {
    int item = itemHolding(place);
    int start = start(item);
    int end = end(item);
    int textEnd = endBeforeBlank(item);
    int column = column(item);
    boolean before = place <= start + textStart(ItemLine.of(text.line(start)));
    int blanks = blankLines.count(this, item, place);
    String bullet = oneSpace(bullet(item));

    int at = place;
    Piece taken = Piece.of("");
    if (!before) {
      if (end < place) {
        // The blank lines after the list, which would be left behind the new item.
        int lineEnd = text.lineEnd(place);
        text.delete(end - 1, lineEnd);
        at = end - 1;
      }
      int cut = text.skipBlanksBackward(at);
      at = text.blanksEnd(cut);
      taken = text.piece(cut, Math.max(cut, textEnd));
      text.delete(cut, Math.max(cut, textEnd));
    }
    String indentation = Indentation.to("", column);
    String head = indentation + bullet + (box ? "[ ] " : "") + after;
    Piece body = taken.withoutBlanksBefore();
    String separation = "\n".repeat(blanks + 1);
    text.insert(start, separation);
    text.insert(start, body);
    text.insert(start, head);
    int size = head.length() + body.length() + separation.length();
    int growth = size - taken.length();

    int moved = at - start - column - bullet.length() - after.length();
    for (int i = 0; i < items.size(); i++) {
      Item old = items.get(i);
      if (old.start() < start) {
        items.set(i, old.end() > start ? old.at(old.start(), old.end() + growth) : old);
      } else if (i == item && !before) {
        items.set(i, old.at(old.start() + size, old.end() + growth));
      } else if (!before && old.start() >= at && old.start() <= textEnd) {
        items.set(i, old.at(old.start() - moved, old.end() - moved));
      } else {
        items.set(i, old.at(old.start() + growth, old.end() + growth));
      }
    }
    items.add(
        new Item(start, column, bullet, null, box ? ' ' : ItemLine.NO_BOX, false, start + size));
    items.sort(Comparator.comparingInt(Item::start));
    // Without a final newline the blanks taken away above leave less than an item was thought to
    // have: it ends with the text (oracle edit-list-insert-blank-line-last-one-space).
    items.replaceAll(one -> one.at(one.start(), Math.min(one.end(), text.length())));
    written = List.copyOf(items);
    if (before) {
      return start;
    }
    swap(itemAt(start), itemAt(start + size));
    return start(next(itemAt(start), previous()));
  }

  /** The number of blank lines that go between a new item and its neighbour. */
  interface BlankLines {
    int count(ItemList list, int item, int place);
  }

  private int itemHolding(int place) {
    int found = -1;
    for (int i = 0; i < items.size() && start(i) <= place; i++) {
      found = end(i) < place ? found : i;
    }
    return found < 0 ? items.size() - 1 : found;
  }

  /** Returns the last place in a line where a new item goes before it. */
  private static int textStart(ItemLine line) {
    if (line.termStart() < 0) {
      return line.end();
    }
    return line.hasTerm() ? line.termEnd() : line.termStart();
  }

  /**
   * Counts as {@code org-list-separating-blank-lines-number} does under {@code auto}: the
   * neighbours show it.
   */
  int blankLinesAround(int item, int place) {
    int[] previous = previous();
    int next = next(item, previous);
    if (next >= 0) {
      return blankLinesAbove(start(next));
    }
    if (previous[item] >= 0) {
      return blankLinesAbove(start(item));
    }
    if (place > endBeforeBlank(item) && blankLinesAbove(place) > 0) {
      return blankLinesAbove(place);
    }
    int limit = endBeforeBlank(item);
    for (int at = start(0); at < limit; at = text.nextLine(at)) {
      if (text.blanksEnd(at) == text.lineEnd(at)) {
        return 1;
      }
    }
    return 0;
  }

  private int blankLinesAbove(int offset) {
    int start = text.lineStart(offset);
    int count = 0;
    for (int at = text.nextLine(text.skipBlanksBackward(start));
        at < start;
        at = text.nextLine(at)) {
      count++;
    }
    return count;
  }

  /**
   * A part of the list whose lines move together.
   *
   * @param item the item that starts it, or -1 for the text after the children of one
   */
  private record Slice(int item, int start, int end, int delta, int least) {}

  /**
   * Changes the text of the items that are not as they were, as {@code
   * org-list-struct-apply-struct}: from the end to the start, so that offsets stay right.
   *
   * @return false if nothing was written, because an item that has to change is not where the list
   *     has it: so it is after {@code org-list-insert-item} has split an item with a new box, whose
   *     length it forgets (oracle {@code edit-list-insert-box-children-shift})
   */
  boolean apply() {
    return apply(true);
  }

  /**
   * @param keepsBlanks whether the command writes from the caret: {@link #rewrite}
   */
  boolean apply(boolean keepsBlanks) {
    for (int i = 1; i < items.size(); i++) {
      if (start(i) == start(i - 1) && (isRewritten(i) || isRewritten(i - 1))) {
        return false;
      }
    }
    List<Slice> slices = slices();
    for (Slice slice : slices) {
      int item = slice.item();
      boolean changes = item >= 0 && !items.get(item).equals(written.get(item));
      if ((changes || slice.delta() != 0 && lastLine(slice) >= slice.start())
          && !(item >= 0 ? startsItem(slice.start()) : isLineStart(slice.start()))) {
        return false;
      }
    }
    for (Slice slice : slices.reversed()) {
      if (slice.delta() != 0) {
        shiftLines(slice);
      }
      int item = slice.item();
      if (item >= 0 && !items.get(item).equals(written.get(item))) {
        Item one = items.get(item);
        rewrite(
            text,
            one.start(),
            one.column(),
            written.get(item).bullet(),
            one.bullet(),
            one.box(),
            keepsBlanks);
      }
    }
    return true;
  }

  private boolean isRewritten(int item) {
    Item now = items.get(item);
    Item old = written.get(item);
    return now.column() != old.column()
        || !now.bullet().equals(old.bullet())
        || now.box() != old.box();
  }

  private boolean startsItem(int offset) {
    return isLineStart(offset) && ItemLine.isItem(text.line(offset));
  }

  private boolean isLineStart(int offset) {
    return text.lineStart(offset) == offset;
  }

  /** Returns the start of the last line of a slice that is not blank. */
  private int lastLine(Slice slice) {
    return text.lineStart(text.skipBlanksBackward(slice.end()));
  }

  private List<Slice> slices() {
    List<Integer> places = new ArrayList<>();
    Map<Integer, Integer> endingAt = new HashMap<>();
    for (int i = 0; i < written.size(); i++) {
      places.add(written.get(i).start());
      endingAt.putIfAbsent(written.get(i).end(), i);
    }
    // No item has changed its place since it was written.
    endingAt.keySet().stream().filter(place -> itemAt(place) < 0).forEach(places::add);
    Collections.sort(places);
    List<Slice> slices = new ArrayList<>();
    for (int i = 0; i + 1 < places.size(); i++) {
      int start = places.get(i);
      int end = places.get(i + 1);
      int item = itemAt(start);
      if (item >= 0) {
        Item now = items.get(item);
        Item old = written.get(item);
        int delta = now.column() + now.bullet().length() - old.column() - old.bullet().length();
        slices.add(new Slice(item, start, end, delta, now.column() + 1));
      } else {
        // The text after the children of an item goes where they go.
        int least = leastIndentation(start, end);
        int delta =
            least == Integer.MAX_VALUE ? 0 : column(itemAt(start(endingAt.get(start)))) - least;
        slices.add(new Slice(item, start, end, delta, 0));
      }
    }
    return slices;
  }

  /** Returns the smallest indentation of some lines; what is in a drawer does not count. */
  private int leastIndentation(int start, int end) {
    int least = Integer.MAX_VALUE;
    int at = start;
    while (at < end) {
      if (text.blanksEnd(at) < text.lineEnd(at)) {
        least = Math.min(least, text.indentation(text.lineStart(at)));
        at = isDrawerStart(text.line(at)) ? drawerEnd(at, end) : at;
      }
      int next = text.nextLine(at);
      at = next == at ? end : next;
    }
    return least;
  }

  private static boolean isDrawerStart(String line) {
    String word = line.strip();
    return word.length() > 2
        && word.startsWith(":")
        && word.endsWith(":")
        && OrgCharacters.nameEnd(word, 1, word.length() - 1) == word.length() - 1;
  }

  private int drawerEnd(int start, int limit) {
    for (int at = text.nextLine(start); at < limit; at = text.nextLine(at)) {
      if (DRAWER_END.matcher(text.line(at)).matches()) {
        return at;
      }
      if (text.nextLine(at) == at) {
        break;
      }
    }
    return start;
  }

  private void shiftLines(Slice slice) {
    int at = lastLine(slice);
    boolean item = slice.item() >= 0;
    while (item ? at > slice.start() : at >= slice.start()) {
      if (text.blanksEnd(at) < text.lineEnd(at)) {
        text.indent(at, Math.max(slice.least(), text.indentation(at) + slice.delta()));
      }
      if (at == 0) {
        break;
      }
      at = text.lineStart(at - 1);
    }
  }

  /**
   * Gives the first line of an item another indentation, bullet and box.
   *
   * @param old the bullet that the list has for it: a new item of a list of terms has one more
   *     blank in the text, which stays
   * @param keepsBlanks whether the blanks after a caret in the old bullet stay (oracle {@code
   *     edit-list-repair-caret-spaces})
   */
  static void rewrite(
      WorkingText text,
      int start,
      int column,
      String old,
      String bullet,
      char box,
      boolean keepsBlanks) {
    ItemLine line = ItemLine.of(text.line(start));
    int bulletStart = start + line.bulletStart();
    if (!old.equals(bullet)) {
      int bulletEnd = start + line.bulletEnd();
      int caret = text.caret();
      String kept =
          keepsBlanks && caret >= bulletStart && caret <= bulletEnd
              ? text.text(caret, text.blanksEnd(caret))
              : "";
      text.delete(bulletStart, bulletEnd);
      text.insertBeforeCaret(bulletStart, bullet);
      text.insert(bulletStart + bullet.length(), kept);
    }
    if (line.box() != box) {
      rewriteBox(text, start, ItemLine.of(text.line(start)), box);
    }
    if (text.indentation(start) != column) {
      text.delete(start, text.blanksEnd(start));
      text.insert(start, Indentation.to("", column));
    }
  }

  private static void rewriteBox(WorkingText text, int start, ItemLine line, char box) {
    String written = "[" + box + "]";
    if (line.box() == ItemLine.NO_BOX) {
      // A counter gets no space after it (oracle checkbox-add-box-counter).
      boolean counter = line.counter() != null;
      text.insert(
          start + (counter ? line.counterEnd() + 1 : line.bulletEnd()),
          counter ? written : written + " ");
    } else if (box == ItemLine.NO_BOX) {
      Matcher old = BOX_WITH_BLANKS.matcher(text.line(start));
      if (old.lookingAt()) {
        text.delete(start + old.start(1), start + old.end(1));
      }
    } else {
      int boxStart = start + line.boxStart();
      int boxEnd = boxStart + written.length();
      int caret = text.caret();
      text.delete(boxStart, boxEnd);
      text.insert(boxStart, written);
      if (caret == boxEnd) {
        // Only a caret inside goes to the start (oracle edit-list-toggle-caret-after-box).
        text.moveCaret(boxEnd);
      }
    }
  }
}
