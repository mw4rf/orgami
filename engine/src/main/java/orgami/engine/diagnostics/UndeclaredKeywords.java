package orgami.engine.diagnostics;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.HeadlineLine;

/**
 * Finds the words that are probably task keywords and are declared nowhere: the first word of a
 * headline, in capitals, with at least three letters, on two headlines of the workspace or more.
 * Nothing treats them as keywords (DEC-009). The preferences can say that a word is none, which
 * dismisses it.
 */
public final class UndeclaredKeywords {
  private static final int FEWEST_LETTERS = 3;
  private static final int FEWEST_HEADLINES = 2;

  private UndeclaredKeywords() {}

  /**
   * Returns the words of one file that could be reported, with their places in text order. Whether
   * they are depends on the other files.
   *
   * @param dismissed the words that are not to be reported, as written in the headlines
   */
  public static Map<String, List<Diagnostic>> candidates(
      FileOutline outline, Collection<String> dismissed) {
    SourceText source = outline.file().document().source();
    Map<String, List<Diagnostic>> found = new TreeMap<>();
    for (EntryInfo entry : outline.entries()) {
      firstWord(entry.entry().headline(), source)
          .filter(word -> looksLikeKeyword(source.text(word)))
          .filter(word -> !dismissed.contains(source.text(word)))
          .ifPresent(word ->
              found
                  .computeIfAbsent(source.text(word), _ -> new ArrayList<>())
                  .add(Diagnostic.at(Kind.PROBABLE_KEYWORD, outline.file(), word)));
    }
    return found;
  }

  /**
   * Returns the words to report, sorted, with their places.
   *
   * @param files what {@link #candidates} found in each file
   */
  public static Map<String, List<Diagnostic>> repeated(
      Collection<Map<String, List<Diagnostic>>> files) {
    Map<String, List<Diagnostic>> all = new TreeMap<>();
    for (Map<String, List<Diagnostic>> file : files) {
      file.forEach(
          (word, places) -> all.computeIfAbsent(word, _ -> new ArrayList<>()).addAll(places));
    }
    all.values().removeIf(places -> places.size() < FEWEST_HEADLINES);
    return all;
  }

  /** Returns the word where a keyword would be; nothing if something else is there. */
  private static Optional<Span> firstWord(HeadlineLine headline, SourceText source) {
    if (headline.keyword().isPresent()
        || headline.priorityIsFirst()
        || headline.commentKeyword().isPresent() && headline.commentInTitle().isEmpty()) {
      return Optional.empty();
    }
    return headline
        .title()
        .map(title -> {
          int end = source.text().indexOf(' ', title.start(), title.end());
          return end < 0 ? title : new Span(title.start(), end);
        });
  }

  private static boolean looksLikeKeyword(String word) {
    int letters = 0;
    for (int i = 0; i < word.length(); i += Character.charCount(word.codePointAt(i))) {
      int c = word.codePointAt(i);
      if (Character.isUpperCase(c)) {
        letters++;
      } else if (c != '-' && c != '_' && !Character.isDigit(c)) {
        return false;
      }
    }
    return letters >= FEWEST_LETTERS;
  }
}
