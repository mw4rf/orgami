package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WorkspaceSettingsTest {
  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '"',
      value = {
        "**/*.org, a.org, true",
        "**/*.org, a/b/c.org, true",
        "**/*.org, a.org_archive, false",
        "**/.*, .git, true",
        "**/.*, a/.hidden.org, true",
        "**/.*, a.org, false",
        "*.org, a/b.org, false",
        "a/**, a/b/c.org, true",
        "a/**, a, false",
        "a/**/b.org, a/b.org, true",
        "a/**/b.org, a/x/y/b.org, true",
        "a**/b.org, a/b.org, true",
        "\"**/*.{org,txt}\", a.txt, true",
        "\"{**/x,y}\", a/x, true",
        "\"\\{/**/x\", {/x, true",
        "[ab].org, b.org, true",
      })
  void globsMatchPathsRelativeToTheRoot(String glob, Path path, boolean expected) {
    assertEquals(expected, new PathPatterns(List.of(glob)).match(path));
  }

  @Test
  void unusableValuesAreRefused() {
    Path root = Path.of("/org").toAbsolutePath();
    List<String> none = List.of();

    refused(List.of(Path.of("org")), none, none, none, 0);
    refused(List.of(root), List.of("[a"), none, none, 0);
    refused(List.of(root), none, List.of("{a"), none, 0);
    refused(List.of(root), none, none, List.of("a\\"), 0);
    refused(List.of(root), none, none, none, -1);
  }

  private static void refused(
      List<Path> roots,
      List<String> include,
      List<String> exclude,
      List<String> archives,
      long limit) {
    assertThrows(
        IllegalArgumentException.class,
        () -> new WorkspaceSettings(roots, include, exclude, archives, limit));
  }
}
