package orgami.engine.notes;

import java.text.Normalizer;
import java.util.Locale;

/**
 * The slug that org-roam makes of a title ({@code org-roam-node-slugify} of org-roam-node.el): some
 * combining marks go, from whatever letter has them, and what is not alphanumeric becomes {@code
 * _}.
 */
final class RoamSlug {
  /** The marks that org-roam removes; it keeps the others. */
  private static final String MARKS =
      "\u0300\u0301\u0302\u0303\u0304\u0306\u0307\u0308\u0309\u030A\u030B\u030C\u031B\u0323"
          + "\u0324\u0325\u0327\u032D\u032E\u0330\u0331";

  private RoamSlug() {}

  /** Returns the slug, whatever its length; empty if nothing of the title is alphanumeric. */
  static String of(String title) {
    StringBuilder bare = new StringBuilder();
    Normalizer.normalize(title, Normalizer.Form.NFD)
        .codePoints()
        .filter(c -> MARKS.indexOf(c) < 0)
        .forEach(bare::appendCodePoint);
    StringBuilder slug = new StringBuilder();
    Normalizer.normalize(bare, Normalizer.Form.NFC)
        .codePoints()
        .map(c -> isAlphanumeric(c) ? c : '_')
        .forEach(slug::appendCodePoint);
    return slug.toString().replaceAll("_+", "_").replaceAll("^_|_$", "").toLowerCase(Locale.ROOT);
  }

  /** As {@code [[:alnum:]]} of Emacs, to which marks and Roman numerals belong. */
  private static boolean isAlphanumeric(int c) {
    return Character.isLetterOrDigit(c)
        || switch (Character.getType(c)) {
          case Character.NON_SPACING_MARK,
              Character.COMBINING_SPACING_MARK,
              Character.ENCLOSING_MARK,
              Character.LETTER_NUMBER ->
              true;
          default -> false;
        };
  }
}
