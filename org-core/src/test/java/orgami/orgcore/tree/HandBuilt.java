package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgTimestamp;

/** A document built without the parser, with the kinds of nodes that the digest reads. */
final class HandBuilt {
  static final SourceText SOURCE =
      SourceText.of(
          """
          intro
          * TODO [#A] One :x:y:
          CLOSED: [2026-12-02 Wed]
          :PROPERTIES:
          :ID: 1
          :END:
          :LOG:
          note
          :END:
          ** Two
          * Three
          """);

  private HandBuilt() {}

  static Document document() {
    Entry two =
        new Entry(
            line(9),
            new HeadlineLine(
                line(9),
                List.of(
                    token(9, 0, 2, TokenKind.STARS),
                    token(9, 2, 3, TokenKind.WHITESPACE),
                    token(9, 3, 6, TokenKind.TITLE),
                    token(9, 6, 7, TokenKind.LINE_END)),
                Optional.empty(),
                Optional.empty()),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            List.of());
    Entry one =
        new Entry(
            lines(1, 9),
            new HeadlineLine(
                line(1),
                List.of(
                    token(1, 0, 1, TokenKind.STARS),
                    token(1, 1, 2, TokenKind.WHITESPACE),
                    token(1, 2, 6, TokenKind.TODO_KEYWORD),
                    token(1, 6, 7, TokenKind.WHITESPACE),
                    token(1, 7, 11, TokenKind.PRIORITY),
                    token(1, 11, 12, TokenKind.WHITESPACE),
                    token(1, 12, 15, TokenKind.TITLE),
                    token(1, 15, 16, TokenKind.WHITESPACE),
                    token(1, 16, 21, TokenKind.TAGS),
                    token(1, 21, 22, TokenKind.LINE_END)),
                Optional.empty(),
                Optional.empty()),
            Optional.of(
                new PlanningLine(
                    line(2),
                    List.of(
                        new PlanningPair(
                            span(2, 0, 24),
                            PlanningKeyword.CLOSED,
                            true,
                            List.of(
                                token(2, 0, 6, TokenKind.PLANNING_KEYWORD),
                                token(2, 6, 7, TokenKind.DELIMITER),
                                token(2, 7, 8, TokenKind.WHITESPACE),
                                new TimestampNode(
                                    span(2, 8, 24),
                                    OrgTimestamp.parse("[2026-12-02 Wed]").orElseThrow()))),
                        token(2, 24, 25, TokenKind.LINE_END)))),
            Optional.of(
                new PropertyDrawer(
                    lines(3, 5),
                    List.of(
                        new Token(line(3), TokenKind.TEXT),
                        new NodeProperty(
                            line(4),
                            List.of(
                                token(4, 0, 1, TokenKind.DELIMITER),
                                token(4, 1, 3, TokenKind.KEY),
                                token(4, 3, 4, TokenKind.DELIMITER),
                                token(4, 4, 5, TokenKind.WHITESPACE),
                                token(4, 5, 6, TokenKind.VALUE),
                                token(4, 6, 7, TokenKind.LINE_END))),
                        new Token(line(5), TokenKind.TEXT)))),
            Optional.of(
                new Section(
                    lines(6, 8),
                    List.of(
                        new Drawer(
                            lines(6, 8),
                            List.of(
                                token(6, 0, 1, TokenKind.DELIMITER),
                                token(6, 1, 4, TokenKind.NAME),
                                token(6, 4, 5, TokenKind.DELIMITER),
                                token(6, 5, 6, TokenKind.LINE_END),
                                new Paragraph(line(7)),
                                new Token(line(8), TokenKind.TEXT)))))),
            List.of(two));
    Entry three =
        new Entry(
            line(10),
            new HeadlineLine(
                line(10),
                List.of(
                    token(10, 0, 1, TokenKind.STARS),
                    token(10, 1, 2, TokenKind.WHITESPACE),
                    token(10, 2, 7, TokenKind.TITLE),
                    token(10, 7, 8, TokenKind.LINE_END)),
                Optional.empty(),
                Optional.empty()),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            List.of());
    return new Document(
        SOURCE,
        Optional.empty(),
        Optional.of(new ZerothSection(line(0), List.of(new Paragraph(line(0))))),
        List.of(one, three));
  }

  private static Span line(int line) {
    return SOURCE.lineSpan(line);
  }

  private static Span lines(int first, int last) {
    return new Span(SOURCE.lineStart(first), SOURCE.lineEnd(last));
  }

  private static Span span(int line, int from, int to) {
    int start = SOURCE.lineStart(line);
    return new Span(start + from, start + to);
  }

  private static Token token(int line, int from, int to, TokenKind kind) {
    return new Token(span(line, from, to), kind);
  }
}
