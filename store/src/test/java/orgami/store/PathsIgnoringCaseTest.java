package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Without this, {@code :store:testIgnoringCase} could test nothing more than {@code test}. */
class PathsIgnoringCaseTest {
  private static final Path LOWER = Path.of("org", "sub").toAbsolutePath();
  private static final Path UPPER = Path.of("org", "SUB").toAbsolutePath();

  @Test
  @EnabledIfSystemProperty(named = "orgami.paths", matches = "ignoring-case")
  void pathsAreEqualWhateverTheirLetterCase() {
    assertEquals(LOWER, UPPER);
    assertEquals(LOWER.hashCode(), UPPER.hashCode());
    assertEquals(0, LOWER.compareTo(UPPER));
    assertTrue(UPPER.resolve("x").startsWith(LOWER));
    assertEquals("x", LOWER.relativize(UPPER.resolve("x")).toString());
    assertNotEquals(LOWER.toString(), UPPER.toString());
  }

  /** The two questions of the store, on every system. */
  @Test
  void theSameLettersAndAlikeAreTwoThings() {
    assertFalse(FileNames.same(LOWER, UPPER));
    assertTrue(FileNames.same(LOWER, LOWER.resolveSibling("sub")));
    assertTrue(FileNames.alike(LOWER, UPPER));
    assertFalse(FileNames.alike(LOWER, LOWER.resolveSibling("other")));
  }
}
