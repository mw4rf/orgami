package orgami.orgcore.inline;

import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A macro call, {@code {{{name(arguments)}}}}. It is never expanded.
 *
 * @param arguments what is between the parentheses; nothing without parentheses
 */
public record Macro(Span span, Span name, Optional<Span> arguments) implements InlineObject {}
