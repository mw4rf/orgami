package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Tests of the guard itself, on temporary directories. */
class OrgFileGuardTest {
  @TempDir Path root;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "notes.org",
        "notes.org_archive",
        "NOTES.ORG",
        "Notes.Org_Archive",
        ".org",
        "notes.org~",
        "notes.org.~1~",
        "notes.org_archive~",
        "#notes.org#",
        "#notes.org_archive#",
        "engine/src/test/resources/deep/er/notes.org",
        // Names close to an allowed or a pruned directory, but not that directory.
        "fixtures-old/notes.org",
        "engine/fixtures/notes.org",
        "plan/notes.org",
        "oracle/notes.org",
        "builds/notes.org",
        "engine/.idea/notes.org",
      })
  void reportsMisplacedFile(String path) throws IOException {
    create(path);

    assertEquals(List.of(path), offences());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        // Allowed directories.
        "plan/examples/notes.org",
        "fixtures/notes.org",
        "fixtures/synthetic/deep/notes.org_archive",
        "oracle/cases/some-case/input.org",
        // Pruned directories.
        ".git/notes.org",
        ".gradle/notes.org",
        ".kotlin/notes.org",
        ".idea/notes.org",
        ".claude/worktrees/agent/notes.org",
        "build/notes.org",
        "engine/build/resources/test/demo/notes.org",
        // Other names.
        "org",
        "x.orgx",
        "x.org.txt",
        "notesorg",
        "org/orgami/Notes.java",
      })
  void acceptsOtherFile(String path) throws IOException {
    create(path);

    assertEquals(List.of(), offences());
  }

  @Test
  void reportsEveryMisplacedFileInOrder() throws IOException {
    create("b.org");
    create("a/z.org");
    create("fixtures/c.org");

    assertEquals(List.of("a/z.org", "b.org"), offences());
  }

  @Test
  void looksInsideDirectoryNamedLikeAnOrgFile() throws IOException {
    create("notes.org/inner.org");

    assertEquals(List.of("notes.org/inner.org"), offences());
  }

  @Test
  void reportsSymbolicLinksWithoutFollowingThem(@TempDir Path outside) throws IOException {
    Files.writeString(outside.resolve("target.org"), "* Heading\n");
    Files.createDirectories(root.resolve("fixtures"));
    Files.createSymbolicLink(root.resolve("file.org"), outside.resolve("target.org"));
    Files.createSymbolicLink(root.resolve("dangling.org"), outside.resolve("missing"));
    Files.createSymbolicLink(root.resolve("directory.org"), outside);
    Files.createSymbolicLink(root.resolve("fixtures/linked.org"), outside.resolve("target.org"));
    Files.createSymbolicLink(root.resolve("unguarded-name"), outside);

    assertEquals(
        List.of("dangling.org", "directory.org", "file.org", "fixtures/linked.org"), offences());
  }

  @Test
  void walksRootGivenAsSymbolicLink(@TempDir Path outside) throws IOException {
    create("notes.org");
    Path link = Files.createSymbolicLink(outside.resolve("link"), root);

    assertEquals(
        List.of("notes.org"),
        OrgFileGuard.findMisplacedOrgFiles(link, OrgFileGuard.ALLOWED_DIRECTORIES));
  }

  private void create(String path) throws IOException {
    Path file = root.resolve(path);
    Files.createDirectories(file.getParent());
    Files.writeString(file, "* Heading\n");
  }

  private List<String> offences() throws IOException {
    return OrgFileGuard.findMisplacedOrgFiles(root, OrgFileGuard.ALLOWED_DIRECTORIES);
  }
}
