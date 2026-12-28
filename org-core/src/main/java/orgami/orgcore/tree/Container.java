package orgami.orgcore.tree;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.Span;

/** A node whose span is made of its children. */
public sealed interface Container extends Node
    permits Document,
        ZerothSection,
        Entry,
        HeadlineLine,
        PlanningLine,
        PlanningPair,
        Section,
        PropertyDrawer,
        NodeProperty,
        Drawer,
        Block,
        KeywordLine,
        PlainList,
        ListItem,
        Table,
        TableRow,
        FootnoteDefinition,
        Clock {
  /** Returns the children in text order. The list is immutable. */
  List<? extends Node> children();

  /** Returns the span of the first child that is a token of this kind. */
  default Optional<Span> token(TokenKind kind) {
    for (Node child : children()) {
      if (child instanceof Token(Span span, TokenKind found) && found == kind) {
        return Optional.of(span);
      }
    }
    return Optional.empty();
  }
}
