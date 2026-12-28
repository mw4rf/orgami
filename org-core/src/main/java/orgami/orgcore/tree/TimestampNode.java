package orgami.orgcore.tree;

import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgTimestamp;

/** A timestamp or a range of timestamps, with its value. */
public record TimestampNode(Span span, OrgTimestamp value) implements Leaf {}
