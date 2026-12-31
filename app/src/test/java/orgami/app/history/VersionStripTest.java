package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import javafx.geometry.Insets;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.Snapshots;
import orgami.engine.history.Version;

@ExtendWith(HeadlessFx.class)
class VersionStripTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
  private static final Messages MESSAGES = Messages.load(Language.ENGLISH);
  private static final VersionWords WORDS = new VersionWords(MESSAGES, TODAY, ZoneOffset.UTC);

  private final List<Integer> asked = new ArrayList<>();
  private VersionStrip strip;
  private Scene scene;

  @BeforeEach
  void show() {
    strip = HeadlessFx.call(() -> new VersionStrip(MESSAGES, asked::add));
    scene = Snapshots.show(strip, 600, 60);
  }

  /** Versions, each some hours before the one before. */
  static List<Version> versions(int count, Duration apart) {
    return IntStream.range(0, count)
        .mapToObj(i ->
            FakeVersions.version(
                i + 1,
                FakeVersions.LAST.minus(apart.multipliedBy(i)),
                i % 3 == 1
                    ? new Version.Origin.OtherAuthor("Ada")
                    : new Version.Origin.ThisMachine()))
        .toList();
  }

  private void on(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.awaitLayout(scene);
  }

  private VersionStrip.Mark mark(int index) {
    return HeadlessFx.call(() ->
        strip.marks().stream().filter(mark -> mark.index() == index).findFirst().orElseThrow());
  }

  private double x(int index) {
    VersionStrip.Mark mark = mark(index);
    return HeadlessFx.call(mark::getLayoutX);
  }

  @Test
  void theMarksOfADayComeAfterItsNameAndTheNewestIsAtTheRight() {
    on(() -> strip.show(versions(5, Duration.ofHours(7)), WORDS));

    // 13:32, 6:32 | 23:32, 16:32, 9:32
    assertEquals(2, HeadlessFx.call(() -> strip.days()).size());
    assertTrue(x(VersionStrip.NOW) > x(0));
    assertEquals(16, x(0) - x(1));
    assertTrue(x(1) - x(2) > 40, "the name of the day is between them");
    assertEquals(16, x(2) - x(3));
  }

  @Test
  void aMarkSaysItsDateAndItsOrigin() {
    on(() -> strip.show(versions(2, Duration.ofHours(7)), WORDS));

    String other = HeadlessFx.call(mark(1)::getAccessibleText);
    assertTrue(other.contains("12 December 2026") || other.contains("December 12"), other);
    assertTrue(other.endsWith("· Ada"), other);
    assertTrue(HeadlessFx.call(mark(0)::getAccessibleText).endsWith("· this machine"));
    assertEquals(
        "The note as it is now", HeadlessFx.call(mark(VersionStrip.NOW)::getAccessibleText));
  }

  @Test
  void theMarkOfTheVersionShownHasAnotherShapeAndIsWhatAScreenReaderIsToldOf() {
    on(() -> strip.show(versions(3, Duration.ofHours(7)), WORDS));
    on(() -> strip.select(1));

    HeadlessFx.run(() -> {
      VersionStrip.Mark mark =
          (VersionStrip.Mark) strip.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM);
      assertEquals(1, mark.index());
      assertEquals(true, mark.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
      assertEquals(4, strip.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT));
      Node other = (Node) strip.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, 1);
      assertEquals(false, other.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
      assertFalse(
          mark.getBackground()
              .getFills()
              .getFirst()
              .getInsets()
              .equals(
                  ((VersionStrip.Mark) other).getBackground().getFills().getFirst().getInsets()));
    });
  }

  private static Version named(Version version, String words) {
    return new Version(
        version.id(), version.instant(), version.origin(), Optional.of(words), Optional.empty());
  }

  /** Size and shape, so that it is told without its colour. */
  @Test
  void aVersionWithANameHasALargerMarkOfAnotherShapeAndItsWords() {
    List<Version> all = new ArrayList<>(versions(4, Duration.ofHours(1)));
    all.set(1, named(all.get(1), "Before the move"));
    String longer = "All that was said of the herons in the long winter by the lake";
    all.set(2, named(all.get(2), longer));
    on(() -> strip.show(all, WORDS));

    assertEquals(List.of("Before the move", longer), HeadlessFx.call(() -> strip.words()));
    assertTrue(HeadlessFx.call(mark(1)::getAccessibleText).startsWith("Before the move · "));
    VersionStrip.Mark plain = mark(0);
    VersionStrip.Mark marked = mark(1);
    VersionStrip.Mark next = mark(2);
    HeadlessFx.run(() -> {
      assertEquals(null, plain.getShape());
      assertTrue(marked.getShape() != null);
      assertTrue(height(marked) > height(plain));
      // The words are between the mark and the next one, however long they are.
      for (Node node : strip.lookupAll(".version-words")) {
        assertTrue(node.getLayoutBounds().getWidth() <= 120);
      }
      assertTrue(plain.getLayoutX() - marked.getLayoutX() > 60);
      assertTrue(marked.getLayoutX() - next.getLayoutX() <= 16 + 126);
    });
    // The one that is chosen keeps its shape, and is larger still.
    double before = HeadlessFx.call(() -> height(marked));
    on(() -> strip.select(1));
    VersionStrip.Mark shown = mark(1);
    assertTrue(HeadlessFx.call(() -> shown.getShape() != null && height(shown) > before));
    on(() -> strip.select(0));
    assertEquals(null, HeadlessFx.call(() -> strip.chosen().getShape()));
  }

  private static double height(VersionStrip.Mark mark) {
    Insets insets = mark.getBackground().getFills().getFirst().getInsets();
    return mark.getHeight() - insets.getTop() - insets.getBottom();
  }

  @Test
  void aClickAsksForTheVersion() {
    on(() -> strip.show(versions(3, Duration.ofHours(7)), WORDS));
    HeadlessFx.click(mark(2));
    HeadlessFx.click(mark(VersionStrip.NOW));
    assertEquals(List.of(2, VersionStrip.NOW), asked);
  }

  @Test
  void olderVersionsThatComeLaterMoveNothing() {
    List<Version> all = versions(200, Duration.ofHours(7));
    on(() -> strip.show(all.subList(0, 50), WORDS));
    on(() -> strip.select(30));
    double before = x(30);
    on(() -> strip.show(all, WORDS));
    assertEquals(before, x(30));
    assertEquals(30, HeadlessFx.call(() -> strip.chosen().index()));
  }

  @Test
  void theVersionShownIsAlwaysInSight() {
    on(() -> strip.show(versions(1000, Duration.ofHours(7)), WORDS));
    for (int index : new int[] {999, 500, 3, 640, VersionStrip.NOW}) {
      on(() -> strip.select(index));
      double x = x(index);
      assertTrue(x >= 0 && x + 16 <= 600, index + " is at " + x);
      assertTrue(HeadlessFx.call(() -> strip.marks().size()) < 45);
    }
  }

  /** Durations are printed for the report; a busy machine must not fail the test. */
  @Test
  void aThousandVersionsHaveFewNodes() {
    List<Version> all = versions(1000, Duration.ofHours(7));
    on(() -> strip.show(all, WORDS));
    PulseRecorder.Work steps =
        PulseRecorder.record(scene, 60, 300, pulse -> strip.select(pulse * 37 % 1000));
    PulseRecorder.Work lists =
        PulseRecorder.record(
            scene, 60, 300, pulse -> strip.show(all.subList(pulse % 2, 1000), WORDS));
    System.out.println("VersionStrip: 1000 versions, another one per pulse: " + steps);
    System.out.println("VersionStrip: 1000 versions, another list per pulse: " + lists);
    int nodes = HeadlessFx.call(() -> strip.getChildrenUnmodifiable().size());
    System.out.println("VersionStrip: " + nodes + " nodes");
    assertTrue(nodes < 60, nodes + " nodes");
  }
}
