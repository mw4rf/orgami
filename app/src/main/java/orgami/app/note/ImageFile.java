package orgami.app.note;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javafx.scene.image.Image;

/**
 * Reads the image files that a note shows. The size of an image is read from the first bytes of its
 * file, so that a very large one is never decoded in full: an image is decoded at the size at which
 * it is shown. To be used in the background.
 */
final class ImageFile {
  /** Above it a file or an image is not read: it would take the memory of everything else. */
  static final long MAX_BYTES = 100_000_000;

  static final long MAX_PIXELS = 100_000_000;

  /** The largest side that every graphics card can show. */
  private static final int MAX_SIDE = 8192;

  /** Widths are decoded in steps, so that a window that is resized does not decode each of them. */
  private static final int STEP = 256;

  private static final int PNG = 0x89504E47;
  private static final int GIF = 0x47494638;
  private static final int JPEG = 0xFFD8;

  private ImageFile() {}

  /** The size of an image, in its own pixels. */
  record Size(int width, int height) {
    boolean isTooLarge() {
      return (long) width * height > MAX_PIXELS;
    }

    /** Returns how many pixels wide an image must be decoded to be shown at a width. */
    int decoded(double shown) {
      double limit = Math.min(MAX_SIDE, (double) MAX_SIDE * width / height);
      double stepped = Math.ceil(Math.max(1, shown) / STEP) * STEP;
      return (int) Math.max(1, Math.min(Math.min(width, limit), stepped));
    }
  }

  /**
   * Reads the size of an image.
   *
   * @throws IOException also if it is not one of the kinds that can be shown
   */
  static Size size(Path file) throws IOException {
    try (DataInputStream in = open(file)) {
      int start = in.readInt();
      if (start == PNG) {
        // The rest of the signature, then the length and the name of the first chunk.
        in.skipNBytes(12);
        return size(in.readInt(), in.readInt());
      }
      if (start == GIF) {
        in.skipNBytes(2);
        int width = Short.toUnsignedInt(Short.reverseBytes(in.readShort()));
        return size(width, Short.toUnsignedInt(Short.reverseBytes(in.readShort())));
      }
      if (start >>> 16 == JPEG) {
        return jpeg(start & 0xFFFF, in);
      }
      throw new IOException("Not an image of a known kind");
    }
  }

  private static DataInputStream open(Path file) throws IOException {
    return new DataInputStream(new BufferedInputStream(Files.newInputStream(file)));
  }

  private static Size size(int width, int height) throws IOException {
    if (width <= 0 || height <= 0) {
      throw new IOException("An image without a size");
    }
    return new Size(width, height);
  }

  /** Goes from segment to segment to the one that starts a frame. */
  private static Size jpeg(int first, DataInputStream in) throws IOException {
    int marker = first;
    while (true) {
      // Any number of these bytes may precede a marker.
      while (marker == 0xFFFF) {
        marker = 0xFF00 | in.readUnsignedByte();
      }
      if (marker >>> 8 != 0xFF) {
        throw new IOException("A marker is missing");
      }
      int kind = marker & 0xFF;
      int length = in.readUnsignedShort();
      // C4, C8 and CC are in the range of the frames and are none.
      if (kind >= 0xC0 && kind <= 0xCF && kind != 0xC4 && kind != 0xC8 && kind != 0xCC) {
        in.skipNBytes(1);
        int height = in.readUnsignedShort();
        return size(in.readUnsignedShort(), height);
      }
      if (length < 2 || kind == 0xDA) {
        throw new IOException("No frame before the data");
      }
      in.skipNBytes(length - 2L);
      marker = in.readUnsignedShort();
    }
  }

  /**
   * Decodes an image, of which an animated one gives its first picture only.
   *
   * @param width in pixels; the height follows
   */
  static Image decode(Path file, int width) throws IOException {
    try (InputStream in = content(file)) {
      Image image = new Image(in, width, 0, true, true);
      if (image.isError() || image.getWidth() < 1 || image.getHeight() < 1) {
        // Without the reason: it may name the file, and this message may reach the log.
        throw new IOException("The image cannot be decoded");
      }
      return image;
    }
  }

  private static InputStream content(Path file) throws IOException {
    try (DataInputStream in = open(file)) {
      if (in.readInt() != GIF) {
        return new BufferedInputStream(Files.newInputStream(file));
      }
    }
    return new ByteArrayInputStream(firstPicture(Files.readAllBytes(file)));
  }

  /** Cuts a GIF after its first picture: JavaFX would decode all of them, and play them. */
  static byte[] firstPicture(byte[] gif) throws IOException {
    try {
      int at = 13 + colours(gif[10]);
      while (gif[at] == 0x21) {
        at = afterBlocks(gif, at + 2);
      }
      if (gif[at] != 0x2C) {
        throw new IOException("A GIF without a picture");
      }
      // The place and the size, the colours, then the size of the codes.
      at = afterBlocks(gif, at + 10 + colours(gif[at + 9]) + 1);
      byte[] first = new byte[at + 1];
      System.arraycopy(gif, 0, first, 0, at);
      first[at] = 0x3B;
      return first;
    } catch (ArrayIndexOutOfBoundsException e) {
      throw new IOException("A GIF that is cut", e);
    }
  }

  private static int colours(byte flags) {
    return (flags & 0x80) == 0 ? 0 : 3 << (flags & 7) + 1;
  }

  private static int afterBlocks(byte[] gif, int start) {
    int at = start;
    while (gif[at] != 0) {
      at += 1 + Byte.toUnsignedInt(gif[at]);
    }
    return at + 1;
  }
}
