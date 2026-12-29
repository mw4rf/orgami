package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
