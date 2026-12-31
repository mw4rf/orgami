package orgami.app.editor.keys;

import java.util.Optional;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.engine.preferences.EditorPreferences.SearchCase;

/**
 * Finds a text inside the lines of a document, those of the folds included. Whether the letter case
 * counts is for the preferences to say. There are no regular expressions.
 */
final class Search {
  /**
   * A place found.
   *
   * @param wrapped whether the search went on from the other end of the document
   */
  record Match(TextPoint start, TextPoint end, boolean wrapped) {}

  private Search() {}

  /** The first match that starts at a place or after it, else the first of the document. */
  static Optional<Match> forward(
      TextDocument document, String text, TextPoint from, SearchCase letters) {
    int count = document.lineCount();
    for (int i = 0; i <= count; i++) {
      int line = (from.line() + i) % count;
      int start = indexOf(document.line(line), text, i == 0 ? from.column() : 0, letters);
      if (start >= 0) {
        boolean wrapped = from.line() + i >= count;
        return Optional.of(match(line, start, text, wrapped));
      }
    }
    return Optional.empty();
  }

  /** The last match that starts before a place, else the last of the document. */
  static Optional<Match> back(
      TextDocument document, String text, TextPoint before, SearchCase letters) {
    int count = document.lineCount();
    for (int i = 0; i <= count; i++) {
      int line = Math.floorMod(before.line() - i, count);
      int start =
          lastIndexOf(
              document.line(line), text, i == 0 ? before.column() - 1 : Integer.MAX_VALUE, letters);
      if (start >= 0) {
        return Optional.of(match(line, start, text, before.line() - i < 0));
      }
    }
    return Optional.empty();
  }

  private static Match match(int line, int start, String text, boolean wrapped) {
    return new Match(
        new TextPoint(line, start), new TextPoint(line, start + text.length()), wrapped);
  }

  static boolean isAt(TextDocument document, String text, TextPoint place, SearchCase letters) {
    return document
        .line(place.line())
        .regionMatches(ignoresCase(text, letters), place.column(), text, 0, text.length());
  }

  private static boolean ignoresCase(String text, SearchCase letters) {
    return switch (letters) {
      case SMART -> text.codePoints().noneMatch(Character::isUpperCase);
      case IGNORE -> true;
      case EXACT -> false;
    };
  }

  private static int indexOf(String line, String text, int from, SearchCase letters) {
    boolean ignoreCase = ignoresCase(text, letters);
    for (int at = from; at <= line.length() - text.length(); at++) {
      if (line.regionMatches(ignoreCase, at, text, 0, text.length())) {
        return at;
      }
    }
    return -1;
  }

  private static int lastIndexOf(String line, String text, int from, SearchCase letters) {
    boolean ignoreCase = ignoresCase(text, letters);
    for (int at = Math.min(from, line.length() - text.length()); at >= 0; at--) {
      if (line.regionMatches(ignoreCase, at, text, 0, text.length())) {
        return at;
      }
    }
    return -1;
  }
}
