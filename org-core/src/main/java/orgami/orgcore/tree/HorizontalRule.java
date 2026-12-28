package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/** A line of five dashes or more. */
public record HorizontalRule(Span span) implements Leaf, Element {}
