package orgami.orgcore.timestamp;

/**
 * The cookie {@code -3d}: the warning period of a deadline, or the delay of a scheduled date.
 *
 * @param firstOnly whether it applies to the first occurrence only, written {@code --3d}
 */
public record Delay(boolean firstOnly, Interval interval) {
  void appendTo(StringBuilder out) {
    out.append(firstOnly ? "--" : "-");
    interval.appendTo(out);
  }
}
