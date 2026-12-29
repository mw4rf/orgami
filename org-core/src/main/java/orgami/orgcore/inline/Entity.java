package orgami.orgcore.inline;

import orgami.orgcore.text.Span;

/**
 * A symbol written with a name, {@code \alpha} or {@code \alpha{}}. The name is one of those that
 * Org knows; with another one, Org sees LaTeX.
 *
 * @param span the backslash, the name and the {@code {}} after it
 */
public record Entity(Span span, Span name) implements InlineObject {}
