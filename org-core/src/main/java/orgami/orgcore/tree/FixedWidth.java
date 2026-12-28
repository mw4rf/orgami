package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/** Consecutive lines that start with a colon and a space. */
public record FixedWidth(Span span) implements Leaf, Element {}
