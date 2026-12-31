package orgami.orgcore.edit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * The difference between two texts down to the words inside a changed line, for display. Nothing is
 * ever checked with it: the gate does not use it.
 *
 * <p>Lines are compared first, then in each stretch of changed lines the words and what is between
 * them. A few letters that happen to be the same between two changes are not told apart, and lines
 * that have little in common are one change.
 *
 * <p>Invariant: taking the {@code after} spans out of the new text and putting the {@code before}
 * spans of the old one in their places gives the old text. No change cuts a character of two UTF-16
 * units, a letter from its marks, nor {@code \r\n}, provided that the ranges compared do not.
 *
 * <p>The time is limited: beyond a number of differences a stretch of lines is one change, and
 * lines that are in both texts may be told as changed.
 *
 * @param changes in text order; two of them never touch
 * @param passages the number of stretches of changed lines, 0 if the texts are equal
 */
public record WordDiff(List<Change> changes, int passages) {
  /** Differences between lines after which what was found is kept and the search goes on behind. */
  private static final int LINES_STEP = 400;

  /** Differences between words above which a stretch of lines is replaced. */
  private static final int MAX_WORDS = 600;

  /**
   * What stands in place of what.
   *
   * @param before in the old text; empty for an addition
   * @param after in the new text; empty for a removal, at the place where the text stood
   */
  public record Change(Span before, Span after) {
    public Change {
      if (before.isEmpty() && after.isEmpty()) {
        throw new IllegalArgumentException("a change of nothing");
      }
    }
  }

  public WordDiff {
    changes = List.copyOf(changes);
  }

  public static WordDiff between(SourceText before, SourceText after) {
    return between(before, new Span(0, before.length()), after, new Span(0, after.length()));
  }

  /** Compares a part of a text with a part of another; the changes have offsets of the texts. */
  public static WordDiff between(SourceText before, Span old, SourceText after, Span now) {
    if (old.length() == now.length()
        && before.text().regionMatches(old.start(), after.text(), now.start(), now.length())) {
      return new WordDiff(List.of(), 0);
    }
    int[] oldLines = lineBounds(before, old);
    int[] nowLines = lineBounds(after, now);
    Map<String, Integer> known = new HashMap<>();
    int[] matches =
        Alignment.stepwise(
            numbers(known, before.text(), oldLines),
            numbers(known, after.text(), nowLines),
            LINES_STEP);
    List<Change> changes = new ArrayList<>();
    int passages = 0;
    for (Change lines : gaps(matches, oldLines, nowLines)) {
      passages++;
      changes.addAll(words(before.text(), after.text(), lines));
    }
    return new WordDiff(changes, passages);
  }

  /** The offsets where the lines of a part start, then its end. */
  private static int[] lineBounds(SourceText source, Span part) {
    if (part.isEmpty()) {
      return new int[] {part.start()};
    }
    int first = source.positionAt(part.start()).line();
    int last = source.positionAt(part.end() - 1).line();
    int[] bounds = new int[last - first + 2];
    for (int line = first; line <= last; line++) {
      bounds[line - first] = Math.max(part.start(), source.lineStart(line));
    }
    bounds[bounds.length - 1] = part.end();
    return bounds;
  }

  /** Gives the same number to the same pieces. */
  private static int[] numbers(Map<String, Integer> known, String text, int[] bounds) {
    int[] numbers = new int[bounds.length - 1];
    for (int i = 0; i < numbers.length; i++) {
      Integer next = known.size();
      Integer old = known.putIfAbsent(text.substring(bounds[i], bounds[i + 1]), next);
      numbers[i] = old == null ? next : old;
    }
    return numbers;
  }

  /** Returns what is between the pieces that match. */
  private static List<Change> gaps(int[] matches, int[] old, int[] now) {
    List<Change> gaps = new ArrayList<>();
    int row = 0;
    int column = 0;
    for (int i = 0; i <= matches.length; i++) {
      if (i < matches.length && matches[i] < 0) {
        continue;
      }
      int match = i < matches.length ? matches[i] : now.length - 1;
      if (row < i || column < match) {
        gaps.add(new Change(new Span(old[row], old[i]), new Span(now[column], now[match])));
      }
      row = i + 1;
      column = match + 1;
    }
    return gaps;
  }

  /** Splits a change of lines into those of its words. */
  private static List<Change> words(String before, String after, Change lines) {
    if (lines.before().isEmpty() || lines.after().isEmpty()) {
      return List.of(lines);
    }
    int[] old = wordBounds(before, lines.before());
    int[] now = wordBounds(after, lines.after());
    Map<String, Integer> known = new HashMap<>();
    int[] oldPieces = numbers(known, before, old);
    int[] nowPieces = numbers(known, after, now);
    int[] oldWords = notBlank(before, old);
    int[] nowWords = notBlank(after, now);
    Optional<int[]> found =
        Alignment.within(at(oldPieces, oldWords), at(nowPieces, nowWords), MAX_WORDS);
    if (found.isEmpty()) {
      return List.of(lines);
    }
    int[] matches = new int[oldPieces.length];
    Arrays.fill(matches, -1);
    int kept = 0;
    for (int i = 0; i < oldWords.length; i++) {
      int match = found.get()[i];
      if (match >= 0) {
        matches[oldWords[i]] = nowWords[match];
        kept += isWord(before.codePointAt(old[oldWords[i]])) ? 1 : 0;
      }
    }
    if (kept * 4 < Math.min(count(before, old, oldWords), count(after, now, nowWords))) {
      return List.of(lines);
    }
    matchBlanks(matches, oldPieces, nowPieces);
    return withoutCrumbs(before, after, gaps(matches, old, now));
  }

  /**
   * Matches the equal pieces at the start and at the end of each stretch without a match. The
   * blanks are compared so, and not with the words, or a space that moved would cost a word.
   */
  private static void matchBlanks(int[] matches, int[] old, int[] now) {
    int row = 0;
    int column = 0;
    for (int i = 0; i <= old.length; i++) {
      if (i < old.length && matches[i] < 0) {
        continue;
      }
      int match = i < old.length ? matches[i] : now.length;
      int rowEnd = i;
      int columnEnd = match;
      while (row < rowEnd && column < columnEnd && old[row] == now[column]) {
        matches[row++] = column++;
      }
      while (row < rowEnd && column < columnEnd && old[rowEnd - 1] == now[columnEnd - 1]) {
        matches[--rowEnd] = --columnEnd;
      }
      row = i + 1;
      column = match + 1;
    }
  }

  /** Returns the places of the pieces that are words or signs. */
  private static int[] notBlank(String text, int[] bounds) {
    return IntStream.range(0, bounds.length - 1)
        .filter(i -> !isBlank(text.charAt(bounds[i])))
        .toArray();
  }

  private static int[] at(int[] pieces, int[] places) {
    return Arrays.stream(places).map(place -> pieces[place]).toArray();
  }

  private static int count(String text, int[] bounds, int[] places) {
    return (int)
        Arrays.stream(places).filter(place -> isWord(text.codePointAt(bounds[place]))).count();
  }

  private static boolean isBlank(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r';
  }

  /**
   * Joins two changes of one line when what is between them is not longer than either: a space or a
   * short word that is the same by chance.
   */
  private static List<Change> withoutCrumbs(String before, String after, List<Change> changes) {
    List<Change> result = new ArrayList<>();
    for (Change change : changes) {
      if (!result.isEmpty()) {
        Change last = result.getLast();
        int start = last.after().end();
        int end = change.after().start();
        int left = Math.max(lengthBack(before, last.before()), lengthBack(after, last.after()));
        int right =
            Math.max(lengthForward(before, change.before()), lengthForward(after, change.after()));
        if (end - start <= Math.min(left, right) && !hasNewline(after, start, end)) {
          result.removeLast();
          result.add(
              new Change(
                  new Span(last.before().start(), change.before().end()),
                  new Span(last.after().start(), change.after().end())));
          continue;
        }
      }
      result.add(change);
    }
    return result;
  }

  private static boolean hasNewline(String text, int start, int end) {
    int newline = text.indexOf('\n', start);
    return newline >= 0 && newline < end;
  }

  /** The length of the end of a span that is on one line. */
  private static int lengthBack(String text, Span span) {
    int start = span.end();
    while (start > span.start() && text.charAt(start - 1) != '\n') {
      start--;
    }
    return span.end() - start;
  }

  /** The length of the start of a span that is on one line. */
  private static int lengthForward(String text, Span span) {
    int end = span.start();
    while (end < span.end() && text.charAt(end) != '\n') {
      end++;
    }
    return end - span.start();
  }

  /** The offsets where the words, the blanks and the signs of a part start, then its end. */
  private static int[] wordBounds(String text, Span part) {
    int[] bounds = new int[16];
    int count = 0;
    int at = part.start();
    while (at < part.end()) {
      if (count + 1 == bounds.length) {
        bounds = Arrays.copyOf(bounds, bounds.length * 2);
      }
      bounds[count++] = at;
      at = wordEnd(text, at, part.end());
    }
    bounds[count] = part.end();
    return Arrays.copyOf(bounds, count + 1);
  }

  private static int wordEnd(String text, int start, int limit) {
    int first = text.codePointAt(start);
    int at = Math.min(limit, start + Character.charCount(first));
    if (first == '\r' && at < limit && text.charAt(at) == '\n') {
      return at + 1;
    }
    boolean blank = first == ' ' || first == '\t';
    while (at < limit) {
      int next = text.codePointAt(at);
      boolean same = blank ? next == ' ' || next == '\t' : isLetter(first) && isLetter(next);
      if (!same && (first == '\n' || !isMark(next))) {
        break;
      }
      at = Math.min(limit, at + Character.charCount(next));
    }
    return at;
  }

  /** Whether a piece that starts so is a word; in a script without spaces each sign is one. */
  private static boolean isWord(int c) {
    return isLetter(c) || Character.isIdeographic(c);
  }

  private static boolean isLetter(int c) {
    return Character.isLetterOrDigit(c) && !Character.isIdeographic(c);
  }

  private static boolean isMark(int c) {
    return switch (Character.getType(c)) {
      case Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK ->
          true;
      default -> false;
    };
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "WordDiff[changes=" + changes.size() + ", passages=" + passages + "]";
  }
}
