package orgami.orgcore.inline;

import orgami.orgcore.text.Span;

/**
 * A symbol written with a name, {@code \alpha} or {@code \alpha{}}. It is recognised by its shape:
 * whether Org has an entity with that name is not known here.
 *
 * @param span the backslash, the name and the {@code {}} after it
 */
public record Entity(Span span, Span name) implements InlineObject {}
