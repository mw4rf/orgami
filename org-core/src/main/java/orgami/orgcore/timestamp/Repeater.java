package orgami.orgcore.timestamp;

import java.util.Optional;

/**
 * A repeater, such as {@code +1m}.
 *
 * @param limit the longest interval allowed, for a habit: the {@code 4d} of {@code .+2d/4d}
 */
public record Repeater(Kind kind, Interval interval, Optional<Interval> limit) {
  /** From where the next date is counted. */
  public enum Kind {
    /** One interval after the date. */
    CUMULATE("+"),
    /** As many intervals after the date as needed to be in the future. */
    CATCH_UP("++"),
    /** One interval after the completion. */
    RESTART(".+");

    private final String mark;

    Kind(String mark) {
      this.mark = mark;
    }

    public String mark() {
      return mark;
    }
  }

  void appendTo(StringBuilder out) {
    out.append(kind.mark());
    interval.appendTo(out);
    limit.ifPresent(value -> {
      out.append('/');
      value.appendTo(out);
    });
  }
}
