package orgami.orgcore.inline;

import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * A reference to a footnote: {@code [fn:label]}, {@code [fn:label:definition]} or {@code
 * [fn::definition]}.
 */
public record FootnoteReference(Span span, Optional<Span> label, Optional<Span> definition)
    implements InlineObject {
  @Override
  public Optional<Span> contents() {
    return definition;
  }
}
