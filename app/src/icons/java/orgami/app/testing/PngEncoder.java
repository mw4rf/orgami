package orgami.app.testing;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/** Writes PNG images, 8-bit RGBA and not interlaced, without the image classes of the desktop. */
public final class PngEncoder {
  private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
  private static final byte BIT_DEPTH = 8;
  private static final byte RGBA = 6;

  private PngEncoder() {}

  /**
   * Encodes an image.
   *
   * @param argb the pixels row by row, one {@code 0xAARRGGBB} each, not premultiplied
   */
  public static byte[] encode(int width, int height, int[] argb) {
    if (width <= 0 || height <= 0 || argb.length != Math.multiplyExact(width, height)) {
      throw new IllegalArgumentException(
          argb.length + " pixels for an image of " + width + " by " + height);
    }
    ByteBuffer header = ByteBuffer.allocate(13).putInt(width).putInt(height);
    // The three zeros that follow: compression, filter method, no interlace.
    header.put(BIT_DEPTH).put(RGBA);

    // Each row starts with the type of its filter; zero is none.
    ByteBuffer rows = ByteBuffer.allocate(Math.multiplyExact(height, 1 + 4 * width));
    for (int y = 0; y < height; y++) {
      rows.put((byte) 0);
      for (int x = 0; x < width; x++) {
        rows.putInt(Integer.rotateLeft(argb[y * width + x], 8));
      }
    }

    ByteArrayOutputStream png = new ByteArrayOutputStream();
    png.writeBytes(SIGNATURE);
    writeChunk(png, "IHDR", header.array());
    writeChunk(png, "IDAT", deflate(rows.array()));
    writeChunk(png, "IEND", new byte[0]);
    return png.toByteArray();
  }

  private static void writeChunk(ByteArrayOutputStream png, String type, byte[] data) {
    byte[] name = type.getBytes(StandardCharsets.US_ASCII);
    CRC32 crc = new CRC32();
    crc.update(name);
    crc.update(data);
    png.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
    png.writeBytes(name);
    png.writeBytes(data);
    png.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
  }

  private static byte[] deflate(byte[] data) {
    ByteArrayOutputStream compressed = new ByteArrayOutputStream();
    try (Deflater deflater = new Deflater()) {
      deflater.setInput(data);
      deflater.finish();
      byte[] buffer = new byte[8192];
      while (!deflater.finished()) {
        compressed.write(buffer, 0, deflater.deflate(buffer));
      }
    }
    return compressed.toByteArray();
  }
}
