package orgami.orgcore.inline;

import orgami.orgcore.text.Span;

/**
 * A place that a link can lead to: {@code <<name>>}, or {@code <<<name>>>} for a radio target.
 *
 * @param radio whether Org makes a link of each occurrence of the name; orgami does not
 */
public record Target(Span span, Span name, boolean radio) implements InlineObject {}
