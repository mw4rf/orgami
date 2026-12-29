package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/** Finds a heading by the titles from the top level down to it, as {@code org-find-olp}. */
final class OutlinePaths {
  /** What Org skips on both sides of a title: anything that looks like a statistics cookie. */
  private static final String COOKIE = "\\[[0-9%/]+\\]";

  private OutlinePaths() {}

  /** What was found. */
  sealed interface Found {
    /** The place of the heading in {@code allEntries}. */
    record At(int entry) implements Found {}

    /** Why no heading is meant for sure, and where it should have been. */
    record Not(Refusal reason, int offset) implements Found {}
  }

  /**
   * Looks for a heading. Letter case does not matter, nor do the cookies around a title (oracle
   * {@code capture-path-*}).
   *
   * @param titles at least one
   */
  static Found find(Document document, HeadingLevels levels, List<String> titles) {
    SourceText source = document.source();
    List<Entry> entries = document.allEntries();
    int start = 0;
    int end = entries.size();
    int lowest = 1;
    int highest = 1;
    int found = -1;
    for (String title : titles) {
      Pattern pattern =
          Pattern.compile(
              "(?:" + COOKIE + " *)*" + Pattern.quote(title) + "(?: *" + COOKIE + ")*",
              Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
      List<Integer> matches = new ArrayList<>();
      for (int i = start; i < end; i++) {
        Entry entry = entries.get(i);
        if (entry.level() >= lowest
            && entry.level() <= highest
            && pattern.matcher(title(source, entry)).matches()) {
          matches.add(i);
        }
      }
      int offset = found < 0 ? 0 : entries.get(found).span().start();
      if (matches.isEmpty()) {
        return new Found.Not(Refusal.TARGET_NOT_FOUND, offset);
      }
      if (matches.size() > 1) {
        return new Found.Not(
            Refusal.SEVERAL_TARGETS, entries.get(matches.get(1)).headline().span().start());
      }
      found = matches.getFirst();
      start = found + 1;
      end = subtreeEnd(entries, found);
      lowest = entries.get(found).level() + 1;
      highest = lowest + (levels.odd() ? 1 : 0);
    }
    return new Found.At(found);
  }

  /** Returns the title as in the file, without the carriage return of mixed line endings. */
  static String title(SourceText source, Entry entry) {
    String title = entry.headline().title().map((Span span) -> source.text(span)).orElse("");
    return title.endsWith("\r") ? title.substring(0, title.length() - 1) : title;
  }

  /** Returns the place after the last entry under one. */
  static int subtreeEnd(List<Entry> entries, int entry) {
    int end = entry + 1;
    while (end < entries.size() && entries.get(end).level() > entries.get(entry).level()) {
      end++;
    }
    return end;
  }
}
