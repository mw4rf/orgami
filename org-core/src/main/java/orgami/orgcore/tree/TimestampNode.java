package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/** A timestamp or a range of timestamps. */
public record TimestampNode(Span span) implements Leaf {}
