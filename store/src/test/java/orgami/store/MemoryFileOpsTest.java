package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class MemoryFileOpsTest extends FileOpsContract {
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
  private static final Path DIRECTORY = Path.of("/org/files").toAbsolutePath();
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

  /** On Windows, so is one on another drive, whose root is not there. */
  @Test
  void aPathBelowNoRootIsRefused() {
    assertThrows(
        IllegalArgumentException.class, () -> memory.putDirectory(Path.of("org", "files")));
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

  @Test
  void unforcedFilesSurviveIndependently() throws FileOpsException {
    Path other = DIRECTORY.resolve("other");
    memory.putFile(FILE, bytes("a"));
    memory.putFile(other, bytes("b"));
    memory.append(FILE, bytes("12"));
    memory.append(other, bytes("34"));

    assertEquals(
        List.of("a b", "a b3", "a b34", "a1 b", "a1 b3", "a1 b34", "a12 b", "a12 b3", "a12 b34"),
        survivors(FILE, other));
  }

  @Test
  void unforcedDirectoriesSurviveIndependentlyEachInOrder() throws FileOpsException {
    Path elsewhere = Path.of("/elsewhere").toAbsolutePath();
    memory.putDirectory(elsewhere);
    memory.create(DIRECTORY.resolve("1"));
    memory.create(elsewhere.resolve("x"));
    memory.create(DIRECTORY.resolve("2"));

    // Never "2" without "1".
    assertEquals(
        List.of("- - -", "- - ", " - -", " - ", "  -", "  ").stream().sorted().toList(),
        survivors(DIRECTORY.resolve("1"), DIRECTORY.resolve("2"), elsewhere.resolve("x")));
  }

  @Test
  void aRenameBetweenDirectoriesSurvivesInBothOrInNone() throws FileOpsException {
    Path elsewhere = Path.of("/elsewhere").toAbsolutePath();
    memory.putDirectory(elsewhere);
    memory.putFile(FILE, bytes("x"));
    Path target = elsewhere.resolve("file");

    memory.rename(FILE, target);

    assertEquals(List.of("- x", "x -"), survivors(FILE, target));
    MemoryFileOps other = memory.copy();
    memory.forceDirectory(elsewhere);
    assertEquals(List.of("- x"), survivors(FILE, target));
    other.forceDirectory(DIRECTORY);
    assertEquals(List.of("- x"), survivors(other, FILE, target));
  }

  @Test
  void anotherVolumeIsNotReachedByARename() throws FileOpsException {
    Path drive = DIRECTORY.resolve("drive");
    memory.putVolume(drive);
    memory.putFile(FILE, bytes("x"));

    FileOpsException refused =
        assertThrows(FileOpsException.class, () -> memory.rename(FILE, drive.resolve("file")));

    assertEquals(FileOpsException.Kind.OTHER_VOLUME, refused.kind());
    assertEquals("x", text(memory, FILE));
    assertEquals(false, memory.sameVolume(FILE, drive));
  }

  @Test
  void sameStateIsListedOnce() throws FileOpsException {
    memory.putFile(FILE, bytes("old"));
    assertEquals(1, memory.afterPowerLoss().size());
    memory.append(FILE, bytes("1"));
    assertEquals(2, memory.afterPowerLoss().size(), "one byte has no middle");
    memory.delete(FILE);
    assertEquals(3, memory.afterPowerLoss().size(), "a deleted file has no content to vary");
  }

  @Test
  void leastSurvivesFirst() throws FileOpsException {
    memory.putFile(FILE, bytes("old"));
    memory.append(FILE, bytes("new"));
    memory.create(DIRECTORY.resolve("other"));

    MemoryFileOps first = memory.afterPowerLoss().getFirst();

    assertEquals("old", text(first, FILE));
    assertEquals(List.of(FILE), first.list(DIRECTORY));
  }

  @Test
  void tooManyStatesAreRefusedNotSampled() throws FileOpsException {
    for (int i = 0; i < 9; i++) {
      Path file = DIRECTORY.resolve("file" + i);
      memory.putFile(file, bytes("x"));
      memory.append(file, bytes("12"));
    }

    // 3^9 states.
    assertThrows(IllegalStateException.class, memory::afterPowerLoss);
  }

  @Test
  void copyIsIndependentAndKeepsWhatIsPending() throws FileOpsException {
    memory.putFile(FILE, bytes("old"));
    memory.append(FILE, bytes("12"));
    memory.create(DIRECTORY.resolve("other"));
    List<String> before = survivors(FILE, DIRECTORY.resolve("other"));

    MemoryFileOps copy = memory.copy();
    memory.force(FILE);
    memory.delete(DIRECTORY.resolve("other"));

    assertEquals(before, survivors(copy, FILE, DIRECTORY.resolve("other")));
  }

  private List<String> survivors(Path... files) throws FileOpsException {
    return survivors(memory, files);
  }

  private static List<String> survivors(MemoryFileOps memory, Path... files)
      throws FileOpsException {
    TreeSet<String> contents = new TreeSet<>();
    for (MemoryFileOps state : memory.afterPowerLoss()) {
      List<String> texts = new ArrayList<>();
      for (Path file : files) {
        texts.add(text(state, file));
      }
      contents.add(String.join(" ", texts));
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
