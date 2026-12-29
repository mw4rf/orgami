package orgami.engine.index;

import java.text.Normalizer;
import java.util.Locale;

/** Texts made alike for what looks for words, whoever typed them. */
public final class PlainText {
  private PlainText() {}

  /**
   * Returns a text in lower case, without the accents of its Latin letters, in composed form. The
   * marks of other scripts stay: they tell words apart.
   */
  public static String of(String text) {
    String lower = text.toLowerCase(Locale.ROOT);
    if (lower.chars().allMatch(c -> c < 0x80)) {
      return lower;
    }
    String parts = Normalizer.normalize(lower, Normalizer.Form.NFD);
    StringBuilder result = new StringBuilder(parts.length());
    boolean latin = false;
    for (int at = 0; at < parts.length(); ) {
      int c = parts.codePointAt(at);
      at += Character.charCount(c);
      boolean accent = c >= 0x300 && c <= 0x36F;
      if (!accent) {
        latin = Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN;
      }
      if (!accent || !latin) {
        result.appendCodePoint(c);
      }
    }
    return Normalizer.normalize(result, Normalizer.Form.NFC);
  }
}
