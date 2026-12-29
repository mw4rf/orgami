package orgami.orgcore.inline;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * A statistics cookie: {@code [n/m]} or {@code [n%]}. Each number may be missing, as in the cookies
 * {@code [/]} and {@code [%]} that Org has not filled yet.
 *
 * @param span brackets included
 * @param percentage whether it is written with {@code %}
 * @param done the number before {@code /} or {@code %}
 * @param total the number after {@code /}
 */
public record StatisticsCookie(
    Span span, boolean percentage, Optional<Span> done, Optional<Span> total)
    implements InlineObject {

  /** Returns the cookie that starts exactly at an offset and ends at {@code limit} or before. */
  public static Optional<StatisticsCookie> parseAt(SourceText source, int offset, int limit) {
    if (offset >= limit || source.charAt(offset) != '[') {
      return Optional.empty();
    }
    int doneEnd = digitsEnd(source, offset + 1, limit);
    if (doneEnd == limit) {
      return Optional.empty();
    }
    char mark = source.charAt(doneEnd);
    if (mark != '%' && mark != '/') {
      return Optional.empty();
    }
    boolean percentage = mark == '%';
    int totalEnd = percentage ? doneEnd + 1 : digitsEnd(source, doneEnd + 1, limit);
    if (totalEnd == limit || source.charAt(totalEnd) != ']') {
      return Optional.empty();
    }
    return Optional.of(
        new StatisticsCookie(
            new Span(offset, totalEnd + 1),
            percentage,
            number(offset + 1, doneEnd),
            number(doneEnd + 1, totalEnd)));
  }

  /**
   * Returns every cookie of a span, usually the title of a headline, from its shape alone. The
   * command of Org that updates cookies finds them in this way too, also inside markup.
   */
  public static List<StatisticsCookie> findAll(SourceText source, Span span) {
    List<StatisticsCookie> found = new ArrayList<>();
    int at = span.start();
    while (at < span.end()) {
      Optional<StatisticsCookie> cookie = parseAt(source, at, span.end());
      cookie.ifPresent(found::add);
      at = cookie.map(c -> c.span().end()).orElse(at + 1);
    }
    return List.copyOf(found);
  }

  private static int digitsEnd(SourceText source, int start, int limit) {
    int at = start;
    while (at < limit && source.charAt(at) >= '0' && source.charAt(at) <= '9') {
      at++;
    }
    return at;
  }

  private static Optional<Span> number(int start, int end) {
    return start < end ? Optional.of(new Span(start, end)) : Optional.empty();
  }
}
