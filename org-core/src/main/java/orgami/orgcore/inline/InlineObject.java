package orgami.orgcore.inline;

import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * Something Org recognises inside a text: a link, an emphasis, a timestamp. Objects are found on
 * demand by {@link InlineParser}; the tree of a document never holds them.
 */
public sealed interface InlineObject
    permits Emphasis,
        Link,
        InlineTimestamp,
        StatisticsCookie,
        Target,
        FootnoteReference,
        Entity,
        Macro {
  Span span();

  /** Returns the text inside that may hold other objects. */
  default Optional<Span> contents() {
    return Optional.empty();
  }
}
