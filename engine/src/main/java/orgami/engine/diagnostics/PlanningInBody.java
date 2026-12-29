package orgami.engine.diagnostics;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.TimestampParser;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Finds the lines of paragraphs that start, after optional indentation, with a word of a planning
 * line and a timestamp. The word may be in any letter case, as below a headline. A word without
 * timestamp is ordinary text.
 */
final class PlanningInBody {
  private PlanningInBody() {}

  /** Returns the lines of a paragraph that do, without the space around them. */
  static List<Span> of(SourceText source, Paragraph paragraph) {
    List<Span> found = new ArrayList<>();
    int end = paragraph.span().end();
    for (int line = source.positionAt(paragraph.span().start()).line();
        line < source.lineCount() && source.lineStart(line) < end;
        line++) {
      int start = skipBlanks(source, source.lineStart(line), source.lineContentEnd(line));
      // The first line may start with something else, the bullet of an item for instance.
      if (start >= paragraph.span().start()) {
        planning(source, start, source.lineContentEnd(line)).ifPresent(found::add);
      }
    }
    return found;
  }

  private static Optional<Span> planning(SourceText source, int start, int end) {
    for (PlanningKeyword keyword : PlanningKeyword.values()) {
      String word = keyword.name() + ":";
      if (OrgCharacters.startsWithIgnoringCase(source.text(), start, word)) {
        int stamp = skipBlanks(source, start + word.length(), end);
        return TimestampParser.parseAt(source.text(), stamp, end)
            .map(_ -> new Span(start, trimmedEnd(source, end)));
      }
    }
    return Optional.empty();
  }

  private static int skipBlanks(SourceText source, int start, int end) {
    int at = start;
    while (at < end && (source.charAt(at) == ' ' || source.charAt(at) == '\t')) {
      at++;
    }
    return at;
  }

  private static int trimmedEnd(SourceText source, int end) {
    int at = end;
    while (" \t\r".indexOf(source.charAt(at - 1)) >= 0) {
      at--;
    }
    return at;
  }
}
