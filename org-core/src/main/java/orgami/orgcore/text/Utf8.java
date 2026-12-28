package orgami.orgcore.text;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.OptionalInt;

/**
 * Strict conversion between bytes and text. Nothing is replaced or dropped: for every {@code bytes}
 * that {@link #decode} accepts, {@code encode} of the result gives the same bytes (SAFETY S1). A
 * byte order mark is decoded as the ordinary character U+FEFF.
 */
public final class Utf8 {
  private Utf8() {}

  /** What {@link #decode} found. */
  public sealed interface Decoded {
    /** The bytes are valid UTF-8. */
    record Valid(SourceText source) implements Decoded {}

    /**
     * The bytes are not valid UTF-8.
     *
     * @param offset index of the first byte of the first invalid sequence
     */
    record Invalid(int offset) implements Decoded {}
  }

  public static Decoded decode(byte[] bytes) {
    ByteBuffer in = ByteBuffer.wrap(bytes);
    // A UTF-8 sequence never gives more UTF-16 units than it has bytes.
    CharBuffer out = CharBuffer.allocate(bytes.length);
    CoderResult result =
        StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(in, out, true);
    if (result.isError()) {
      return new Decoded.Invalid(in.position());
    }
    return new Decoded.Valid(SourceText.of(out.flip().toString()));
  }

  /**
   * Encodes a text.
   *
   * @throws IllegalArgumentException if the text has an unpaired surrogate, which UTF-8 cannot
   *     represent; see {@link #firstUnpairedSurrogate}
   */
  public static byte[] encode(String text) {
    OptionalInt unpaired = firstUnpairedSurrogate(text);
    if (unpaired.isPresent()) {
      throw new IllegalArgumentException("unpaired surrogate at offset " + unpaired.getAsInt());
    }
    return text.getBytes(StandardCharsets.UTF_8);
  }

  /** Returns the offset of the first character that prevents the text from being encoded. */
  public static OptionalInt firstUnpairedSurrogate(String text) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (!Character.isSurrogate(c)) {
        continue;
      }
      boolean paired =
          Character.isHighSurrogate(c)
              && i + 1 < text.length()
              && Character.isLowSurrogate(text.charAt(i + 1));
      if (!paired) {
        return OptionalInt.of(i);
      }
      i++;
    }
    return OptionalInt.empty();
  }
}
