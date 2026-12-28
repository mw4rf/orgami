package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/** Consecutive lines that are empty or made of spaces and tabs. */
public record BlankLines(Span span) implements Leaf, Element {}
