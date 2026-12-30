package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.testing.DecodedPng;

/** The icon files of the packages for Linux and Windows. */
class IconFilesTest {
  @Test
  void theFileOfWindowsHoldsEverySizeOneAfterTheOther() {
    List<Integer> sizes = IconFiles.SIZES;
    byte[] bytes = IconFiles.ico(sizes);
    ByteBuffer file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);

    assertEquals(0, file.getShort());
    assertEquals(1, file.getShort(), "an icon, not a cursor");
    assertEquals(sizes.size(), file.getShort());
    int end = 6 + 16 * sizes.size();
    for (int size : sizes) {
      assertEquals(size % 256, Byte.toUnsignedInt(file.get()), "width");
      assertEquals(size % 256, Byte.toUnsignedInt(file.get()), "height");
      assertEquals(0, file.getShort(), "no palette, nothing in the reserved byte");
      assertEquals(1, file.getShort(), "planes");
      assertEquals(32, file.getShort(), "bits of a pixel");
      int length = file.getInt();
      int offset = file.getInt();
      assertEquals(end, offset, "no gap and no overlap");
      end = offset + length;

      DecodedPng image = DecodedPng.decode(Arrays.copyOfRange(bytes, offset, end));
      assertEquals(size, image.width());
      assertEquals(size, image.height());
      assertArrayEquals(TrayPresence.icon(size, size), image.argb());
    }
    assertEquals(bytes.length, end);
  }

  @Test
  void theBuildFindsBothFiles(@TempDir Path directory) throws IOException {
    Path icons = directory.resolve("new/icons");
    IconFiles.main(new String[] {icons.toString()});

    byte[] png = Files.readAllBytes(icons.resolve("orgami.png"));
    assertEquals(256, DecodedPng.decode(png).width());
    assertArrayEquals(
        IconFiles.ico(IconFiles.SIZES), Files.readAllBytes(icons.resolve("orgami.ico")));
  }
}
