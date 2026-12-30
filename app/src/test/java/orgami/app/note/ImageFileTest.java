package orgami.app.note;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import javafx.scene.image.Image;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.note.ImageFile.Size;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PngEncoder;

@ExtendWith(HeadlessFx.class)
class ImageFileTest {
  /** 8 by 4 pixels. */
  private static final byte[] JPEG =
      Base64.getMimeDecoder()
          .decode(
              """
              /9j/4AAQSkZJRgABAgAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwg
              JC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/wAALCAAEAAgBAREA/8QAHwAAAQUBAQEBAQEAAAAA
              AAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEI
              I0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1
              dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi
              4+Tl5ufo6erx8vP09fb3+Pn6/9oACAEBAAA/APn+v//Z


              """);

  /** 6 by 3 pixels: a red picture, then a blue one. */
  private static final byte[] GIF =
      Base64.getDecoder()
          .decode(
              "R0lGODlhBgADAPAAAP8AAP8AACwAAAAABgADAEAICQABCBxIsODAgAAsAAAAAAYAAwDAAAD/AAD/CAkAAQgcSLDg"
                  + "wIAAOw==");

  @TempDir private Path directory;

  private Path file(byte[] content) throws IOException {
    return Files.write(directory.resolve("image"), content);
  }

  private static byte[] png(int width, int height) {
    return PngEncoder.encode(width, height, new int[width * height]);
  }

  @Test
  void theSizeIsReadFromTheStartOfTheFile() throws IOException {
    assertEquals(new Size(300, 20), ImageFile.size(file(png(300, 20))));
    assertEquals(new Size(8, 4), ImageFile.size(file(JPEG)));
    assertEquals(new Size(6, 3), ImageFile.size(file(GIF)));
    assertEquals(new Size(300, 20), ImageFile.size(file(Arrays.copyOf(png(300, 20), 24))));
  }

  @Test
  void whatIsNoImageIsRefused() throws IOException {
    for (byte[] content :
        new byte[][] {
          {},
          "<svg></svg>".getBytes(),
          Arrays.copyOf(png(3, 2), 20),
          Arrays.copyOf(JPEG, 40),
          Arrays.copyOf(GIF, 8)
        }) {
      Path file = file(content);
      assertThrows(IOException.class, () -> ImageFile.size(file));
    }
    // The start is right and the rest is missing.
    for (byte[] content : new byte[][] {Arrays.copyOf(png(3, 2), 30), Arrays.copyOf(GIF, 20)}) {
      Path file = file(content);
      assertThrows(IOException.class, () -> ImageFile.decode(file, 3));
    }
  }

  @Test
  void anImageIsDecodedAtTheWidthThatIsAskedFor() throws IOException {
    Image image = ImageFile.decode(file(png(400, 200)), 100);
    assertEquals(100, image.getWidth());
    assertEquals(50, image.getHeight());
    assertEquals(8, ImageFile.decode(file(JPEG), 8).getWidth());
  }

  @Test
  void ofAnAnimatedGifTheFirstPictureIsShown() throws IOException {
    Image image = ImageFile.decode(file(GIF), 6);
    assertEquals(0xFFFF0000, image.getPixelReader().getArgb(2, 1));
    assertTrue(ImageFile.firstPicture(GIF).length < GIF.length);
  }

  @Test
  void theWidthsThatAreDecodedAreInStepsAndHaveLimits() {
    assertEquals(256, new Size(5000, 4000).decoded(10));
    assertEquals(768, new Size(5000, 4000).decoded(600));
    assertEquals(300, new Size(300, 200).decoded(600));
    assertEquals(8192, new Size(20_000, 100).decoded(20_000));
    assertEquals(819, new Size(2_000, 20_000).decoded(2_000));
  }

  @Test
  void anImageThatIsTooLargeIsKnownBeforeItIsDecoded() {
    assertFalse(new Size(5000, 4000).isTooLarge());
    assertTrue(new Size(100_000, 100_000).isTooLarge());
  }
}
