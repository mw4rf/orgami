package orgami.store;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;

/**
 * The replacement of a range of bytes. A list of edits is ordered and without overlap, and all its
 * positions are those of the content before any of them.
 *
 * @param start first byte replaced
 * @param end first byte after the range; equal to {@code start} for an insertion
 * @param replacement what takes the place of the range
 */
record ByteEdit(int start, int end, byte[] replacement) {
  ByteEdit {
    if (start < 0 || end < start) {
      throw new IllegalArgumentException("not a range: " + start + " to " + end);
    }
    replacement = replacement.clone();
  }

  @Override
  public byte[] replacement() {
    return replacement.clone();
  }

  /** Applies the edits. Throws {@link IllegalArgumentException} if they do not fit the content. */
  static byte[] apply(List<ByteEdit> edits, byte[] content) {
    ByteArrayOutputStream result = new ByteArrayOutputStream(content.length);
    int position = 0;
    for (ByteEdit edit : edits) {
      if (edit.start < position || edit.end > content.length) {
        throw new IllegalArgumentException("out of order or out of bounds: " + edit);
      }
      result.write(content, position, edit.start - position);
      result.writeBytes(edit.replacement);
      position = edit.end;
    }
    result.write(content, position, content.length - position);
    return result.toByteArray();
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof ByteEdit edit
        && start == edit.start
        && end == edit.end
        && Arrays.equals(replacement, edit.replacement);
  }

  @Override
  public int hashCode() {
    return 31 * (31 * start + end) + Arrays.hashCode(replacement);
  }

  /** Positions and sizes only: the bytes are those of a user's file. */
  @Override
  public String toString() {
    return start + ".." + end + " by " + replacement.length + " bytes";
  }
}
