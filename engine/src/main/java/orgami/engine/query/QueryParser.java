package orgami.engine.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.query.QueryError.Kind;

/**
 * Reads a text of the search language (plan/UI.md §4). Total: any text gives a query or a
 * positioned error.
 *
 * <pre>
 * query      = and { "or" and }
 * and        = part { [ "and" ] part }
 * part       = "not" part | "(" query ")" | "done" | "project" | "stuck" | "blocked"
 *            | filter | text
 * filter     = "todo:" ( "any" | "none" | "active" | "done" | value )
 *            | "tag:" value | "cat:" value | "file:" value
 *            | "prio:" [ "=" | "!=" | "&lt;" | "&lt;=" | "&gt;" | "&gt;=" ] priority
 *            | "level:" [ "=" | "!=" | "&lt;" | "&lt;=" | "&gt;" | "&gt;=" ] digits
 *            | "prop:" value [ ( "=" | "!=" | "&lt;" | "&lt;=" | "&gt;" | "&gt;=" | "~" ) value ]
 *            | ( "sched:" | "dead:" | "closed:" | "date:" ) dates
 * dates      = "any" | "none" | date | [ date ] ".." [ date ] | ( "&lt;" | "&lt;=" | "&gt;" | "&gt;=" ) date
 * date       = "today" | "tomorrow" | "yesterday" | ( "+" | "-" ) digits ( "d" | "w" | "m" | "y" )
 *            | ( "this" | "last" | "next" ) "-" ( "week" | "month" | "year" )
 *            | YYYY | YYYY-MM | YYYY-MM-DD
 * text,value = a word without space, parenthesis or quote, or a text between double quotes in which
 *              a backslash protects a quote or a backslash
 * </pre>
 *
 * <p>Between quotes nothing is a word of the language: {@code "done"} is a text and {@code
 * todo:"any"} a keyword.
 */
public final class QueryParser {
  /** How many parentheses and {@code not} may contain one another. */
  public static final int MAX_DEPTH = 100;

  private static final List<Comparison> LONGEST_FIRST =
      List.of(
          Comparison.NOT_EQUAL,
          Comparison.AT_MOST,
          Comparison.AT_LEAST,
          Comparison.EQUAL,
          Comparison.LESS,
          Comparison.GREATER,
          Comparison.CONTAINS);

  private final String text;
  private final List<TypedProperty> properties;

  /** Whether the text says what a project is. */
  private final boolean ofProjects;

  private int at;
  private int depth;

  private QueryParser(String text, List<TypedProperty> properties, boolean ofProjects) {
    this.text = text;
    this.properties = properties;
    this.ofProjects = ofProjects;
  }

  /**
   * Reads a query.
   *
   * @param properties the properties that the preferences declare, whose types the values must
   *     match
   */
  public static ParsedQuery parse(String text, List<TypedProperty> properties) {
    return parse(text, properties, false);
  }

  /** Reads the query that selects the projects, in which {@code project} has no meaning yet. */
  public static ParsedQuery parseProjects(String text, List<TypedProperty> properties) {
    return parse(text, properties, true);
  }

  private static ParsedQuery parse(
      String text, List<TypedProperty> properties, boolean ofProjects) {
    try {
      return new ParsedQuery.Valid(new QueryParser(text, properties, ofProjects).parse());
    } catch (Failure failure) {
      return new ParsedQuery.Invalid(failure.error);
    }
  }

  /** Ends the reading; it never leaves this class. */
  private static final class Failure extends Exception {
    private static final long serialVersionUID = 1;

    private final transient QueryError error;

    private Failure(Kind kind, int start, int end) {
      super(kind.key(), null, false, false);
      this.error = new QueryError(kind, start, end - start);
    }
  }

  private Query parse() throws Failure {
    skipSpace();
    if (at == text.length()) {
      throw new Failure(Kind.EMPTY, 0, text.length());
    }
    Query query = or();
    if (at < text.length()) {
      throw new Failure(Kind.UNEXPECTED_PARENTHESIS, at, at + 1);
    }
    return query;
  }

  /** Reads up to the end or to a parenthesis that this query did not open. */
  private Query or() throws Failure {
    List<Query> parts = new ArrayList<>();
    parts.add(and());
    while (takeWord(QueryWords.OR)) {
      parts.add(and());
    }
    return parts.size() == 1 ? parts.getFirst() : new Query.Or(parts);
  }

  private Query and() throws Failure {
    List<Query> parts = new ArrayList<>();
    do {
      parts.add(part());
    } while (takeWord(QueryWords.AND) || startsPart());
    return parts.size() == 1 ? parts.getFirst() : new Query.And(parts);
  }

  private boolean startsPart() {
    return at < text.length() && text.charAt(at) != ')' && !word().equals(QueryWords.OR);
  }

  private Query part() throws Failure {
    int start = at;
    if (takeWord(QueryWords.NOT)) {
      deeper(start, QueryWords.NOT.length());
      Query part = part();
      depth--;
      return new Query.Not(part);
    }
    if (start == text.length()) {
      throw new Failure(Kind.EXPECTED_CONDITION, start, start);
    }
    Query part =
        switch (text.charAt(start)) {
          case '(' -> parentheses();
          case ')' ->
              throw new Failure(
                  depth == 0 ? Kind.UNEXPECTED_PARENTHESIS : Kind.EXPECTED_CONDITION,
                  start,
                  start + 1);
          case '"' -> new Query.Text(value(start));
          default -> filterOrText();
        };
    skipSpace();
    return part;
  }

  private Query parentheses() throws Failure {
    int start = at;
    deeper(start, 1);
    at++;
    skipSpace();
    Query query = or();
    if (at == text.length()) {
      throw new Failure(Kind.UNCLOSED_PARENTHESIS, start, start + 1);
    }
    at++;
    depth--;
    return query;
  }

  private void deeper(int start, int length) throws Failure {
    if (++depth > MAX_DEPTH) {
      throw new Failure(Kind.TOO_DEEP, start, start + length);
    }
  }

  private Query filterOrText() throws Failure {
    int start = at;
    int colon = QueryWords.filterEnd(text, start);
    if (colon < 0) {
      String word = word();
      if (word.equals(QueryWords.AND) || word.equals(QueryWords.OR)) {
        throw new Failure(Kind.EXPECTED_CONDITION, start, start + word.length());
      }
      takeWord();
      if (word.equals(QueryWords.DONE)) {
        return new Query.State(Query.State.Status.DONE);
      }
      Optional<Query.Condition> condition =
          Stream.of(Query.Condition.values()).filter(one -> one.word().equals(word)).findFirst();
      if (ofProjects && condition.filter(Projects::isAskedBy).isPresent()) {
        throw new Failure(Kind.PROJECT_IN_ITSELF, start, at);
      }
      return condition.<Query>map(one -> one).orElseGet(() -> new Query.Text(word));
    }
    at = colon + 1;
    String name = text.substring(start, colon);
    boolean quoted = at < text.length() && text.charAt(at) == '"';
    return switch (name) {
      case QueryWords.KEYWORD -> state(value(start), quoted);
      case QueryWords.TAG -> new Query.Tag(value(start));
      case QueryWords.CATEGORY -> new Query.Category(value(start));
      case QueryWords.FILE -> new Query.InFile(value(start));
      case QueryWords.PRIORITY -> priority(start);
      case QueryWords.LEVEL -> level(start);
      case QueryWords.PROPERTY -> property(start);
      default -> {
        Optional<DateField> field =
            Stream.of(DateField.values()).filter(f -> f.filter().equals(name)).findFirst();
        if (field.isEmpty()) {
          throw new Failure(Kind.UNKNOWN_FILTER, start, colon + 1);
        }
        yield new Query.Dated(field.get(), dates(start, quoted));
      }
    };
  }

  private static Query state(String value, boolean quoted) {
    return switch (quoted ? "" : value) {
      case QueryWords.ANY -> new Query.State(Query.State.Status.ANY);
      case QueryWords.NONE -> new Query.State(Query.State.Status.NONE);
      case QueryWords.ACTIVE -> new Query.State(Query.State.Status.ACTIVE);
      case QueryWords.DONE -> new Query.State(Query.State.Status.DONE);
      default -> new Query.Keyword(value);
    };
  }

  private DateTest dates(int start, boolean quoted) throws Failure {
    int valueStart = at;
    String value = value(start);
    Optional<DateTest> test = quoted ? Optional.empty() : DateTest.parse(value);
    return test.orElseThrow(() -> new Failure(Kind.INVALID_DATE, valueStart, at));
  }

  private Query priority(int start) throws Failure {
    Comparison comparison = takeComparison().orElse(Comparison.EQUAL);
    int valueStart = at;
    String value = value(start);
    if (comparison == Comparison.CONTAINS || !Query.Priority.isPriority(value)) {
      throw new Failure(Kind.INVALID_PRIORITY, valueStart, at);
    }
    return new Query.Priority(comparison, value);
  }

  private Query level(int start) throws Failure {
    Comparison comparison = takeComparison().orElse(Comparison.EQUAL);
    int valueStart = at;
    String value = value(start);
    if (comparison == Comparison.CONTAINS || !Query.Level.isLevel(value)) {
      throw new Failure(Kind.INVALID_LEVEL, valueStart, at);
    }
    return new Query.Level(comparison, Integer.parseInt(value));
  }

  private Query property(int start) throws Failure {
    String key;
    if (at < text.length() && text.charAt(at) == '"') {
      key = value(start);
    } else {
      int keyStart = at;
      while (at < text.length()
          && !QueryWords.endsWord(text.charAt(at))
          && QueryWords.OPERATORS.indexOf(text.charAt(at)) < 0) {
        at++;
      }
      key = text.substring(keyStart, at);
      if (key.isEmpty()) {
        throw new Failure(Kind.MISSING_VALUE, start, at);
      }
    }
    int comparisonStart = at;
    Optional<Comparison> comparison = takeComparison();
    if (comparison.isEmpty()) {
      if (at < text.length() && text.charAt(at) == '!') {
        throw new Failure(Kind.INVALID_COMPARISON, at, at + 1);
      }
      return new Query.Property(key, Optional.empty());
    }
    boolean emptyText = text.startsWith("\"\"", at);
    if (emptyText) {
      at += 2;
    }
    Query.ValueTest test = new Query.ValueTest(comparison.get(), emptyText ? "" : value(start));
    Optional<Kind> problem =
        PropertyTester.problem(PropertyDefinition.declaredType(properties, key), test);
    if (problem.isPresent()) {
      throw new Failure(problem.get(), comparisonStart, at);
    }
    return new Query.Property(key, Optional.of(test));
  }

  private Optional<Comparison> takeComparison() {
    for (Comparison comparison : LONGEST_FIRST) {
      if (text.startsWith(comparison.symbol(), at)) {
        at += comparison.symbol().length();
        return Optional.of(comparison);
      }
    }
    return Optional.empty();
  }

  /**
   * Takes a word or a quoted text, which must not be empty.
   *
   * @param start of what the value belongs to
   */
  private String value(int start) throws Failure {
    String value = at < text.length() && text.charAt(at) == '"' ? quoted() : takeWord();
    if (value.isEmpty()) {
      throw new Failure(Kind.MISSING_VALUE, start, at);
    }
    return value;
  }

  private String quoted() throws Failure {
    int start = at;
    StringBuilder value = new StringBuilder();
    int next = start + 1;
    while (next < text.length() && text.charAt(next) != '"') {
      if (text.charAt(next) == '\\' && next + 1 < text.length() && isProtected(next + 1)) {
        next++;
      }
      value.append(text.charAt(next++));
    }
    if (next == text.length()) {
      throw new Failure(Kind.UNCLOSED_QUOTE, start, next);
    }
    at = next + 1;
    return value.toString();
  }

  private boolean isProtected(int offset) {
    return text.charAt(offset) == '"' || text.charAt(offset) == '\\';
  }

  /** Returns the bare word at the current place, possibly empty, without taking it. */
  private String word() {
    int end = at;
    while (end < text.length() && !QueryWords.endsWord(text.charAt(end))) {
      end++;
    }
    return text.substring(at, end);
  }

  private String takeWord() {
    String word = word();
    at += word.length();
    return word;
  }

  /** Takes a word of the language and the space after it, if it is here. */
  private boolean takeWord(String expected) {
    if (!word().equals(expected)) {
      return false;
    }
    at += expected.length();
    skipSpace();
    return true;
  }

  private void skipSpace() {
    while (at < text.length() && QueryWords.isSpace(text.charAt(at))) {
      at++;
    }
  }
}
