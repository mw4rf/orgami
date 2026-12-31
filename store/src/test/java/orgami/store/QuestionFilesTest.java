package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

@DisabledOnOs(OS.WINDOWS)
class QuestionFilesTest {
  /** Above every number that a system gives to a process. */
  private static final String GONE = "999999999999-1.sock";

  /** Short, as the path of a socket has to be. */
  private Path parent;

  private Path directory;
  private QuestionFiles files;

  @BeforeEach
  void prepare() throws IOException {
    parent = Files.createTempDirectory(Path.of("/tmp"), "orgami");
    directory = parent.resolve("data/ask");
    files = new QuestionFiles(directory);
  }

  @AfterEach
  void clean() throws IOException {
    try (Stream<Path> all = Files.walk(parent)) {
      for (Path path : all.sorted(java.util.Comparator.reverseOrder()).toList()) {
        Files.delete(path);
      }
    }
  }

  private static void makeSocket(Path path) throws IOException {
    // The file stays when the channel is closed, as after a program that was killed.
    try (ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
      server.bind(UnixDomainSocketAddress.of(path));
    }
  }

  private static String permissions(Path path) throws IOException {
    return PosixFilePermissions.toString(Files.getPosixFilePermissions(path));
  }

  @Test
  void onlyTheOwnerCanUseASocket() throws IOException {
    Path socket = files.newSocket();
    makeSocket(socket);

    files.protect(socket);

    assertEquals("rw-------", permissions(socket));
    assertEquals("rwx------", permissions(directory));
    files.remove(socket);
    assertFalse(Files.exists(socket, LinkOption.NOFOLLOW_LINKS));
    files.remove(socket);
  }

  @Test
  void deletesTheSocketsOfProcessesThatAreGoneAndNothingElse() throws IOException {
    Path mine = files.newSocket();
    makeSocket(mine);
    makeSocket(directory.resolve(GONE));
    Path file = Files.writeString(directory.resolve("999999999998-1.sock"), "a file");
    Path other = directory.resolve("other.sock");
    makeSocket(other);

    Path next = files.newSocket();

    assertNotEquals(mine, next);
    assertTrue(Files.exists(mine));
    assertFalse(Files.exists(directory.resolve(GONE)));
    assertTrue(Files.exists(file));
    assertTrue(Files.exists(other));
    assertThrows(IllegalArgumentException.class, () -> files.remove(other));
    assertThrows(IllegalArgumentException.class, () -> files.remove(parent.resolve(GONE)));
  }

  @Test
  void theScriptIsReplacedAsAWholeWhenItsTextChanges() throws IOException {
    Path script = files.script("one");
    Object first = Files.readAttributes(script, "unix:ino").get("ino");

    assertEquals(script, files.script("one"));
    assertEquals(first, Files.readAttributes(script, "unix:ino").get("ino"));
    files.script("two");

    assertEquals("two", Files.readString(script));
    assertEquals("rwx------", permissions(script));
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rw-------"));
    files.script("two");
    assertEquals("rwx------", permissions(script));
    try (Stream<Path> all = Files.list(directory)) {
      assertEquals(1, all.count());
    }
  }
}
