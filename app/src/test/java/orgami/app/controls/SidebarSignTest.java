package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import javafx.scene.image.PixelReader;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.testing.HeadlessFx;

/** The pointer that says no, which the platform of the tests cannot show. */
@ExtendWith(HeadlessFx.class)
class SidebarSignTest {
  @ParameterizedTest
  @ValueSource(ints = {24, 32, 48})
  void theSignIsARingWithABar(int size) {
    HeadlessFx.run(() -> {
      PixelReader pixels = SidebarDragging.sign(size).getPixelReader();
      int middle = size / 2;
      int black = pixels.getArgb(middle, middle);
      assertEquals(0xFF000000, black);
      assertEquals(black, pixels.getArgb(middle - 7, middle));
      assertEquals(black, pixels.getArgb(middle + 6, middle));
      assertNotEquals(black, pixels.getArgb(middle + 3, middle - 3));
      assertEquals(0, pixels.getArgb(0, 0), "nothing around it");
    });
  }
}
