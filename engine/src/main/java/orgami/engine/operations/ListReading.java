package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import orgami.engine.operations.EmacsList.Line;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * A list as the commands of Org read it, for the commands of the editor that change one. It is the
 * reading of {@link ToggleCheckbox}, with the same doubts: where the parser reads the text in
 * another way there is none.
 *
 * @param items the items in text order, those nested in others included
 * @param endings where items end, in text order
 */
public record ListReading(List<Item> items, List<Ending> endings) {
  /**
   * An item.
   *
   * @param start the offset of its line
   * @param column the one of its bullet
   */
  public record Item(int start, int column) {}

  /**
   * The end of the items above it that are not to the left of a column.
   *
   * @param offset the start of a line; the end of the last line, without its newline, in a block
   *     and in a drawer
   */
  public record Ending(int column, int offset) {}

  public ListReading {
    items = List.copyOf(items);
    endings = List.copyOf(endings);
  }

  /**
   * Returns the start of the line of the item that an offset belongs to, as {@code org-in-item-p}.
   */
  public static OptionalInt itemAround(Document document, int offset) {
    Part part = partAt(document, offset);
    SourceText source = document.source();
    int line = source.positionAt(offset).line();
    boolean last = part.span().end() == source.length();
    OptionalInt found =
        line < part.firstLine() || line > part.endLine()
            ? OptionalInt.empty()
            : new EmacsList(part).itemAround(line, !last || source.text().endsWith("\n"));
    return found.isPresent()
        ? OptionalInt.of(part.lineStart(found.getAsInt()))
        : OptionalInt.empty();
  }

  /**
   * Returns whether an item starts on the line of an offset, for the commands of Org or for the
   * parser.
   */
  public static boolean startsItem(Document document, int offset) {
    Part part = partAt(document, offset);
    int line = document.source().positionAt(offset).line();
    return line >= part.firstLine()
        && line < part.endLine()
        && (new EmacsList(part).isItem(line) || Checklists.of(part).itemAt(line).isPresent());
  }

  /**
   * Returns the list that has an item on the line of an offset; nothing if the commands of Org and
   * its parser do not agree about it.
   */
  public static Optional<ListReading> of(Document document, int offset) {
    Part part = partAt(document, offset);
    int line = document.source().positionAt(offset).line();
    EmacsList reader = new EmacsList(part);
    if (Checklists.of(part).itemAt(line).filter(item -> isSure(part, reader, item)).isEmpty()) {
      return Optional.empty();
    }
    EmacsList.Reading reading = reader.read(line);
    return Optional.of(
        new ListReading(
            reading.items().stream()
                .map(item -> new Item(part.lineStart(item.line()), item.column()))
                .toList(),
            reading.endings().stream()
                .map(end -> new Ending(end.column(), offset(document.source(), end)))
                .toList()));
  }

  private static boolean isSure(Part part, EmacsList reader, Checklists.Item item) {
    return Checklists.of(part).isReadBy(reader, item)
        && !ToggleCheckbox.hasLatexAbove(part, item.line());
  }

  private static int offset(SourceText source, EmacsList.Ending ending) {
    if (ending.inside()) {
      return source.lineContentEnd(ending.line() - 1);
    }
    return ending.line() < source.lineCount() ? source.lineStart(ending.line()) : source.length();
  }

  /**
   * Returns the place of the item above each one, or -1, as {@code org-list-parents-alist} finds
   * them from the columns alone.
   */
  public static int[] parents(int[] columns) {
    List<Line> lines =
        IntStream.range(0, columns.length).mapToObj(i -> new Line(i, columns[i])).toList();
    return EmacsList.parents(lines).stream().mapToInt(Integer::intValue).toArray();
  }

  /**
   * Makes the boxes of a list agree with those below them, as {@code org-list-struct-fix-box} does
   * in an entry that is not ordered.
   *
   * @param boxes the character in the box of each item, or 0; changed here
   * @param parents the place of the item above each one, or -1
   */
  public static void fixBoxes(char[] boxes, int[] columns, int[] parents) {
    Checklists.agree(boxes, columns, parents, false);
  }

  /** Returns by how many columns a whole list moves: two if the file has odd levels only. */
  public static int levelStep(Document document) {
    return StructureOptions.of(document).oddLevels() ? 2 : 1;
  }

  /**
   * Brings the statistics cookies up to date that are in the same entry as an offset, as {@code
   * org-update-checkbox-count} does.
   */
  public static Outcome updateCookies(Situation situation, int offset) {
    return ToggleCheckbox.cookies(situation, partAt(situation.file().document(), offset));
  }

  /** Returns the entry of an offset; nothing before the first headline. */
  public static OptionalInt entryAt(Document document, int offset) {
    return partAt(document, offset).entry();
  }

  private static Part partAt(Document document, int offset) {
    List<Entry> entries = document.allEntries();
    int entry = entries.size() - 1;
    while (entry >= 0 && entries.get(entry).span().start() > offset) {
      entry--;
    }
    return entry < 0 ? Part.beforeFirstHeadline(document) : Part.of(document, entry);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ListReading[items=" + items.size() + "]";
  }
}
