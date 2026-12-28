package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javafx.application.ColorScheme;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.SplitPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Background;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.DecodedPng;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

@ExtendWith(HeadlessFx.class)
class MainWindowTest {
  private Stage stage;
  private Scene scene;

  @BeforeEach
  void showWindow() {
    // The menu of the system is fixed so that the tests see the same window on every host.
    stage = HeadlessFx.call(() -> new MainWindow(StageStyle.EXTENDED, () -> true).stage());
    scene = HeadlessFx.call(stage::getScene);
    HeadlessFx.show(stage, 960, 700);
  }

  @Test
  void showsThreePanesSideBySide() {
    List<Bounds> panes =
        HeadlessFx.call(() ->
            panes().getItems().stream()
                .map(pane -> pane.localToScene(pane.getLayoutBounds()))
                .toList());

    assertEquals(3, panes.size());
    assertEquals(panes.get(0), boundsOf(".navigation-pane"));
    assertEquals(panes.get(1), boundsOf(".content-pane"));
    assertEquals(panes.get(2), boundsOf(".detail-pane"));
    assertTrue(panes.stream().allMatch(b -> b.getWidth() > 0 && b.getHeight() > 0), "" + panes);
    assertTrue(panes.get(0).getMaxX() <= panes.get(1).getMinX(), "" + panes);
    assertTrue(panes.get(1).getMaxX() <= panes.get(2).getMinX(), "" + panes);
  }

  @Test
  void draggingADividerResizesThePanes() {
    double width = boundsOf(".navigation-pane").getWidth();
    double contentRight = boundsOf(".content-pane").getMaxX();
    Node divider =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".split-pane-divider").stream()
                .min(Comparator.comparingDouble(Node::getLayoutX))
                .orElseThrow());

    HeadlessFx.drag(divider, 60, 0);

    assertEquals(width + 60, boundsOf(".navigation-pane").getWidth(), 1);
    assertEquals(contentRight, boundsOf(".content-pane").getMaxX(), 1);
  }

  @Test
  void shortcutClosesTheWindow() {
    HeadlessFx.typeShortcut(KeyCode.W);

    assertFalse(HeadlessFx.call(stage::isShowing));
  }

  @Test
  void stylesheetFollowsTheColorScheme() {
    selectScheme(ColorScheme.LIGHT);
    assertEquals(List.of(Theme.LIGHT.url()), stylesheets());
    Background light = navigationBackground();

    selectScheme(ColorScheme.DARK);
    assertEquals(List.of(Theme.DARK.url()), stylesheets());
    assertNotEquals(light, navigationBackground());

    selectScheme(ColorScheme.LIGHT);
    assertEquals(List.of(Theme.LIGHT.url()), stylesheets());
    assertEquals(light, navigationBackground());
  }

  @Test
  void extendedStyleFallsBackToDecoratedWhereUnsupported() {
    // The headless platform has no extended windows, whatever the host.
    assertFalse(HeadlessFx.call(() -> Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW)));

    assertEquals(StageStyle.DECORATED, HeadlessFx.call(stage::getStyle));
    assertTrue(
        HeadlessFx.call(
            () -> scene.getRoot().lookupAll("*").stream().noneMatch(HeaderBar.class::isInstance)),
        "header bar in a decorated window");
  }

  @Test
  void rendersInBothAppearances() throws IOException {
    Snapshots.Images images = Snapshots.save("main-window", scene);

    DecodedPng light = DecodedPng.decode(Files.readAllBytes(images.light()));
    DecodedPng dark = DecodedPng.decode(Files.readAllBytes(images.dark()));
    for (DecodedPng image : List.of(light, dark)) {
      assertEquals(HeadlessFx.call(scene::getWidth), image.width());
      assertEquals(HeadlessFx.call(scene::getHeight), image.height());
      assertTrue(Arrays.stream(image.argb()).distinct().count() > 1, "uniform image");
    }
    assertFalse(Arrays.equals(light.argb(), dark.argb()), "same image in light and dark");
  }

  private SplitPane panes() {
    return (SplitPane) scene.lookup(".split-pane");
  }

  private Bounds boundsOf(String selector) {
    return HeadlessFx.call(() -> {
      Node node = scene.lookup(selector);
      return node.localToScene(node.getLayoutBounds());
    });
  }

  private void selectScheme(ColorScheme scheme) {
    HeadlessFx.run(() -> scene.getPreferences().setColorScheme(scheme));
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> stylesheets() {
    return HeadlessFx.call(() -> List.copyOf(scene.getStylesheets()));
  }

  private Background navigationBackground() {
    return HeadlessFx.call(() -> ((Region) scene.lookup(".navigation-pane")).getBackground());
  }
}
