package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A form of a {@code case.el}: lists, strings, integers and symbols, nothing else. A string is a
 * {@link String}, an integer a {@link Long}, a list a {@link List}, a symbol a {@link Symbol}.
 */
final class CaseForm {
  record Symbol(String name) {}

  private static final Symbol NIL = new Symbol("nil");

  private final String text;
  private int at;

  private CaseForm(String text) {
    this.text = text;
  }

  static List<?> read(String text) {
    CaseForm reader = new CaseForm(text);
    List<?> form = (List<?>) reader.form();
    reader.skipBlanks();
    if (reader.at != text.length()) {
      throw new IllegalArgumentException("text after the form");
    }
    return form;
  }

  /** Returns what follows a key, {@code nil} included. */
  static Optional<Object> written(List<?> form, String key) {
    int place = form.indexOf(new Symbol(key));
    return place < 0 ? Optional.empty() : Optional.of(form.get(place + 1));
  }

  /** Returns the value of a key, unless it is {@code nil}. */
  static Optional<Object> value(List<?> form, String key) {
    return written(form, key).filter(value -> !value.equals(NIL));
  }

  static Optional<String> string(List<?> form, String key) {
    return value(form, key).map(String.class::cast);
  }

  static List<?> list(List<?> form, String key) {
    return value(form, key).<List<?>>map(List.class::cast).orElse(List.of());
  }

  private Object form() {
    skipBlanks();
    char first = text.charAt(at);
    if (first == '(') {
      at++;
      List<Object> items = new ArrayList<>();
      for (skipBlanks(); text.charAt(at) != ')'; skipBlanks()) {
        items.add(form());
      }
      at++;
      return List.copyOf(items);
    }
    if (first == '"') {
      return string();
    }
    int start = at;
    while (at < text.length() && "()\";'` \t\n".indexOf(text.charAt(at)) < 0) {
      at++;
    }
    String word = text.substring(start, at);
    if (word.isEmpty()) {
      throw new IllegalArgumentException("offset " + at + ": unsupported syntax");
    }
    return word.matches("-?[0-9]+") ? (Object) Long.valueOf(word) : new Symbol(word);
  }

  private String string() {
    StringBuilder content = new StringBuilder();
    for (at++; text.charAt(at) != '"'; at++) {
      char c = text.charAt(at);
      if (c == '\\') {
        c =
            switch (text.charAt(++at)) {
              case 'n' -> '\n';
              case 't' -> '\t';
              case '"' -> '"';
              case '\\' -> '\\';
              default -> throw new IllegalArgumentException("offset " + at + ": escape");
            };
      }
      content.append(c);
    }
    at++;
    return content.toString();
  }

  private void skipBlanks() {
    while (at < text.length() && " \t\n;".indexOf(text.charAt(at)) >= 0) {
      if (text.charAt(at) == ';') {
        int end = text.indexOf('\n', at);
        at = end < 0 ? text.length() : end;
      } else {
        at++;
      }
    }
  }
}
