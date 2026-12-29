package orgami.orgcore.inline;

import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgTimestamp;

/** A timestamp or a range of timestamps in a text. */
public record InlineTimestamp(Span span, OrgTimestamp value) implements InlineObject {}
