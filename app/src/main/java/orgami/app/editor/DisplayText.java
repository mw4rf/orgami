package orgami.app.editor;

/**
 * The characters shown for those of the document: the same number of them, so that columns are the
 * same. Control characters and lone surrogates, which JavaFX would break lines at or not draw, are
 * shown by a sign.
 */
final class DisplayText {
  private DisplayText() {}

  static String of(String text) {
    for (int i = 0; i < text.length(); i++) {
      if (shown(text, i) != text.charAt(i)) {
        char[] result = new char[text.length()];
        for (int at = 0; at < result.length; at++) {
          result[at] = shown(text, at);
        }
        return new String(result);
      }
    }
    return text;
  }

  private static char shown(String text, int at) {
    char c = text.charAt(at);
    if (c >= ' ' && c < 0x7f || c == '\t') {
      return c;
    }
    if (c < ' ') {
      return (char) (0x2400 + c); // the picture of the control character
    }
    if (c == 0x7f) {
      return '\u2421';
    }
    if (c < 0xa0 || c == '\u2028' || c == '\u2029' || isLoneSurrogate(text, at)) {
      return '\ufffd';
    }
    return c;
  }

  private static boolean isLoneSurrogate(String text, int at) {
    char c = text.charAt(at);
    if (Character.isHighSurrogate(c)) {
      return at + 1 == text.length() || !Character.isLowSurrogate(text.charAt(at + 1));
    }
    return Character.isLowSurrogate(c)
        && (at == 0 || !Character.isHighSurrogate(text.charAt(at - 1)));
  }
}
