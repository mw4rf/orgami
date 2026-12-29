package orgami.engine.settings;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Trees;

/**
 * The values of the keyword lines of a document by key, found in one walk. The tree has a keyword
 * line wherever Org reads one: indented, in a drawer or a list item, below a headline, but not in a
 * comment nor in an example block (oracle {@code agenda/todo-places.org}).
 */
final class KeywordLines {
  private final SourceText source;
  private final Map<String, List<Span>> values = new HashMap<>();

  KeywordLines(Document document) {
    this.source = document.source();
    Trees.walk(
        document,
        node -> {
          if (node instanceof KeywordLine line) {
            line.key().ifPresent(key -> add(source.text(key), valueOf(line)));
          }
          return !(node instanceof HeadlineLine || node instanceof KeywordLine);
        });
  }

  private void add(String key, Span value) {
    values.computeIfAbsent(key.toUpperCase(Locale.ROOT), _ -> new ArrayList<>()).add(value);
  }

  /**
   * Returns the value of a line, empty if it has none, without the carriage return that a file with
   * mixed line endings has at the end of a line: Org trims it too.
   */
  private Span valueOf(KeywordLine line) {
    Span value = line.value().orElse(new Span(line.span().end(), line.span().end()));
    int end = value.end();
    while (end > value.start() && " \t\r".indexOf(source.charAt(end - 1)) >= 0) {
      end--;
    }
    return new Span(value.start(), end);
  }

  /** Returns where the values of a keyword are, in text order. */
  List<Span> spans(String key) {
    return values.getOrDefault(key, List.of());
  }

  /** Returns the values of a keyword, in text order. */
  List<String> values(String key) {
    return spans(key).stream().map(source::text).toList();
  }
}
