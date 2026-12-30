package orgami.app.platform;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import orgami.app.testing.PngEncoder;

/**
 * Writes the icon of the application for the packages of Linux and of Windows, from the drawing of
 * the tray, the only one there is. Run by the build ({@code packaging.gradle.kts}), never packaged.
 * Without AWT, which may show itself on macOS.
 */
final class IconFiles {
  /** Those that Windows asks for, from the title of a window to the largest view of a folder. */
  static final List<Integer> SIZES = List.of(16, 24, 32, 48, 64, 128, 256);

  private static final int HEADER = 6;
  private static final int ENTRY = 16;

  private IconFiles() {}

  /**
   * @param arguments the directory in which {@code orgami.png} and {@code orgami.ico} are written
   */
  public static void main(String[] arguments) throws IOException {
    Path directory = Files.createDirectories(Path.of(arguments[0]));
    Files.write(directory.resolve("orgami.png"), png(SIZES.getLast()));
    Files.write(directory.resolve("orgami.ico"), ico(SIZES));
  }

  static byte[] png(int size) {
    return PngEncoder.encode(size, size, TrayPresence.icon(size, size));
  }

  /**
   * An icon file of Windows with one PNG image for each size: a header, one entry for each image,
   * then the images. Windows reads PNG images there since Vista.
   *
   * @param sizes from 1 to 256 pixels
   */
  static byte[] ico(List<Integer> sizes) {
    List<byte[]> images = new ArrayList<>();
    int offset = HEADER + ENTRY * sizes.size();
    int length = offset;
    for (int size : sizes) {
      byte[] image = png(size);
      images.add(image);
      length += image.length;
    }
    ByteBuffer file = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
    // Reserved; 1 for an icon, as 2 is a cursor; number of images.
    file.putShort((short) 0).putShort((short) 1).putShort((short) sizes.size());
    for (int i = 0; i < sizes.size(); i++) {
      // One byte each, in which 0 stands for 256.
      byte side = (byte) (int) sizes.get(i);
      file.put(side).put(side);
      // No palette; reserved; one plane; bits of a pixel.
      file.put((byte) 0).put((byte) 0).putShort((short) 1).putShort((short) 32);
      file.putInt(images.get(i).length).putInt(offset);
      offset += images.get(i).length;
    }
    images.forEach(file::put);
    return file.array();
  }
}
