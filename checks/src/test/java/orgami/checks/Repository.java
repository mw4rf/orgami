package orgami.checks;

import java.nio.file.Files;
import java.nio.file.Path;

/** Location of the repository under check, given by the build. */
final class Repository {
  private static final String ROOT_PROPERTY = "orgami.repositoryRoot";

  private Repository() {}

  /**
   * Returns the repository root. Fails if the build did not provide it or if it is not the root, so
   * that a wrong path cannot make the checks pass on nothing.
   */
  static Path root() {
    String value = System.getProperty(ROOT_PROPERTY);
    if (value == null) {
      throw new IllegalStateException(ROOT_PROPERTY + " is not set; run the tests with ./og");
    }
    Path root = Path.of(value);
    if (!Files.isRegularFile(root.resolve("settings.gradle.kts"))) {
      throw new IllegalStateException("not the repository root: " + root);
    }
    return root;
  }
}
