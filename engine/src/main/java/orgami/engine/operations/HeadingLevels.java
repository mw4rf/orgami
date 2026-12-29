package orgami.engine.operations;

import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.FileKeyword;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Trees;

/**
 * The levels that new headings get. A file with {@code #+STARTUP: odd} only has odd numbers of
 * stars (oracle {@code heading-odd-levels}, {@code capture-datetree-odd-levels}).
 *
 * @param odd whether the file is one
 */
record HeadingLevels(boolean odd) {
  static HeadingLevels of(Document document) {
    SourceText source = document.source();
    boolean odd = false;
    for (KeywordLine line : Trees.all(document, KeywordLine.class)) {
      if (line.key().flatMap(key -> FileKeyword.of(source.text(key))).orElse(null)
          == FileKeyword.STARTUP) {
        for (String word : words(line.value().map(source::text).orElse(""))) {
          odd = word.equalsIgnoreCase("odd") || odd && !word.equalsIgnoreCase("oddeven");
        }
      }
    }
    return new HeadingLevels(odd);
  }

  private static String[] words(String line) {
    StringBuilder text = new StringBuilder();
    line.chars().forEach(c -> text.append(OrgCharacters.isWhitespace((char) c) ? ' ' : (char) c));
    return text.toString().split(" ");
  }

  /** Returns the number of stars of a child, as {@code org-get-valid-level}. */
  int below(int stars) {
    return odd ? 1 + 2 * ((stars + 1) / 2) : stars + 1;
  }

  /** Returns the number of stars of a heading of a date tree, which counts levels, not stars. */
  int stars(int level) {
    return odd ? 2 * level - 1 : level;
  }
}
