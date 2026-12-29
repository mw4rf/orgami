package orgami.engine.editing.structure;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/**
 * The places of a headline that decide where the caret goes when the line is written again.
 *
 * @param start of the line
 * @param starsEnd after the stars
 * @param keywordEnd after the keyword, or {@code starsEnd}
 * @param afterKeyword after the blanks that follow it
 * @param comment the word that comments the entry out, with the blanks after it
 * @param textEnd where the blanks before the tags start; without tags, the end of the line
 * @param tagsStart the end of the line without tags
 */
record HeadlineParts(
    int start,
    int starsEnd,
    int keywordEnd,
    int afterKeyword,
    Optional<Span> comment,
    int textEnd,
    int tagsStart) {
  /** What {@code org-timestamp-change} finds, {@code org-ts-regexp3}. */
  static final Pattern STAMP =
      Pattern.compile(
          "[\\[<]\\d{4}-\\d{2}-\\d{2}(?: +[^\\]+0-9>\\r\\n -]+)?(?: +\\d{1,2}:\\d{2})?"
              + "[^\\]>\\n]{0,16}[\\]>]");

  static HeadlineParts of(Entry entry, SourceText source, Lines lines) {
    var line = entry.headline();
    int start = line.span().start();
    int starsEnd = start + line.level();
    int keywordEnd = line.keyword().map(Span::end).orElse(starsEnd);
    int end = lines.contentEnd(start);
    int tagsStart = line.tags().map(Span::start).orElse(end);
    int textEnd = tagsStart;
    while (line.tags().isPresent()
        && textEnd > keywordEnd
        && Character.isWhitespace(source.charAt(textEnd - 1))) {
      textEnd--;
    }
    return new HeadlineParts(
        start,
        starsEnd,
        keywordEnd,
        Math.min(lines.blanksEnd(keywordEnd), end),
        line.commentKeyword().map(word -> new Span(word.start(), lines.blanksEnd(word.end()))),
        textEnd,
        tagsStart);
  }

  /**
   * Returns where a place after the keyword is on the new line: with the characters of the title or
   * of the tags. A caret in blanks before the tags goes to the title when Org writes them again
   * (oracle {@code edit-structure-promote-caret-blanktags}).
   */
  int moved(int offset, HeadlineParts now, String before, String after) {
    if (offset >= tagsStart && offset > textEnd && !(offset == tagsStart && realigned(now))) {
      return now.tagsStart + offset - tagsStart;
    }
    if (offset > textEnd) {
      return realigned(now) ? now.textEnd : now.textEnd + offset - textEnd;
    }
    int from = Math.min(afterKeyword, textEnd);
    int nowFrom = Math.min(now.afterKeyword, now.textEnd);
    if (offset < from) {
      return nowFrom;
    }
    return nowFrom
        + movedInText(
            before.substring(from, textEnd), after.substring(nowFrom, now.textEnd), offset - from);
  }

  private boolean realigned(HeadlineParts now) {
    return tagsStart - textEnd != now.tagsStart - now.textEnd;
  }

  /**
   * Returns the place in a text whose timestamps were written again: after the timestamp for a
   * place inside one (oracle {@code edit-structure-todo-repeat-caret-stampintitle}).
   */
  static int movedInText(String before, String after, int offset) {
    if (before.equals(after)) {
      return offset;
    }
    Matcher old = STAMP.matcher(before);
    Matcher now = STAMP.matcher(after);
    int shift = 0;
    while (old.find() && now.find() && old.start() < offset) {
      if (offset < old.end()) {
        return old.group().equals(now.group()) ? offset + shift : now.end();
      }
      shift = now.end() - old.end();
    }
    return Math.clamp(offset + shift, 0, after.length());
  }
}
