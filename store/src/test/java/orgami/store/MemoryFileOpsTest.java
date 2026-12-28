package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class MemoryFileOpsTest extends FileOpsContract {
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Path DIRECTORY = Path.of("/org/files");
  private static final Path FILE = DIRECTORY.resolve("file");

  private Instant now = START;
  private final MemoryFileOps memory = new MemoryFileOps(() -> now);

  MemoryFileOpsTest() {
    memory.putDirectory(DIRECTORY);
  }

  @Override
  FileOps ops() {
    return memory;
  }

  @Override
  Path directory() {
    return DIRECTORY;
  }

  @Override
  void putLink(Path link, Path target) {
    memory.putLink(link, target);
  }

  @Test
  void timeIsTheCallers() throws FileOpsException {
    memory.create(FILE);
    now = START.plusSeconds(5);
    memory.append(FILE, bytes("x"));
    assertEquals(now, memory.stat(FILE).modified());

    // Another program that rewrites the file and restores its time.
    String identity = memory.stat(FILE).identity();
    memory.putFile(FILE, bytes("y"));
    memory.setModified(FILE, START);
    assertEquals(START, memory.stat(FILE).modified());
    assertNotEquals(identity, memory.stat(FILE).identity());
  }

  // Power loss: "-" is an absent file.

  @Test
  void nothingIsDurableBeforeForce() throws FileOpsException {
    memory.create(FILE);
    memory.append(FILE, bytes("abcd"));

    assertEquals(List.of("", "-", "ab", "abcd"), survivors(FILE));
  }

  @Test
  void forcedFileMayStillLoseItsName() throws FileOpsException {
    memory.create(FILE);
    memory.append(FILE, bytes("abcd"));
    memory.force(FILE);

    assertEquals(List.of("-", "abcd"), survivors(FILE));
  }

  @Test
  void forcedNameMayStillLoseItsContent() throws FileOpsException {
    memory.create(FILE);
    memory.append(FILE, bytes("abcd"));
    memory.forceDirectory(DIRECTORY);

    assertEquals(List.of("", "ab", "abcd"), survivors(FILE));
  }

  @Test
  void appendedBytesAreLostWithoutTheForcedOnes() throws FileOpsException {
    memory.putFile(FILE, bytes("old"));
    memory.append(FILE, bytes("1234"));

    assertEquals(List.of("old", "old12", "old1234"), survivors(FILE));
    memory.force(FILE);
    assertEquals(List.of("old1234"), survivors(FILE));
  }

  @Test
  void moveIsLostOrKeptUntilTheDirectoryIsForced() throws FileOpsException {
    Path source = DIRECTORY.resolve("source");
    memory.putFile(FILE, bytes("old"));
    memory.putFile(source, bytes("new"));
    memory.move(source, FILE);

    assertEquals(List.of("new", "old"), survivors(FILE));
    assertEquals(List.of("-", "new"), survivors(source));
    memory.forceDirectory(DIRECTORY);
    assertEquals(List.of("new"), survivors(FILE));
    assertEquals(List.of("-"), survivors(source));
  }

  @Test
  void permissionsAreForcedWithTheFile() throws FileOpsException {
    memory.putFile(FILE, bytes("x"));
    memory.setPermissions(FILE, PosixFilePermissions.fromString("rw-------"));
    assertEquals(List.of("rw-------", "rw-r--r--"), survivingPermissions());

    memory.force(FILE);
    assertEquals(List.of("rw-------"), survivingPermissions());
  }

  @Test
  void directoryLostWithItsNameTakesItsEntries() throws FileOpsException {
    Path created = DIRECTORY.resolve("new");
    memory.createDirectory(created);
    memory.create(created.resolve("file"));
    memory.forceDirectory(created);

    assertEquals(List.of("", "-"), survivors(created.resolve("file")));
    memory.forceDirectory(DIRECTORY);
    assertEquals(List.of(""), survivors(created.resolve("file")));
  }

  @Test
  void powerLossLeavesTheRunningStateAlone() throws FileOpsException {
    memory.putFile(FILE, bytes("old"));
    memory.append(FILE, bytes("new"));
    MemoryFileOps survivor = memory.afterPowerLoss().getFirst();

    survivor.append(FILE, bytes("!"));

    assertEquals("oldnew", text(memory, FILE));
    assertEquals("old!", text(survivor, FILE));
  }

  private List<String> survivors(Path file) throws FileOpsException {
    TreeSet<String> contents = new TreeSet<>();
    for (MemoryFileOps state : memory.afterPowerLoss()) {
      contents.add(text(state, file));
    }
    return List.copyOf(contents);
  }

  private List<String> survivingPermissions() throws FileOpsException {
    TreeSet<String> modes = new TreeSet<>();
    for (MemoryFileOps state : memory.afterPowerLoss()) {
      modes.add(PosixFilePermissions.toString(state.stat(FILE).permissions()));
    }
    return List.copyOf(modes);
  }

  private static String text(FileOps ops, Path file) throws FileOpsException {
    try {
      return new String(ops.read(file), StandardCharsets.UTF_8);
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return "-";
      }
      throw e;
    }
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
