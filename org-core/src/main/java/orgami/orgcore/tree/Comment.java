package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/** Consecutive lines that start with {@code #} and a space. */
public record Comment(Span span) implements Leaf, Element {}
