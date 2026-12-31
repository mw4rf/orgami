package orgami.engine.sync;

import java.util.Optional;

/**
 * The words that the user gives to a version, which become the subject of its commit: one line, not
 * empty, not longer than {@link #MAX}. Whatever they are, they are words: {@code --amend} is a name
 * like another.
 *
 * <p>They are text of the user: shown in the window, never written in a log, a state or a report.
 *
 * @param words as {@link #trimmed} gives them
 */
public record VersionName(String words) {
  /** The most characters of a name, each letter with an accent of its own counted apart. */
  public static final int MAX = 72;

  /** Why words are no name of a version. */
  public enum Refusal {
    /** There is nothing to be seen. */
    EMPTY,
    TOO_LONG,
    /** The message of a commit that nobody named could be the same: see {@link VersionNames}. */
    LOOKS_MADE
  }

  /**
   * @throws IllegalArgumentException if {@link #refusal} has a reason, or if the words are not
   *     trimmed
   */
  public VersionName {
    if (refusal(words).isPresent() || !trimmed(words).equals(words)) {
      throw new IllegalArgumentException("not a name of a version");
    }
  }

  /** Makes one line of what was typed or pasted, without the space around it. */
  public static String trimmed(String typed) {
    StringBuilder line = new StringBuilder();
    typed
        .codePoints()
        .map(point -> isBreak(point) ? ' ' : point)
        .dropWhile(VersionName::isSpace)
        .forEach(line::appendCodePoint);
    int end = line.length();
    while (end > 0 && isSpace(line.codePointBefore(end))) {
      end -= Character.charCount(line.codePointBefore(end));
    }
    return line.substring(0, end);
  }

  /** Why what was typed is no name, looking at nothing else; empty if it is one. */
  public static Optional<Refusal> refusal(String typed) {
    String words = trimmed(typed);
    if (words.codePoints().allMatch(VersionName::isUnseen)) {
      return Optional.of(Refusal.EMPTY);
    }
    return words.codePointCount(0, words.length()) > MAX
        ? Optional.of(Refusal.TOO_LONG)
        : Optional.empty();
  }

  /** The control characters, and what ends a line or a paragraph. */
  private static boolean isBreak(int point) {
    return switch (Character.getType(point)) {
      case Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true;
      default -> false;
    };
  }

  /** The space that does not break included, which {@link String#strip} leaves. */
  private static boolean isSpace(int point) {
    return Character.isWhitespace(point) || Character.isSpaceChar(point);
  }

  private static boolean isUnseen(int point) {
    return isSpace(point) || Character.getType(point) == Character.FORMAT;
  }

  /** Without the words. */
  @Override
  public String toString() {
    return "VersionName[]";
  }
}
