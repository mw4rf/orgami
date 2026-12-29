package orgami.store;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import orgami.orgcore.text.Span;

/** The union of closed ranges: those that touch are one. Empty ranges count. */
record SpanUnion(List<Span> spans) {
  static SpanUnion of(List<Span> spans) {
    List<Span> merged = new ArrayList<>();
    for (Span span : spans.stream().sorted(Comparator.comparingInt(Span::start)).toList()) {
      if (!merged.isEmpty() && span.start() <= merged.getLast().end()) {
        Span last = merged.removeLast();
        merged.add(new Span(last.start(), Math.max(last.end(), span.end())));
      } else {
        merged.add(span);
      }
    }
    return new SpanUnion(List.copyOf(merged));
  }

  /** Returns whether a range, ends included, is in one of the spans. */
  boolean covers(Span span) {
    return spans.stream().anyMatch(one -> one.contains(span));
  }
}
