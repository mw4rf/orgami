package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.StripPreferences.Side;

/** Where the strip goes, on screens that are invented. */
class StripFrameTest {
  /** A menu bar is above what a window may cover. */
  private static final Rectangle2D MAIN = new Rectangle2D(0, 25, 1440, 875);

  private static final Rectangle2D LEFT = new Rectangle2D(-1920, 0, 1920, 1080);
  private static final Rectangle2D SMALL = new Rectangle2D(0, 0, 480, 380);

  private static StripFrame on(List<Rectangle2D> screens, Side side, StripFrame before) {
    return StripFrame.on(screens, side, Optional.of(before), Optional.empty());
  }

  @Test
  void theFirstStripIsAgainstTheEdgeAndAsHighAsTheScreen() {
    for (Optional<Rectangle2D> window :
        List.of(
            Optional.<Rectangle2D>empty(),
            Optional.of(new Rectangle2D(200, 100, 1000, 700)),
            Optional.of(new Rectangle2D(9000, 100, 1000, 700)))) {
      assertEquals(
          new StripFrame(1080, 25, 360, 875),
          StripFrame.on(List.of(MAIN, LEFT), Side.RIGHT, Optional.empty(), window));
      assertEquals(
          new StripFrame(0, 25, 360, 875),
          StripFrame.on(List.of(MAIN, LEFT), Side.LEFT, Optional.empty(), window));
    }
  }

  @Test
  void theFirstStripIsOnTheScreenOfTheWindow() {
    Optional<Rectangle2D> window = Optional.of(new Rectangle2D(-900, 100, 1000, 700));
    assertEquals(
        new StripFrame(-360, 0, 360, 1080),
        StripFrame.on(List.of(MAIN, LEFT), Side.RIGHT, Optional.empty(), window));
    assertEquals(
        new StripFrame(-1920, 0, 360, 1080),
        StripFrame.on(List.of(MAIN, LEFT), Side.LEFT, Optional.empty(), window));
  }

  @Test
  void aStripThatIsInsideAScreenStaysWhereItWas() {
    for (StripFrame frame :
        List.of(new StripFrame(500, 200, 340, 500), new StripFrame(-1000, 60, 520, 900))) {
      assertEquals(frame, on(List.of(MAIN, LEFT), Side.RIGHT, frame));
    }
  }

  @Test
  void aStripIsBroughtInsideTheScreenThatHasMostOfIt() {
    List<Rectangle2D> both = List.of(MAIN, LEFT);
    assertEquals(
        new StripFrame(1100, 25, 340, 875),
        on(both, Side.LEFT, new StripFrame(1300, 0, 340, 1200)));
    assertEquals(
        new StripFrame(1100, 400, 340, 500),
        on(both, Side.LEFT, new StripFrame(1300, 700, 340, 500)));
    // Over two screens, it goes to one of them.
    assertEquals(
        new StripFrame(-400, 100, 400, 500),
        on(both, Side.LEFT, new StripFrame(-300, 100, 400, 500)));
    assertEquals(
        new StripFrame(0, 100, 400, 500), on(both, Side.LEFT, new StripFrame(-100, 100, 400, 500)));
  }

  @Test
  void aStripWhoseScreenIsGoneGoesToTheEdgeOfTheMainOne() {
    StripFrame before = new StripFrame(-1000, 60, 340, 700);
    assertEquals(new StripFrame(1100, 25, 340, 700), on(List.of(MAIN), Side.RIGHT, before));
    assertEquals(new StripFrame(0, 25, 340, 700), on(List.of(MAIN), Side.LEFT, before));
  }

  /** A window has a least height; its header is on the screen, where it can be moved. */
  @Test
  void aSmallScreenHasTheTopOfTheStrip() {
    assertEquals(
        new StripFrame(120, 0, 360, 400),
        StripFrame.on(List.of(SMALL), Side.RIGHT, Optional.empty(), Optional.empty()));
    assertEquals(
        new StripFrame(0, 0, 480, 400),
        on(List.of(SMALL), Side.RIGHT, new StripFrame(30, 90, 480, 900)));
  }
}
