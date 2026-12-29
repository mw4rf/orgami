package orgami.app.model;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.Facet;

/**
 * What the files use and the preferences do not say, for the user who has just chosen a folder.
 * Immutable.
 *
 * @param keywords words that look like task keywords, the most frequent first
 * @param tags tags that are not in the preferences, the most frequent first
 */
public record FirstLook(List<Word> keywords, List<Word> tags) {
  /** A word with the number of entries that have it. */
  public record Word(String text, int count) {
    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Word[count=" + count + "]";
    }
  }

  public static FirstLook of(SessionState state) {
    Background.requireBackground();
    Map<String, Integer> keywords = new HashMap<>();
    for (Diagnostic diagnostic : state.content().diagnostics()) {
      if (diagnostic.kind() == Diagnostic.Kind.PROBABLE_KEYWORD) {
        state
            .content()
            .outline(diagnostic.file())
            .map(file -> file.file().document().source().text(diagnostic.span()))
            .ifPresent(word -> keywords.merge(word, 1, Integer::sum));
      }
    }
    Map<String, Integer> tags = new HashMap<>(state.content().index().counts(Facet.OWN_TAG));
    Set<String> known = new HashSet<>(state.preferences().tags().persistent());
    known.add(EntryInfo.ARCHIVE_TAG);
    tags.keySet().removeAll(known);
    return new FirstLook(sorted(keywords), sorted(tags));
  }

  private static List<Word> sorted(Map<String, Integer> counts) {
    return counts.entrySet().stream()
        .map(word -> new Word(word.getKey(), word.getValue()))
        .sorted(
            (a, b) -> a.count() == b.count() ? a.text().compareTo(b.text()) : b.count() - a.count())
        .toList();
  }
}
