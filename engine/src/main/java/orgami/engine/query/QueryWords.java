package orgami.engine.query;

import java.util.Set;

/** The words of the language (plan/UI.md §4). They are in lower case, and letter case matters. */
final class QueryWords {
  static final String AND = "and";
  static final String OR = "or";
  static final String NOT = "not";
  static final String DONE = "done";
  static final String PROJECT = "project";
  static final String STUCK = "stuck";
  static final String BLOCKED = "blocked";
  static final String ANY = "any";
  static final String NONE = "none";
  static final String ACTIVE = "active";
  static final String RANGE = "..";

  static final String KEYWORD = "todo";
  static final String TAG = "tag";
  static final String CATEGORY = "cat";
  static final String PRIORITY = "prio";
  static final String LEVEL = "level";
  static final String PROPERTY = "prop";
  static final String FILE = "file";

  /** What a bare word cannot be when it stands for a text. */
  static final Set<String> RESERVED = Set.of(AND, OR, NOT, DONE, PROJECT, STUCK, BLOCKED);

  /** What a bare value of {@link #KEYWORD} cannot be when it stands for a keyword. */
  static final Set<String> STATES = Set.of(ANY, NONE, ACTIVE, DONE);

  /** The characters that start a comparison after the name of a property. */
  static final String OPERATORS = "=<>~!";

  private QueryWords() {}

  static boolean isSpace(char c) {
    return Character.isWhitespace(c) || Character.isSpaceChar(c);
  }

  /** Returns whether a character ends a bare word. */
  static boolean endsWord(char c) {
    return isSpace(c) || c == '(' || c == ')' || c == '"';
  }

  /** Returns the offset of the colon if a text has the name of a filter at an offset, else -1. */
  static int filterEnd(String text, int start) {
    int at = start;
    while (at < text.length() && isLetter(text.charAt(at))) {
      at++;
    }
    return at > start && at < text.length() && text.charAt(at) == ':' ? at : -1;
  }

  private static boolean isLetter(char c) {
    return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
  }
}
