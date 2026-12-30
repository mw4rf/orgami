package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ApplicationFileTest {
  @TempDir private Path directory;
  private ApplicationFile file;

  @BeforeEach
  void describe() {
    file = new ApplicationFile(directory.resolve("new/deep/preferences.toml"));
  }

  @Test
  void anAbsentFileIsMadeWithItsDirectoriesThenReplaced() throws IOException {
    assertEquals(Optional.empty(), file.read());

    file.write(bytes("a = 1\n"), Optional.empty());
    assertArrayEquals(bytes("a = 1\n"), file.read().orElseThrow());

    file.write(bytes("a = 2\n"), file.read());
    assertArrayEquals(bytes("a = 2\n"), Files.readAllBytes(file.path()));
    assertEquals(List.of("preferences.toml"), names());
  }

  @Test
  void whatAnotherProgramWroteMeanwhileStays() throws IOException {
    file.write(bytes("a = 1\n"), Optional.empty());

    assertThrows(IOException.class, () -> file.write(bytes("b"), Optional.of(bytes("a = 0\n"))));
    assertThrows(IOException.class, () -> file.write(bytes("b"), Optional.empty()));

    assertArrayEquals(bytes("a = 1\n"), file.read().orElseThrow());
    assertEquals(List.of("preferences.toml"), names());
  }

  /** The second attempt, in the next session, relies on nothing that the first did not flush. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void whateverHappensTheFileIsOldOrNewAndASecondAttemptLasts(boolean exists)
      throws FileOpsException {
    Path path = Path.of("/home/new/deep/preferences.toml").toAbsolutePath();
    byte[] old = bytes("a = 1\n");
    byte[] content = bytes("a = 2\n");
    CrashMatrix.Counts counts =
        CrashMatrix.check(
            () -> {
              MemoryFileOps drive = new MemoryFileOps(WriteSequence.CLOCK);
              drive.putDirectory(exists ? path.getParent() : Path.of("/home").toAbsolutePath());
              if (exists) {
                drive.putFile(path, old);
              }
              return drive;
            },
            ops -> attempt(ops, path, content),
            (run, drive, powerLost) -> {
              Optional<String> found = read(drive, path);
              Optional<String> before =
                  exists ? Optional.of(new String(old, StandardCharsets.UTF_8)) : Optional.empty();
              Optional<String> after = Optional.of(new String(content, StandardCharsets.UTF_8));
              assertTrue(found.equals(before) || found.equals(after), "neither old nor new");
              if (run.result().orElse(false)) {
                assertEquals(after, found);
              }
              if (!found.equals(after)) {
                assertTrue(attempt(drive, path, content), "a second attempt");
                for (MemoryFileOps survivor : drive.afterPowerLoss()) {
                  assertEquals(after, read(survivor, path), "written, then lost");
                }
              }
            },
            2);
    assertTrue(counts.stopped() > 10, counts::toString);
  }

  /** Returns whether the file is said to be written. */
  private static boolean attempt(FileOps ops, Path path, byte[] content) {
    try {
      ApplicationFile file = new ApplicationFile(ops, path);
      file.write(content, file.read());
      return true;
    } catch (IOException e) {
      return false;
    }
  }

  private static Optional<String> read(FileOps ops, Path path) throws FileOpsException {
    try {
      return Optional.of(WriteSequence.text(ops, path));
    } catch (FileOpsException e) {
      assertEquals(FileOpsException.Kind.NOT_FOUND, e.kind());
      return Optional.empty();
    }
  }

  @Test
  void onlyATomlFileIsOne() {
    for (String name : List.of("notes.org", "notes.org_archive", "preferences")) {
      assertThrows(
          IllegalArgumentException.class, () -> new ApplicationFile(directory.resolve(name)));
    }
    assertThrows(IllegalArgumentException.class, () -> new ApplicationFile(Path.of("a.toml")));
  }

  private List<String> names() throws IOException {
    try (Stream<Path> files = Files.list(file.path().getParent())) {
      return files.map(path -> path.getFileName().toString()).toList();
    }
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
