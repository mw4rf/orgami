package orgami.orgcore.text;

/**
 * A half-open range of offsets, in UTF-16 units, into one {@link SourceText}.
 *
 * <p>Invariant: {@code 0 <= start <= end}.
 */
public record Span(int start, int end) {
  public Span {
    if (start < 0 || end < start) {
      throw new IllegalArgumentException("not a span: " + start + ".." + end);
    }
  }

  public int length() {
    return end - start;
  }

  public boolean isEmpty() {
    return start == end;
  }

  /** Returns whether the character at {@code offset} is in this span; {@code end} is not. */
  public boolean contains(int offset) {
    return start <= offset && offset < end;
  }

  public boolean contains(Span other) {
    return start <= other.start && other.end <= end;
  }
}
