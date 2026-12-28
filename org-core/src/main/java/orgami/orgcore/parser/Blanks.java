package orgami.orgcore.parser;

import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;

/**
 * Spaces and tabs, the only characters that Org skips inside a line. A no-break space is ordinary
 * text.
 */
final class Blanks {
  private Blanks() {}

  static boolean isBlank(char c) {
    return OrgCharacters.isBlank(c);
  }

  /** Returns the first offset from {@code from} that is not blank, or {@code end}. */
  static int skip(SourceText source, int from, int end) {
    int at = from;
    while (at < end && isBlank(source.charAt(at))) {
      at++;
    }
    return at;
  }

  /** Returns the smallest offset, not before {@code start}, from which all is blank to the end. */
  static int skipBack(SourceText source, int start, int end) {
    int at = end;
    while (at > start && isBlank(source.charAt(at - 1))) {
      at--;
    }
    return at;
  }
}
