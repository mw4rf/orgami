package orgami.orgcore.text;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.OptionalInt;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;

class Utf8Test {
  @ParameterizedTest
  @MethodSource("orgami.orgcore.Fixtures#all")
  void fixturesRoundTrip(String path) {
    byte[] bytes = Fixtures.bytes(path);

    assertTrue(Arrays.equals(bytes, Utf8.encode(Fixtures.source(path).text())), path);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "\uFEFF",
        "\uFEFF* a\n",
        "a\nb\r\nc\rd",
        "no final newline",
        "\n",
        "\r\n",
        "\uD83D\uDE00 e\u0301 \u05D0\u05D1 \u0000",
      })
  void validBytesRoundTrip(String text) {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);

    SourceText decoded = valid(bytes);

    assertEquals(text, decoded.text());
    assertArrayEquals(bytes, Utf8.encode(decoded.text()));
  }

  @ParameterizedTest
  @CsvSource({
    "ff, 0", // never valid
    "6180, 1", // continuation byte alone
    "61c3a9e282, 3", // sequence cut by the end
    "61c328, 1", // sequence cut by another character
    "c080, 0", // overlong form
    "6161eda080, 2", // surrogate
    "61f4908080, 1", // beyond U+10FFFF
    "efbbbfff, 3", // after a byte order mark
    "f09f9880ff, 4", // the offset counts bytes, not characters
  })
  void invalidSequenceIsReportedWithItsOffset(String hex, int offset) {
    assertEquals(new Utf8.Decoded.Invalid(offset), Utf8.decode(HexFormat.of().parseHex(hex)));
  }

  @Test
  void randomBytesRoundTripOrAreRejected() {
    long seed = 20261228;
    Random random = new Random(seed);
    int accepted = 0;
    for (int i = 0; i < 20_000; i++) {
      byte[] bytes = new byte[random.nextInt(6)];
      random.nextBytes(bytes);
      if (Utf8.decode(bytes) instanceof Utf8.Decoded.Valid(SourceText source)) {
        accepted++;
        assertArrayEquals(bytes, Utf8.encode(source.text()), "seed " + seed + ", input " + i);
      }
    }
    assertTrue(accepted > 1_000, "accepted: " + accepted);
  }

  @Test
  void unpairedSurrogateIsNotEncoded() {
    assertEquals(OptionalInt.empty(), Utf8.firstUnpairedSurrogate("a\uD83D\uDE00"));
    assertEquals(OptionalInt.of(1), Utf8.firstUnpairedSurrogate("a\uD83D"));
    assertEquals(OptionalInt.of(3), Utf8.firstUnpairedSurrogate("a\uD83D\uDE00\uDE00"));
    assertEquals(OptionalInt.of(0), Utf8.firstUnpairedSurrogate("\uD83D\uD83D\uDE00"));

    var e = assertThrows(IllegalArgumentException.class, () -> Utf8.encode("ab\uDE00"));
    assertFalse(e.getMessage().contains("ab"));
    assertTrue(e.getMessage().endsWith("offset 2"));
  }

  private static SourceText valid(byte[] bytes) {
    return ((Utf8.Decoded.Valid) Utf8.decode(bytes)).source();
  }
}
