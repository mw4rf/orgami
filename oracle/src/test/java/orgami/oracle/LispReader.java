package orgami.oracle;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the few Lisp forms that the oracle files contain: lists, dotted pairs, strings, integers
 * and symbols. Anything else is an error.
 *
 * <p>A list becomes a {@link List}, a string a {@link String}, an integer a {@link Long}, a symbol
 * a {@link Symbol}. The dot of a pair is read as a symbol named {@code .}, since no test needs
 * more.
 */
final class LispReader {
  /** A Lisp symbol; {@code nil} is one, not an empty list. */
  record Symbol(String name) {}

  private static final String DELIMITERS = "()\";'` \t\n";

  private final String text;
  private int position;

  private LispReader(String text) {
    this.text = text;
  }

  /** Returns the only form of {@code text}. */
  static Object read(String text) {
    LispReader reader = new LispReader(text);
    Object form = reader.form();
    reader.skipBlanks();
    if (reader.position < text.length()) {
      throw reader.failure("text after the form");
    }
    return form;
  }

  private Object form() {
    skipBlanks();
    if (position >= text.length()) {
      throw failure("unexpected end");
    }
    return switch (text.charAt(position)) {
      case '(' -> list();
      case '"' -> string();
      default -> atom();
    };
  }

  private List<Object> list() {
    position++;
    List<Object> elements = new ArrayList<>();
    skipBlanks();
    while (position < text.length() && text.charAt(position) != ')') {
      elements.add(form());
      skipBlanks();
    }
    if (position >= text.length()) {
      throw failure("unterminated list");
    }
    position++;
    return List.copyOf(elements);
  }

  private String string() {
    StringBuilder content = new StringBuilder();
    for (position++; position < text.length(); position++) {
      char c = text.charAt(position);
      if (c == '"') {
        position++;
        return content.toString();
      }
      if (c != '\\') {
        content.append(c);
        continue;
      }
      position++;
      char escaped = position < text.length() ? text.charAt(position) : 0;
      content.append(
          switch (escaped) {
            case '"', '\\' -> escaped;
            case 'n' -> '\n';
            case 't' -> '\t';
            default -> throw failure("unsupported escape");
          });
    }
    throw failure("unterminated string");
  }

  private Object atom() {
    int start = position;
    while (position < text.length() && DELIMITERS.indexOf(text.charAt(position)) < 0) {
      position++;
    }
    String name = text.substring(start, position);
    if (name.isEmpty()) {
      throw failure("unsupported syntax");
    }
    return name.matches("-?[0-9]+") ? (Object) Long.valueOf(name) : new Symbol(name);
  }

  private void skipBlanks() {
    while (position < text.length()) {
      char c = text.charAt(position);
      if (c == ';') {
        int end = text.indexOf('\n', position);
        position = end < 0 ? text.length() : end;
      } else if (" \t\n".indexOf(c) >= 0) {
        position++;
      } else {
        return;
      }
    }
  }

  private IllegalArgumentException failure(String message) {
    return new IllegalArgumentException("offset " + position + ": " + message);
  }
}
