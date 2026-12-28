package orgami.orgcore.parser;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.TokenKind;

/** Reads the lines of drawers and the property drawer (plan/ORG-FORMAT.md §5). */
final class DrawerParser {
  private static final String PROPERTIES = "PROPERTIES";
  private static final String END = "END";

  private final Lines lines;
  private final SourceText source;

  DrawerParser(Lines lines) {
    this.lines = lines;
    this.source = lines.source();
  }

  /** Returns whether a line has the shape {@code :NAME:}, which {@code :END:} has too. */
  boolean isDrawerLine(int line) {
    return nameEnd(line) >= 0;
  }

  boolean isEndLine(int line) {
    return isNamed(line, END);
  }

  /** Returns the parts of a line {@code :NAME:}. */
  List<Node> drawerLine(int line) {
    int contentEnd = lines.contentEnd(line);
    int nameEnd = nameEnd(line);
    LineTokens tokens = new LineTokens(source, lines.start(line)).takeBlanks(contentEnd);
    return tokens
        .take(TokenKind.DELIMITER, tokens.at() + 1)
        .take(TokenKind.NAME, nameEnd)
        .take(TokenKind.DELIMITER, nameEnd + 1)
        .finish(contentEnd, lines.end(line));
  }

  /** Returns the parts of a line {@code :END:}, which is one delimiter. */
  List<Node> endLine(int line) {
    int contentEnd = lines.contentEnd(line);
    return new LineTokens(source, lines.start(line))
        .takeBlanks(contentEnd)
        .take(TokenKind.DELIMITER, Blanks.skipBack(source, lines.start(line), contentEnd))
        .finish(contentEnd, lines.end(line));
  }

  /**
   * Returns the closing line of the property drawer that starts on a line, or -1 if there is none:
   * the drawer must end before {@code limit} and hold nothing but properties. The caller knows
   * whether the position is legal.
   */
  int propertyDrawerEnd(int line, int limit) {
    if (line >= limit || !isNamed(line, PROPERTIES)) {
      return -1;
    }
    for (int at = line + 1; at < limit; at++) {
      if (isEndLine(at)) {
        return at;
      }
      if (keyEnd(at) < 0) {
        return -1;
      }
    }
    return -1;
  }

  PropertyDrawer propertyDrawer(int line, int endLine) {
    List<Node> children = new ArrayList<>(drawerLine(line));
    for (int at = line + 1; at < endLine; at++) {
      children.add(property(at));
    }
    children.addAll(endLine(endLine));
    return new PropertyDrawer(new Span(lines.start(line), lines.end(endLine)), children);
  }

  private NodeProperty property(int line) {
    int contentEnd = lines.contentEnd(line);
    int keyEnd = keyEnd(line);
    LineTokens tokens = new LineTokens(source, lines.start(line)).takeBlanks(contentEnd);
    tokens
        .take(TokenKind.DELIMITER, tokens.at() + 1)
        .take(TokenKind.KEY, keyEnd)
        .take(TokenKind.DELIMITER, keyEnd + 1);
    int valueEnd = Blanks.skipBack(source, tokens.at(), contentEnd);
    if (tokens.at() < valueEnd) {
      tokens.takeBlanks(contentEnd).take(TokenKind.VALUE, valueEnd);
    }
    return new NodeProperty(lineSpan(line), tokens.finish(contentEnd, lines.end(line)));
  }

  private Span lineSpan(int line) {
    return new Span(lines.start(line), lines.end(line));
  }

  /**
   * Returns the end of the key of a property line, or -1 if the line is none. The first word is
   * between colons, whatever it is made of: {@code :a:b:} has the key {@code a:b}.
   */
  private int keyEnd(int line) {
    int contentEnd = lines.contentEnd(line);
    int start = lines.indentEnd(line);
    if (start == contentEnd || source.charAt(start) != ':') {
      return -1;
    }
    int end = start;
    while (end < contentEnd && !OrgCharacters.isWhitespace(source.charAt(end))) {
      end++;
    }
    boolean property =
        end - start >= 3
            && source.charAt(end - 1) == ':'
            && (end == contentEnd || Blanks.isBlank(source.charAt(end)));
    return property ? end - 1 : -1;
  }

  /** Letter case does not matter in the two names that Org knows. */
  private boolean isNamed(int line, String name) {
    int start = lines.indentEnd(line);
    int end = start + name.length() + 2;
    int contentEnd = lines.contentEnd(line);
    return end <= contentEnd
        && source.charAt(start) == ':'
        && source.charAt(end - 1) == ':'
        && source.text().regionMatches(true, start + 1, name, 0, name.length())
        && Blanks.skip(source, end, contentEnd) == contentEnd;
  }

  /** Returns the end of the name of a line {@code :NAME:}, or -1 if the line is something else. */
  private int nameEnd(int line) {
    int start = lines.indentEnd(line);
    int contentEnd = lines.contentEnd(line);
    if (start == contentEnd || source.charAt(start) != ':') {
      return -1;
    }
    int end = OrgCharacters.nameEnd(source.text(), start + 1, contentEnd);
    boolean drawer =
        end > start + 1
            && end < contentEnd
            && source.charAt(end) == ':'
            && Blanks.skip(source, end + 1, contentEnd) == contentEnd;
    return drawer ? end : -1;
  }
}
