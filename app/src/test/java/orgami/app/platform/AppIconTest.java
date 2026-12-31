package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.testing.HeadlessFx;

/** The icon of the windows and of the tray, and the files that the packages are made with. */
@ExtendWith(HeadlessFx.class)
class AppIconTest {
  /** The tests run in the directory of the module. */
  private static final Path PACKAGING = Path.of("packaging", "icons");

  @ParameterizedTest
  @EnumSource(
      value = OperatingSystem.class,
      names = {"WINDOWS", "LINUX"})
  void aWindowHasTheIconInEverySize(OperatingSystem system) {
    List<Image> icons = iconsOn(system);

    assertEquals(AppIcon.SIZES, icons.stream().map(icon -> (int) icon.getWidth()).toList());
    for (Image icon : icons) {
      int size = (int) icon.getWidth();
      assertFalse(icon.isError());
      assertEquals(size, icon.getHeight());
      assertEquals(0, icon.getPixelReader().getArgb(0, 0) >>> 24, "a corner is clear");
      assertEquals(
          0xfffbf7f0,
          icon.getPixelReader().getArgb(size * 3 / 4, size * 3 / 4),
          "paper of " + size);
    }
  }

  @Test
  void onMacOsTheBundleHasTheIcon() {
    assertTrue(iconsOn(OperatingSystem.MACOS).isEmpty());
  }

  private static List<Image> iconsOn(OperatingSystem system) {
    return HeadlessFx.call(() -> {
      Stage stage = new Stage();
      AppIcon.install(stage, system);
      return List.copyOf(stage.getIcons());
    });
  }

  @ParameterizedTest
  @CsvSource({"1, 16", "16, 16", "20, 24", "22, 24", "24, 24", "40, 48", "256, 256", "512, 256"})
  void aTrayGetsAnImageThatIsLargeEnough(int pixels, int size) {
    assertEquals(size, AppIcon.sizeFor(pixels));
  }

  @Test
  void theFileOfWindowsHasTheSameImages() throws IOException {
    byte[] bytes = Files.readAllBytes(PACKAGING.resolve("orgami.ico"));
    ByteBuffer file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);

    assertEquals(0, file.getShort());
    assertEquals(1, file.getShort(), "an icon, not a cursor");
    assertEquals(AppIcon.SIZES.size(), file.getShort());
    for (int size : AppIcon.SIZES) {
      // One byte each, in which 0 stands for 256.
      assertEquals(size % 256, Byte.toUnsignedInt(file.get()), "width");
      assertEquals(size % 256, Byte.toUnsignedInt(file.get()), "height");
      assertEquals(0, file.getShort(), "no palette, nothing in the reserved byte");
      assertEquals(1, file.getShort(), "planes");
      assertEquals(32, file.getShort(), "bits of a pixel");
      int length = file.getInt();
      int offset = file.getInt();
      assertArrayEquals(
          png(size), Arrays.copyOfRange(bytes, offset, offset + length), "image of " + size);
    }
  }

  @Test
  void theFileOfLinuxIsTheLargestImage() throws IOException {
    assertArrayEquals(
        png(AppIcon.SIZES.getLast()), Files.readAllBytes(PACKAGING.resolve("orgami.png")));
  }

  /** From 16 to 512 points, each for screens with one and with two pixels to a point. */
  @Test
  void theFileOfMacOsHasEverySizeOfTheFinderAndTheDock() throws IOException {
    ByteBuffer file = ByteBuffer.wrap(Files.readAllBytes(PACKAGING.resolve("orgami.icns")));

    assertEquals("icns", type(file));
    assertEquals(file.capacity(), file.getInt());
    Set<String> types = new TreeSet<>();
    while (file.hasRemaining()) {
      types.add(type(file));
      file.position(file.position() - Integer.BYTES + file.getInt());
    }
    // 128, 256 and 512 points, then the same and 16 and 32 points with twice the pixels.
    assertTrue(
        types.containsAll(Set.of("ic07", "ic08", "ic09", "ic10", "ic11", "ic12", "ic13", "ic14")),
        types.toString());
  }

  private static String type(ByteBuffer file) {
    byte[] name = new byte[4];
    file.get(name);
    return new String(name, StandardCharsets.US_ASCII);
  }

  private static byte[] png(int size) throws IOException {
    try (InputStream stream = AppIcon.open(size)) {
      return stream.readAllBytes();
    }
  }
}
