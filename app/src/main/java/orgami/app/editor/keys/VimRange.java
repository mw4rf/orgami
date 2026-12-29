package orgami.app.editor.keys;

import orgami.app.editor.text.TextPoint;

/**
 * What an operator of the Vim profile acts on.
 *
 * @param lines whether it is whole lines, from that of {@code start} to that of {@code end}
 */
record VimRange(TextPoint start, TextPoint end, boolean lines) {
  static VimRange characters(TextPoint start, TextPoint end) {
    return new VimRange(start, end, false);
  }

  static VimRange lines(int first, int last) {
    return new VimRange(new TextPoint(first, 0), new TextPoint(last, 0), true);
  }

  boolean isEmpty() {
    return !lines && start.equals(end);
  }
}
