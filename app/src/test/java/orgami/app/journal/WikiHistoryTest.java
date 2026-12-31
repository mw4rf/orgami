package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.engine.links.FileMove;

class WikiHistoryTest {
  private static final Path POND = Path.of("/notes/pond.org");
  private static final Path BIRDS = Path.of("/notes/birds.org");
  private static final Path TREES = Path.of("/notes/trees.org");

  private final Set<Path> files = new HashSet<>(List.of(POND, BIRDS, TREES));
  private final WikiHistory history = new WikiHistory();

  private Optional<Path> step(int direction) {
    return history.step(direction, files::contains) ? history.current() : Optional.empty();
  }

  @Test
  void itWalksBackAndForward() {
    assertEquals(Optional.empty(), history.current());
    assertEquals(Optional.empty(), step(-1));
    history.visit(POND);
    history.visit(POND);
    assertEquals(Optional.empty(), step(-1));
    history.visit(BIRDS);
    history.visit(TREES);
    assertEquals(Optional.of(BIRDS), step(-1));
    assertEquals(Optional.of(POND), step(-1));
    assertEquals(Optional.empty(), step(-1));
    assertEquals(Optional.of(BIRDS), step(1));
    history.visit(POND);
    assertFalse(history.canStep(1, files::contains), "another way was taken");
    assertEquals(Optional.of(BIRDS), step(-1));
  }

  @Test
  void aPageComesBackWhereItWasLeft() {
    history.visit(POND);
    history.leave(OptionalInt.of(120));
    history.visit(BIRDS);
    assertEquals(OptionalInt.empty(), history.top());
    step(-1);
    assertEquals(OptionalInt.of(120), history.top());
  }

  @Test
  void aPageThatIsGoneIsNoStep() {
    history.visit(POND);
    history.visit(BIRDS);
    history.visit(POND);
    files.remove(BIRDS);
    assertFalse(history.canStep(-1, files::contains), "it would be the same page");
    history.visit(TREES);
    files.remove(TREES);
    assertTrue(history.canStep(-1, files::contains));
    assertEquals(Optional.of(POND), step(-1));
  }

  @Test
  void aFileKeepsItsVisitsUnderItsNewPath() {
    history.visit(POND);
    history.visit(BIRDS);
    Path lake = Path.of("/notes/lake.org");
    history.moved(new FileMove(POND, lake));
    files.remove(POND);
    files.add(lake);
    assertEquals(Optional.of(lake), step(-1));
  }
}
