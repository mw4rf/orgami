package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.GitIndexLock.Removal;
import orgami.store.GitIndexLock.Seen;

class GitIndexLockTest {
  /** What Windows and FAT tell of a file does not have its identity. */
  private static final FileOps WITHOUT_IDENTITY = new RealFileOps(false);

  private Path git;
  private Path file;

  @BeforeEach
  void create(@TempDir Path temporary) throws IOException {
    git = Files.createDirectory(temporary.resolve(".git"));
    file = Files.writeString(git.resolve("index.lock"), "DIRC");
    Files.writeString(git.resolve("index"), "DIRC");
    Files.writeString(git.resolve("HEAD.lock"), "");
  }

  private Set<Path> names() throws IOException {
    try (Stream<Path> files = Files.list(git)) {
      return Set.copyOf(files.map(Path::getFileName).toList());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theLockThatWasSeenIsDeletedAndNothingElse(boolean system) throws IOException {
    GitIndexLock lock = new GitIndexLock(system ? new RealFileOps() : WITHOUT_IDENTITY, git, false);

    assertEquals(Optional.of(Removal.REMOVED), lock.remove(lock.look().orElseThrow()));

    assertEquals(Set.of(Path.of("index"), Path.of("HEAD.lock")), names());
    assertTrue(lock.look().isEmpty());
  }

  @Test
  void aLockOfAnotherSizeIsLeft() throws IOException {
    GitIndexLock lock = new GitIndexLock(WITHOUT_IDENTITY, git, false);
    FileTime time = Files.getLastModifiedTime(file);
    Seen seen = lock.look().orElseThrow();
    Files.writeString(file, "DIRC2");
    Files.setLastModifiedTime(file, time);

    assertEquals(Optional.of(Removal.CHANGED), lock.remove(seen));
    assertTrue(Files.exists(file));
  }

  @Test
  void aLockOfAnotherTimeIsLeft() throws IOException {
    GitIndexLock lock = new GitIndexLock(WITHOUT_IDENTITY, git, false);
    Seen seen = lock.look().orElseThrow();
    FileTime time = Files.getLastModifiedTime(file);
    Files.setLastModifiedTime(file, FileTime.fromMillis(time.toMillis() + 10));

    assertEquals(Optional.of(Removal.CHANGED), lock.remove(seen));
    assertTrue(Files.exists(file));
  }

  @Test
  void aLockThatIsGoneNeedsNoWord() throws IOException {
    GitIndexLock lock = new GitIndexLock(git, false);
    Seen seen = lock.look().orElseThrow();
    Files.delete(file);

    assertEquals(Optional.empty(), lock.remove(seen));
  }

  @Test
  void aDryRunChangesNothing() {
    List<Kind> calls = new ArrayList<>();
    GitIndexLock lock =
        new GitIndexLock(
            new FaultyFileOps(
                new RealFileOps(),
                call -> {
                  calls.add(call.kind());
                  return Action.PASS;
                }),
            git,
            true);

    assertEquals(Optional.of(Removal.DRY_RUN), lock.remove(lock.look().orElseThrow()));

    assertTrue(Files.exists(file));
    assertFalse(calls.contains(Kind.DELETE));
  }

  @Test
  void aRefusalOfTheFileSystemIsSaid() {
    GitIndexLock lock =
        new GitIndexLock(
            new FaultyFileOps(
                new RealFileOps(),
                call -> call.kind() == Kind.DELETE ? Action.FAIL_WITHOUT_EFFECT : Action.PASS),
            git,
            false);

    assertEquals(Optional.of(Removal.REFUSED), lock.remove(lock.look().orElseThrow()));
    assertTrue(Files.exists(file));
  }

  /** The caller takes it for one that is there, so nobody takes it for a lock of orgami. */
  @Test
  void aLockThatCannotBeLookedAtIsThereAndIsLeft() {
    GitIndexLock lock =
        new GitIndexLock(
            new FaultyFileOps(
                new RealFileOps(),
                call -> call.index() == 0 ? Action.FAIL_WITHOUT_EFFECT : Action.PASS),
            git,
            false);

    assertEquals(Optional.of(Removal.UNREADABLE), lock.remove(lock.look().orElseThrow()));
    assertTrue(Files.exists(file));
  }

  @Test
  void aLinkIsNoLockOfGit() throws IOException {
    Files.delete(file);
    Systems.link(file, git.resolve("index"));
    GitIndexLock lock = new GitIndexLock(git, false);

    assertEquals(Optional.of(Removal.UNREADABLE), lock.remove(lock.look().orElseThrow()));
    assertTrue(Files.exists(file, LinkOption.NOFOLLOW_LINKS));
  }
}
