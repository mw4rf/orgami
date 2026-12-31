package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import orgami.app.model.TypeAhead;

/**
 * A text in which words are looked for without regard to letter case and accents, and that knows
 * where they are in it as it is written. Immutable.
 *
 * @param text as it is shown
 * @param folded the same without accents, in lower case
 * @param places for each character of the folded text, that of the text which it comes from
 */
record FoldedText(String text, String folded, List<Integer> places) {
  /** A part of a text. */
  record Range(int start, int end) {}

  static FoldedText of(String text) {
    StringBuilder folded = new StringBuilder();
    List<Integer> places = new ArrayList<>();
    for (int at = 0; at < text.length(); ) {
      int next = at + Character.charCount(text.codePointAt(at));
      String letter = fold(text.substring(at, next));
      for (int i = 0; i < letter.length(); i++) {
        places.add(at);
      }
      folded.append(letter);
      at = next;
    }
    return new FoldedText(text, folded.toString(), List.copyOf(places));
  }

  /** Returns the words of what is typed, as they are looked for. */
  static List<String> words(String typed) {
    return Stream.of(fold(typed).split("[\\s\\u00a0\\u202f]+"))
        .filter(word -> !word.isEmpty())
        .distinct()
        .toList();
  }

  private static String fold(String text) {
    return TypeAhead.folded(text.replace('’', '\'').replace("œ", "oe").replace("Œ", "oe"));
  }

  boolean has(String word) {
    return folded.contains(word);
  }

  boolean hasAll(List<String> words) {
    return words.stream().allMatch(this::has);
  }

  /** Returns where the words are, in order; those that touch are one part. */
  List<Range> ranges(List<String> words) {
    boolean[] found = new boolean[text.length()];
    for (String word : words) {
      for (int at = folded.indexOf(word); at >= 0; at = folded.indexOf(word, at + 1)) {
        int end = at + word.length();
        int last = end < places.size() ? places.get(end) : text.length();
        // The end of a letter that is folded into two, such as œ.
        last = Math.max(last, places.get(end - 1) + 1);
        for (int i = places.get(at); i < last; i++) {
          found[i] = true;
        }
      }
    }
    List<Range> ranges = new ArrayList<>();
    for (int i = 0; i < found.length; i++) {
      if (found[i]) {
        int start = i;
        while (i < found.length && found[i]) {
          i++;
        }
        ranges.add(new Range(start, i));
      }
    }
    return ranges;
  }

  /**
   * Returns a part of about a size with the first of the words in it, with dots where it is cut.
   */
  String around(List<String> words, int size) {
    if (text.length() <= size) {
      return text;
    }
    int first =
        words.stream()
            .mapToInt(folded::indexOf)
            .filter(at -> at >= 0)
            .map(places::get)
            .min()
            .orElse(0);
    int start = Math.clamp(first - size / 3, 0, text.length() - size);
    int end = start + size;
    if (start > 0) {
      int space = text.indexOf(' ', start);
      start = space >= 0 && space < first ? space + 1 : first;
    }
    if (end < text.length()) {
      int space = text.lastIndexOf(' ', end);
      end = space > first ? space : end;
    }
    return (start > 0 ? "…" : "") + text.substring(start, end) + (end < text.length() ? "…" : "");
  }
}
