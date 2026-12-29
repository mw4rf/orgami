package orgami.engine.toml;

import java.util.List;

/**
 * Moves an item of an array inside a TOML text, with its comments and its layout. Pure; the caller
 * verifies the result.
 */
public final class ItemOrder {
  /** The characters from {@code start} to before {@code end}. */
  private record Range(int start, int end) {
    String of(String text) {
      return text.substring(start, end);
    }
  }

  private ItemOrder() {}

  /**
   * Returns the text with two neighbours exchanged. Of an array on one line only the values move;
   * of tables with a header, whole lines, with the comment lines that touch them. What stands
   * between the two stays there.
   *
   * @param text a text without syntax error
   * @param array the array, as read from this text
   * @param first the index of the first of the two
   */
  public static String exchangeWithNext(String text, TomlNode.Sequence array, int first) {
    List<TomlNode> items = array.items();
    Range a = range(text, items.get(first));
    Range b = range(text, items.get(first + 1));
    if (a.end > b.start) {
      throw new IllegalArgumentException("the two items are not apart");
    }
    String moved = b.of(text);
    String rest = a.of(text);
    // The last line of the text may lack its end.
    if (hasHeader(text, items.get(first)) && !moved.endsWith("\n")) {
      String line = rest.endsWith("\r\n") ? "\r\n" : "\n";
      moved += line;
      rest = rest.substring(0, rest.length() - line.length());
    }
    return text.substring(0, a.start)
        + moved
        + text.substring(a.end, b.start)
        + rest
        + text.substring(b.end);
  }

  private static boolean hasHeader(String text, TomlNode item) {
    return item instanceof TomlNode.Table && text.startsWith("[[", item.position().offsetIn(text));
  }

  private static Range range(String text, TomlNode item) {
    int offset = item.position().offsetIn(text);
    if (!hasHeader(text, item)) {
      return new Range(offset, ValueText.end(text, offset));
    }
    int start = text.lastIndexOf('\n', offset) + 1;
    while (start > 0) {
      int above = text.lastIndexOf('\n', start - 2) + 1;
      if (!isComment(text, above)) {
        break;
      }
      start = above;
    }
    int end = nextLine(text, end(text, item));
    int after = end;
    while (after < text.length() && isComment(text, after)) {
      after = nextLine(text, after);
    }
    // Comments that touch a header are those of the table that starts there.
    boolean header =
        after < text.length()
            && text.substring(after).stripLeading().startsWith("[")
            && !text.substring(after, nextLine(text, after)).isBlank();
    return new Range(start, header ? end : after);
  }

  /** Returns an index in the last line that an item writes. */
  private static int end(String text, TomlNode node) {
    int offset = node.position().offsetIn(text);
    return switch (node) {
      case TomlNode.Table table when text.charAt(offset) != '{' ->
          Math.max(
              offset,
              table.entries().values().stream()
                  .mapToInt(entry -> end(text, entry.value()))
                  .max()
                  .orElse(offset));
      case TomlNode.Sequence array when text.startsWith("[[", offset) && isHeader(text, offset) ->
          array.items().stream().mapToInt(item -> end(text, item)).max().orElse(offset);
      default -> ValueText.end(text, offset) - 1;
    };
  }

  /** Whether nothing but space precedes an index in its line, as before the header of a table. */
  private static boolean isHeader(String text, int offset) {
    return text.substring(text.lastIndexOf('\n', offset) + 1, offset).isBlank();
  }

  private static boolean isComment(String text, int lineStart) {
    return text.substring(lineStart, nextLine(text, lineStart)).stripLeading().startsWith("#");
  }

  private static int nextLine(String text, int offset) {
    int end = text.indexOf('\n', offset);
    return end < 0 ? text.length() : end + 1;
  }
}
