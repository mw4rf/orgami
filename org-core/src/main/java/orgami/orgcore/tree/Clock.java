package orgami.orgcore.tree;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;

/**
 * A clock line: when a clock was started, when it was stopped, and the duration written after
 * {@code =>}. The duration is a text of the file, never checked against the timestamps. A line may
 * hold a duration alone.
 */
public record Clock(Span span, List<Node> children) implements Container, Element {
  /** The hours have no limit in the file; what does not fit in this many digits has no value. */
  private static final int MAX_HOUR_DIGITS = 9;

  public Clock {
    children = List.copyOf(children);
  }

  /** Returns the timestamp, or the range of timestamps when the clock was stopped. */
  public Optional<TimestampNode> timestamp() {
    return children.stream()
        .filter(TimestampNode.class::isInstance)
        .map(TimestampNode.class::cast)
        .findFirst();
  }

  public Optional<DateStamp> start() {
    return timestamp()
        .map(node -> node.value() instanceof DateRange range ? range.start() : node.value())
        .map(DateStamp.class::cast);
  }

  /** Returns when the clock was stopped; nothing if the line does not say it. */
  public Optional<DateStamp> end() {
    return timestamp()
        .flatMap(node ->
            node.value() instanceof DateRange range ? Optional.of(range.end()) : Optional.empty());
  }

  /** Returns the duration as written, {@code 1:47}. */
  public Optional<Span> duration() {
    return token(TokenKind.VALUE);
  }

  /** Returns the value of the written duration. */
  public Optional<Duration> writtenDuration(SourceText source) {
    return duration()
        .map(source::text)
        .filter(text -> text.length() <= MAX_HOUR_DIGITS + 3)
        .map(text -> {
          int colon = text.indexOf(':');
          return Duration.ofHours(Integer.parseInt(text, 0, colon, 10))
              .plusMinutes(Integer.parseInt(text, colon + 1, text.length(), 10));
        });
  }
}
