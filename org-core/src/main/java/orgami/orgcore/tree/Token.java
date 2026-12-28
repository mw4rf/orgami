package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/** A piece of a line. */
public record Token(Span span, TokenKind kind) implements Leaf {}
