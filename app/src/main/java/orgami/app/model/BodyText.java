package orgami.app.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import orgami.app.model.TitleRun.Style;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.FixedWidth;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.HorizontalRule;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Table;

/**
 * The first lines of a text as it is read: drawers, clocks, comments and keywords are left out, and
 * emphasis and links lose their syntax. Markup that goes on over two lines is shown as written.
 */
final class BodyText {
  /** No window shows more of a line. */
  private static final int LONGEST = 400;

  private BodyText() {}

  static List<List<TitleRun>> lines(SourceText source, List<Element> elements, int limit) {
    List<List<TitleRun>> lines = new ArrayList<>();
    for (Element element : elements) {
      boolean inline;
      switch (element) {
        case PropertyDrawer _, Drawer _, Clock _, Comment _, KeywordLine _, BlankLines _ -> {
          continue;
        }
        case Paragraph _, PlainList _, FootnoteDefinition _ -> inline = true;
        case Block _, Table _, FixedWidth _, HorizontalRule _ -> inline = false;
      }
      int first = source.positionAt(element.span().start()).line();
      int margin = indentation(source, first);
      for (int i = first; i < source.lineCount(); i++) {
        if (source.lineStart(i) >= element.span().end()) {
          break;
        }
        int end = source.lineContentEnd(i);
        // Nested items keep their margin.
        int start = source.lineStart(i) + Math.min(margin, indentation(source, i));
        if (source.lineStart(i) + indentation(source, i) >= end) {
          continue;
        }
        if (lines.size() == limit) {
          List<TitleRun> last = new ArrayList<>(lines.removeLast());
          last.add(new TitleRun(" …", Set.of(Style.ANNOTATION)));
          lines.add(List.copyOf(last));
          return lines;
        }
        Span line = new Span(start, Math.min(end, start + LONGEST));
        lines.add(
            inline
                ? TitleRuns.of(source, line)
                : List.of(new TitleRun(source.text(line), Set.of(Style.CODE))));
      }
    }
    return lines;
  }

  private static int indentation(SourceText source, int line) {
    int start = source.lineStart(line);
    int at = start;
    while (at < source.lineContentEnd(line)
        && (source.charAt(at) == ' ' || source.charAt(at) == '\t')) {
      at++;
    }
    return at - start;
  }
}
