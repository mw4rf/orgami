package orgami.engine.query;

import java.util.Optional;
import java.util.Set;

/** Writes a query as {@link QueryParser} reads it. */
final class QueryPrinter {
  private final StringBuilder out = new StringBuilder();

  private QueryPrinter() {}

  static String print(Query query) {
    QueryPrinter printer = new QueryPrinter();
    printer.add(query);
    return printer.out.toString();
  }

  private void add(Query query) {
    switch (query) {
      case Query.Or or -> {
        String separator = "";
        for (Query part : or.parts()) {
          out.append(separator);
          addPart(part, part instanceof Query.Or);
          separator = " " + QueryWords.OR + " ";
        }
      }
      case Query.And and -> {
        String separator = "";
        for (Query part : and.parts()) {
          out.append(separator);
          addPart(part, part instanceof Query.Or || part instanceof Query.And);
          separator = " " + QueryWords.AND + " ";
        }
      }
      case Query.Not(Query part) -> {
        out.append(QueryWords.NOT).append(' ');
        addPart(part, part instanceof Query.Or || part instanceof Query.And);
      }
      case Query.State(Query.State.Status status) ->
          out.append(
              switch (status) {
                case DONE -> QueryWords.DONE;
                case ACTIVE -> QueryWords.KEYWORD + ":" + QueryWords.ACTIVE;
                case ANY -> QueryWords.KEYWORD + ":" + QueryWords.ANY;
                case NONE -> QueryWords.KEYWORD + ":" + QueryWords.NONE;
              });
      case Query.Condition condition -> out.append(condition.word());
      case Query.Keyword(String word) -> filter(QueryWords.KEYWORD, word, QueryWords.STATES);
      case Query.Tag(String name) -> filter(QueryWords.TAG, name, Set.of());
      case Query.Category(String name) -> filter(QueryWords.CATEGORY, name, Set.of());
      case Query.Priority(Comparison comparison, String priority) ->
          out.append(QueryWords.PRIORITY)
              .append(':')
              .append(comparison == Comparison.EQUAL ? "" : comparison.symbol())
              .append(priority);
      case Query.Level(Comparison comparison, int level) ->
          out.append(QueryWords.LEVEL)
              .append(':')
              .append(comparison == Comparison.EQUAL ? "" : comparison.symbol())
              .append(level);
      case Query.Property(String key, Optional<Query.ValueTest> test) -> {
        boolean plain =
            isPlain(key) && key.chars().noneMatch(c -> QueryWords.OPERATORS.indexOf(c) >= 0);
        out.append(QueryWords.PROPERTY).append(':').append(plain ? key : quoted(key));
        test.ifPresent(value ->
            out.append(value.comparison().symbol())
                .append(isPlain(value.value()) ? value.value() : quoted(value.value())));
      }
      case Query.Dated(DateField field, DateTest test) ->
          out.append(field.filter()).append(':').append(test.print());
      case Query.InFile(String path) -> filter(QueryWords.FILE, path, Set.of());
      case Query.Text(String text) -> {
        boolean plain =
            isPlain(text)
                && !QueryWords.RESERVED.contains(text)
                && QueryWords.filterEnd(text, 0) < 0;
        out.append(plain ? text : quoted(text));
      }
    }
  }

  private void addPart(Query part, boolean parentheses) {
    out.append(parentheses ? "(" : "");
    add(part);
    out.append(parentheses ? ")" : "");
  }

  private void filter(String name, String value, Set<String> reserved) {
    boolean plain = isPlain(value) && !reserved.contains(value);
    out.append(name).append(':').append(plain ? value : quoted(value));
  }

  private static boolean isPlain(String text) {
    // After `<` or `>`, a value that starts with `=` would make another operator.
    return !text.isEmpty()
        && text.charAt(0) != '='
        && text.chars().noneMatch(c -> QueryWords.endsWord((char) c));
  }

  private static String quoted(String text) {
    return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }
}
