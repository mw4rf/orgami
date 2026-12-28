package orgami.app.testing;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(HeadlessFx.class)
class SnapshotsTest {
  @Test
  void encoderKeepsEveryPixel() {
    int[] argb = {0xff000000, 0xffff0000, 0x8000ff00, 0x400000ff, 0x00000000, 0xffffffff};

    DecodedPng image = DecodedPng.decode(PngEncoder.encode(3, 2, argb));

    assertEquals(List.of(3, 2), List.of(image.width(), image.height()));
    assertArrayEquals(argb, image.argb());
  }

  @Test
  void componentTakesTheStylesheetsOfTheApplication() throws IOException {
    Pane component = HeadlessFx.call(() -> new Pane());
    HeadlessFx.run(() -> component.getStyleClass().add("navigation-pane"));

    Scene scene = Snapshots.show(component, 40, 30);
    Snapshots.Images images = Snapshots.save("test-component", scene);

    int[] light = DecodedPng.decode(Files.readAllBytes(images.light())).argb();
    int[] dark = DecodedPng.decode(Files.readAllBytes(images.dark())).argb();
    assertEquals(40 * 30, light.length);
    assertEquals(1, Arrays.stream(light).distinct().count());
    assertEquals(1, Arrays.stream(dark).distinct().count());
    assertNotEquals(light[0], dark[0]);
  }

  @Test
  void nodeIsCutOutOfItsScene() throws IOException {
    Pane node = HeadlessFx.call(() -> new Pane());
    HeadlessFx.run(() -> {
      node.setStyle("-fx-background-color: #123456");
      node.setMaxSize(20, 10);
    });
    Snapshots.show(HeadlessFx.call(() -> new StackPane(node)), 100, 100);

    Snapshots.Images images = Snapshots.save("test-node", node);

    DecodedPng image = DecodedPng.decode(Files.readAllBytes(images.dark()));
    assertEquals(List.of(20, 10), List.of(image.width(), image.height()));
    assertArrayEquals(new int[] {0xff123456}, Arrays.stream(image.argb()).distinct().toArray());
  }

  @Test
  void refusesWhatIsNotShowing() {
    Scene hidden = HeadlessFx.call(() -> new Scene(new Pane()));

    assertThrows(IllegalArgumentException.class, () -> Snapshots.save("hidden", hidden));
  }
}
