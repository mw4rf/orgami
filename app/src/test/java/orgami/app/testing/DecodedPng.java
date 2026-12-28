package orgami.app.testing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * An image read back from a PNG file for the assertions of a test. Reads only what {@link
 * Snapshots} writes: 8-bit RGBA, no interlace, no filter, one data chunk.
 *
 * @param argb the pixels row by row, one {@code 0xAARRGGBB} each
 */
public record DecodedPng(int width, int height, int[] argb) {

  /** Reads an image. Fails the test when the file is damaged or of another kind. */
  public static DecodedPng decode(byte[] png) {
    ByteBuffer in = ByteBuffer.wrap(png);
    byte[] signature = new byte[8];
    in.get(signature);
    assertArrayEquals(new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10}, signature);

    ByteBuffer header = chunk(in, "IHDR");
    int width = header.getInt();
    int height = header.getInt();
    byte[] format = new byte[5];
    header.get(format);
    assertArrayEquals(new byte[] {8, 6, 0, 0, 0}, format, "depth, colour, and no interlace");
    ByteBuffer rows = inflate(chunk(in, "IDAT").array(), height * (1 + 4 * width));
    assertEquals(0, chunk(in, "IEND").remaining());
    assertEquals(0, in.remaining(), "bytes after the end");

    int[] argb = new int[width * height];
    for (int y = 0; y < height; y++) {
      assertEquals(0, rows.get(), "filter of row " + y);
      for (int x = 0; x < width; x++) {
        argb[y * width + x] = Integer.rotateRight(rows.getInt(), 8);
      }
    }
    return new DecodedPng(width, height, argb);
  }

  private static ByteBuffer chunk(ByteBuffer in, String type) {
    byte[] data = new byte[in.getInt()];
    byte[] name = new byte[4];
    in.get(name).get(data);
    assertEquals(type, new String(name, StandardCharsets.US_ASCII));
    CRC32 crc = new CRC32();
    crc.update(name);
    crc.update(data);
    assertEquals((int) crc.getValue(), in.getInt(), "checksum of " + type);
    return ByteBuffer.wrap(data);
  }

  private static ByteBuffer inflate(byte[] compressed, int size) {
    byte[] data = new byte[size];
    try (Inflater inflater = new Inflater()) {
      inflater.setInput(compressed);
      assertEquals(size, inflater.inflate(data));
      assertEquals(0, inflater.inflate(new byte[1]), "more data than pixels");
      assertTrue(inflater.finished(), "truncated data");
    } catch (DataFormatException e) {
      throw new AssertionError("Damaged image data", e);
    }
    return ByteBuffer.wrap(data);
  }
}
