package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/** Consecutive lines that are nothing else. Inline objects are parsed on demand. */
public record Paragraph(Span span) implements Leaf, Element {}
