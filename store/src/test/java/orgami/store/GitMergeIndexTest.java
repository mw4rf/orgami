package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitMergeIndexTest {
  @TempDir private Path git;

  @Test
  void deletesItselfAndItsLockAndNothingElse() throws IOException {
    for (String name : List.of("index", "index.lock", "orgami-merge-target")) {
      Files.writeString(git.resolve(name), "DIRC");
    }
    GitMergeIndex index = GitMergeIndex.forMaking(git);
    assertFalse(index.exists());
    Files.writeString(index.file(), "DIRC");
    Files.writeString(git.resolve(index.file().getFileName() + ".lock"), "");
    assertTrue(index.exists());

    assertTrue(index.remove());

    assertEquals(Set.of("index", "index.lock", "orgami-merge-target"), names());
    assertTrue(index.remove());
    assertTrue(GitMergeIndex.forTarget(git).remove());
    assertEquals(Set.of("index", "index.lock"), names());
  }

  @Test
  void leavesWhatIsNoFile() throws IOException {
    GitMergeIndex index = GitMergeIndex.forTarget(git);
    Files.createDirectory(index.file());

    assertFalse(index.remove());

    assertTrue(index.exists());
  }

  @Test
  void wantsAWholePath() {
    assertThrows(IllegalArgumentException.class, () -> GitMergeIndex.forTarget(Path.of(".git")));
  }

  private Set<String> names() throws IOException {
    try (Stream<Path> files = Files.list(git)) {
      return files.map(file -> file.getFileName().toString()).collect(Collectors.toSet());
    }
  }
}
