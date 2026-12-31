package orgami.engine.editing.lists;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.editing.lists.ListRefusal.ByCommand;
import orgami.engine.editing.lists.ListRefusal.ByOperation;
import orgami.engine.operations.DisplayWidth;
import orgami.engine.operations.ListReading;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.ToggleCheckbox;
import orgami.engine.preferences.EditorPreferences.EmptyItem;
import orgami.engine.preferences.FormatPreferences;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * The commands of the editor on lists. Each is a function of the text and the caret, and does what
 * a command of Org does under its defaults (oracle {@code edit-list-*}); it leaves everything
 * outside the list alone, except the statistics cookies of the entry.
 *
 * <p>All but the first two need the caret on the line where an item starts, as those of Org.
 */
public final class ListCommands {
  private ListCommands() {}

  /** Which bullet comes next. */
  public enum Direction {
    NEXT,
    PREVIOUS
  }

  /**
   * What the key Enter does in a list: a new item as {@link #insertItem} makes it, with a box if
   * the item has one. On a blank line and in a table there is nothing to do, nor in an item without
   * text unless {@code editor.enter_on_empty_item} says so: Emacs never ends a list by itself
   * (oracle {@code edit-list-return-empty}).
   */
  public static ListResult continueList(ListInput input) {
    WorkingText text = new WorkingText(input.text(), input.caret());
    Document document = parse(input, text.text());
    OptionalInt start = itemAround(document, text);
    if (start.isEmpty() || text.line(text.caret()).isBlank()) {
      return new ListResult.NothingToDo();
    }
    String line = text.line(start.getAsInt());
    if (!ItemLine.isItem(line)) {
      return refused(Refusal.UNUSUAL_LIST);
    }
    ItemLine item = ItemLine.of(line);
    boolean empty = item.end() == line.length() && item.termStart() < 0;
    if (empty && text.lineStart(text.caret()) == start.getAsInt()) {
      return input.preferences().editor().enterOnEmptyItem() == EmptyItem.END_LIST
          ? leaveEmptyItem(input, text, document, start.getAsInt())
          : new ListResult.NothingToDo();
    }
    return insertItem(input, text, document, start, item.box() != ItemLine.NO_BOX);
  }

  /**
   * Puts an item with nothing in it one level out, or takes it away at the first one; the numbers
   * of the items after it follow. With text or items under it there is nothing to do.
   */
  private static ListResult leaveEmptyItem(
      ListInput input, WorkingText text, Document document, int start) {
    Optional<ListReading> reading = ListReading.of(document, start);
    if (reading.isPresent()) {
      ItemList list = new ItemList(text, reading.get(), 0);
      int item = list.itemAt(start);
      if (!text.text(text.lineEnd(start), list.end(item)).isBlank()) {
        return new ListResult.NothingToDo();
      }
      if (list.parents()[item] >= 0) {
        text.moveCaret(text.lineEnd(start));
        return outdentItemTree(
            new ListInput(input.text(), text.finalCaret(), input.settings(), input.preferences()));
      }
    }
    return change(
        input, text, document, reading, start, list -> removeEmptyItem(input, text, list, start));
  }

  private static Optional<ListRefusal> removeEmptyItem(
      ListInput input, WorkingText text, ItemList list, int start) {
    int item = list.itemAt(start);
    boolean box = ItemLine.of(text.line(start)).box() != ItemLine.NO_BOX;
    String indentation = indentationAround(text, list.start(0));
    int later = item + 1 < list.size() ? text.length() - list.start(item + 1) : -1;
    text.delete(start, text.lineEnd(start));
    text.insert(start, indentation);
    text.moveCaret(start + indentation.length());
    if (later >= 0) {
      int first = item > 0 ? list.start(0) : text.length() - later;
      Optional<ListReading> rest = ListReading.of(parse(input, text.text()), first);
      if (rest.isEmpty()) {
        return Optional.of(new ByOperation(Refusal.UNUSUAL_LIST));
      }
      ItemList others =
          new ItemList(text, rest.get(), input.preferences().format().listIndentOffset());
      if (!others.write(others.parents())) {
        return Optional.of(ByCommand.CHILDREN_MISPLACED);
      }
    }
    return box ? Cookies.update(input, text) : Optional.empty();
  }

  /** The indentation of the text that a list is in: that of the line above it, or else its own. */
  private static String indentationAround(WorkingText text, int list) {
    int above = text.lineStart(text.skipBlanksBackward(list));
    boolean inText =
        above < list
            && text.charAt(above) != '*'
            && text.indentation(above) <= text.indentation(list);
    int line = inText ? above : list;
    return text.text(line, text.blanksEnd(line));
  }

  /**
   * Makes a new item: before the one of the caret if the caret is not after its bullet, box and
   * term, else after it, with the text that follows the caret. It is {@code org-insert-item}, that
   * is {@code M-RET}, and with a box {@code M-S-RET}.
   */
  public static ListResult insertItem(ListInput input, boolean box) {
    WorkingText text = new WorkingText(input.text(), input.caret());
    Document document = parse(input, text.text());
    return insertItem(input, text, document, itemAround(document, text), box);
  }

  private static ListResult insertItem(
      ListInput input, WorkingText text, Document document, OptionalInt around, boolean box) {
    if (around.isEmpty()) {
      return new ListResult.NothingToDo();
    }
    return change(
        input, text, document, around.getAsInt(), list -> insert(input, text, list, around, box));
  }

  private static Optional<ListRefusal> insert(
      ListInput input, WorkingText text, ItemList list, OptionalInt around, boolean box) {
    String line = text.line(around.getAsInt());
    if (ItemLine.of(line).isTimer(line)) {
      return Optional.of(ByCommand.TIMER_LIST);
    }
    if (list.hasTextAfter(text.caret())) {
      return Optional.of(new ByOperation(Refusal.UNUSUAL_LIST));
    }
    boolean terms = list.isDescriptive(list.itemAt(around.getAsInt()));
    int start =
        list.insert(
            text.caret(), box, terms ? " :: " : "", blankLines(input.preferences().format()));
    text.moveCaret(start);
    if (!list.write(list.parents())) {
      return Optional.of(ByCommand.CHILDREN_MISPLACED);
    }
    text.moveCaret(text.lineStart(text.caret()));
    if (box) {
      Optional<ListRefusal> refusal = Cookies.update(input, text);
      if (refusal.isPresent()) {
        return refusal;
      }
    }
    // The cookies above may have become longer.
    int lineStart = text.lineStart(text.caret());
    ItemLine item = ItemLine.of(text.line(lineStart));
    int place = item.termStart() >= 0 && item.isOrdered() ? item.termStart() : item.end();
    text.moveCaret(lineStart + place - (terms ? 1 : 0));
    return Optional.empty();
  }

  private static ItemList.BlankLines blankLines(FormatPreferences format) {
    return switch (format.blankBeforeNewEntry()) {
      case NEVER -> (list, item, place) -> 0;
      case ALWAYS -> (list, item, place) -> 1;
      case AUTO -> ItemList::blankLinesAround;
    };
  }

  /** Puts an item under the one before it, without its children: {@code org-indent-item}. */
  public static ListResult indentItem(ListInput input) {
    return shift(input, true, false);
  }

  /** Puts an item after its parent, if it has no children: {@code org-outdent-item}. */
  public static ListResult outdentItem(ListInput input) {
    return shift(input, false, false);
  }

  /**
   * The same as {@link #indentItem} with the children: {@code org-indent-item-tree}. On the first
   * item the whole list goes to the right.
   */
  public static ListResult indentItemTree(ListInput input) {
    return shift(input, true, true);
  }

  /**
   * The same as {@link #outdentItem} with the children: {@code org-outdent-item-tree}. On the first
   * item the whole list goes to the left.
   */
  public static ListResult outdentItemTree(ListInput input) {
    return shift(input, false, true);
  }

  private static ListResult shift(ListInput input, boolean right, boolean tree) {
    return atItem(
        input,
        text ->
            list -> {
              int item = list.itemAt(text.lineStart(text.caret()));
              if (item == 0) {
                return tree
                    ? shiftList(input, text, list, right)
                    : Optional.of(ByCommand.FIRST_ITEM_INDENTED);
              }
              if (!right && !tree && list.hasChild(item)) {
                return Optional.of(ByCommand.CHILDREN_LEFT_BEHIND);
              }
              int limit = tree ? list.end(item) : list.start(item) + 1;
              Optional<int[]> parents =
                  right ? list.parentsIndented(item, limit) : list.parentsOutdented(item, limit);
              if (parents.isEmpty()) {
                return Optional.of(
                    right ? ByCommand.FIRST_ITEM_INDENTED : ByCommand.TOP_ITEM_OUTDENTED);
              }
              return list.write(parents.get())
                  ? Cookies.update(input, text)
                  : Optional.of(ByCommand.CHILDREN_MISPLACED);
            });
  }

  private static Optional<ListRefusal> shiftList(
      ListInput input, WorkingText text, ItemList list, boolean right) {
    int step = ListReading.levelStep(parse(input, text.text()));
    int columns = right ? step : -step;
    if (list.column(0) + columns < 0) {
      return Optional.of(ByCommand.LIST_AT_MARGIN);
    }
    if (list.column(0) + columns == 0 && list.bullet(0).startsWith("*")) {
      list.setBullet(0, "-");
    }
    list.shift(columns);
    list.fixBullets(list.previous());
    list.apply();
    return Optional.empty();
  }

  /** Exchanges an item and the one before it: {@code org-move-item-up}. */
  public static ListResult moveItemUp(ListInput input) {
    return move(input, true);
  }

  /** Exchanges an item and the one after it: {@code org-move-item-down}. */
  public static ListResult moveItemDown(ListInput input) {
    return move(input, false);
  }

  private static ListResult move(ListInput input, boolean up) {
    return atItem(
        input,
        text ->
            list -> {
              int lineStart = text.lineStart(text.caret());
              int column = DisplayWidth.column(text.line(lineStart), text.caret() - lineStart);
              int item = list.itemAt(lineStart);
              int[] previous = list.previous();
              int other = up ? previous[item] : ItemList.next(item, previous);
              if (other < 0) {
                return Optional.of(up ? ByCommand.NO_ITEM_ABOVE : ByCommand.NO_ITEM_BELOW);
              }
              int first = list.start(Math.min(item, other));
              list.swap(Math.min(item, other), Math.max(item, other));
              int moved = list.itemAt(first);
              text.moveCaret(list.start(up ? moved : ItemList.next(moved, list.previous())));
              list.write(list.parents());
              int start = text.lineStart(text.caret());
              text.moveCaret(start + DisplayWidth.offset(text.line(start), column));
              return Optional.empty();
            });
  }

  /**
   * Makes the numbers, the bullets, the indentation and the boxes of a whole list right: {@code
   * org-list-repair}.
   */
  public static ListResult repair(ListInput input) {
    return atItem(
        input,
        text ->
            list -> {
              list.write(list.parents());
              return Optional.empty();
            });
  }

  /** Gives the items beside the one of the caret another bullet: {@code org-cycle-list-bullet}. */
  public static ListResult cycleBullet(ListInput input, Direction direction) {
    Objects.requireNonNull(direction);
    return atItem(
        input,
        text ->
            list -> {
              cycle(text, list, direction == Direction.NEXT ? 1 : -1);
              return Optional.empty();
            });
  }

  private static void cycle(WorkingText text, ItemList list, int step) {
    int caret = text.caret();
    int start = text.lineStart(caret);
    int item = list.itemAt(start);
    int column = list.column(item);
    int[] previous = list.previous();
    int first = ItemList.first(item, previous);
    String bullet = list.bullet(first).strip();
    String current = bullet.endsWith(".") ? "1." : bullet.endsWith(")") ? "1)" : bullet;
    String line = text.line(start);
    List<String> bullets = bullets(column == 0, ItemLine.of(line).isDescription(line));
    int index = bullets.contains(current) ? bullets.indexOf(current) : bullets.size();
    // The distances are columns in Org too, which after a tab are negative: there the caret moves
    // with the text (oracle edit-list-cycle-tab).
    int fromBullet = caret - (start + column);
    int fromText = fromBullet - list.bullet(item).length();
    list.setBullet(first, bullets.get(Math.floorMod(index + step, bullets.size())));
    list.fixBullets(previous);
    list.fixColumns(list.parents());
    list.apply(false);
    int lineStart = text.lineStart(text.caret());
    int bulletStart = lineStart + list.column(item);
    if (fromText >= 0) {
      text.moveCaret(bulletStart + ItemLine.of(text.line(lineStart)).bullet().length() + fromText);
    } else if (fromBullet >= 0) {
      text.moveCaret(bulletStart + fromBullet);
    }
  }

  private static List<String> bullets(boolean atMargin, boolean term) {
    // At the margin a star would start a headline, and terms have no numbers.
    if (term) {
      return atMargin ? List.of("-", "+") : List.of("-", "+", "*");
    }
    return atMargin ? List.of("-", "+", "1.", "1)") : List.of("-", "+", "*", "1.", "1)");
  }

  /**
   * Changes the box of the item of the caret, as {@code org-toggle-checkbox}; on a headline that of
   * every item of the entry. The text is that of {@link ToggleCheckbox}, but no final newline is
   * added.
   */
  public static ListResult toggleCheckbox(ListInput input, ToggleCheckbox.Change change) {
    return BoxToggle.at(input, input.caret(), change);
  }

  /**
   * The same for another place than the caret, such as a click on a box.
   *
   * @param offset a place in the line of the item
   * @throws IndexOutOfBoundsException if the offset is not in the text
   */
  public static ListResult toggleCheckboxAt(
      ListInput input, int offset, ToggleCheckbox.Change change) {
    return BoxToggle.at(input, Objects.checkIndex(offset, input.text().length() + 1), change);
  }

  // What the commands have in common.

  /** A command for the list of the caret; it says why it does nothing, if so. */
  @FunctionalInterface
  private interface Change {
    Optional<ListRefusal> apply(ItemList list);
  }

  @FunctionalInterface
  private interface Command {
    Change on(WorkingText text);
  }

  private static ListResult atItem(ListInput input, Command command) {
    WorkingText text = new WorkingText(input.text(), input.caret());
    int start = text.lineStart(text.caret());
    Document document = parse(input, text.text());
    Optional<ListReading> reading = ListReading.of(document, start);
    // A list that is read has an item here.
    if (reading.isEmpty() && !ListReading.startsItem(document, start)) {
      return new ListResult.NothingToDo();
    }
    return change(input, text, document, reading, start, command.on(text));
  }

  private static ListResult change(
      ListInput input, WorkingText text, Document document, int itemStart, Change change) {
    return change(input, text, document, ListReading.of(document, itemStart), itemStart, change);
  }

  /**
   * @param document the text before the change
   */
  private static ListResult change(
      ListInput input,
      WorkingText text,
      Document document,
      Optional<ListReading> reading,
      int itemStart,
      Change change) {
    if (reading.isEmpty() || !isReadAlike(input, text, itemStart, reading.get())) {
      return refused(Refusal.UNUSUAL_LIST);
    }
    ItemList list =
        new ItemList(text, reading.get(), input.preferences().format().listIndentOffset());
    if (list.hasLowerCaseBox()) {
      return new ListResult.Refused(ByCommand.LOWER_CASE_BOX);
    }
    Optional<ListRefusal> refusal = change.apply(list);
    if (refusal.isPresent()) {
      return new ListResult.Refused(refusal.get());
    }
    if (text.headlines() != document.allEntries().size()) {
      return new ListResult.Refused(ByCommand.TEXT_READ_DIFFERENTLY);
    }
    var edits = text.edits();
    return edits.isEmpty()
        ? new ListResult.NothingToDo()
        : new ListResult.Edits(edits, text.finalCaret());
  }

  /**
   * Returns whether the text as it is has the same list. Where only some lines end with a carriage
   * return, a line with nothing else is not blank for Org.
   */
  private static boolean isReadAlike(
      ListInput input, WorkingText text, int itemStart, ListReading reading) {
    if (input.text().indexOf('\r') < 0) {
      return true;
    }
    return ListReading.of(parse(input, input.text()), text.originalOffset(itemStart))
        .filter(other -> columns(other).equals(columns(reading)))
        .filter(other -> other.endings().size() == reading.endings().size())
        .isPresent();
  }

  private static List<Integer> columns(ListReading reading) {
    return reading.items().stream().map(ListReading.Item::column).toList();
  }

  private static OptionalInt itemAround(Document document, WorkingText text) {
    if (text.line(text.caret()).stripLeading().startsWith("|")) {
      return OptionalInt.empty();
    }
    return ListReading.itemAround(document, text.caret());
  }

  static Document parse(ListInput input, String text) {
    return OrgParser.parse(SourceText.of(text), input.settings().syntax());
  }

  static ListResult refused(Refusal reason) {
    return new ListResult.Refused(new ByOperation(reason));
  }
}
