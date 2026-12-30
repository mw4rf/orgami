package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** What every {@link FileOps} must do. Each implementation has a subclass that runs it all. */
abstract class FileOpsContract {
  private FileOps ops;
  private Path directory;

  abstract FileOps ops();

  /** An empty directory, by a path without symbolic link. */
  abstract Path directory() throws IOException;

  /** Creates what {@link FileOps} deliberately cannot. */
  abstract void putLink(Path link, Path target) throws IOException;

  @BeforeEach
  void open() throws IOException {
    ops = ops();
    directory = directory();
  }

  @AfterEach
  void makeDirectoryDeletable() throws FileOpsException {
    ops.setPermissions(directory, permissions("rwx------"));
  }

  @Test
  void createdFileIsEmptyAndPrivate() throws FileOpsException {
    Path file = directory.resolve("file");

    ops.create(file);

    assertArrayEquals(new byte[0], ops.read(file));
    FileStat stat = ops.stat(file);
    assertEquals(FileStat.Type.FILE, stat.type());
    assertEquals(0, stat.size());
    assertEquals(permissions("rw-------"), stat.permissions());
  }

  /** A change does not move the time at which a file was made to an earlier one. */
  @Test
  void aFileTellsWhenItWasMade() throws FileOpsException {
    Path file = directory.resolve("file");
    ops.create(file);
    Instant made = ops.created(file);

    ops.append(file, new byte[] {1});

    assertFalse(ops.created(file).isBefore(made));
    assertFalse(ops.created(file).isAfter(ops.stat(file).modified()));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.created(directory.resolve("missing")));
  }

  @Test
  void theTimeAtWhichAFileWasMadeIsSetAlone() throws FileOpsException {
    Path file = directory.resolve("file");
    ops.create(file);
    ops.append(file, new byte[] {1, 2});
    ops.force(file);
    FileStat before = ops.stat(file);
    Instant earlier = Instant.parse("2001-02-03T04:05:06Z");

    ops.setCreated(file, earlier);

    assertEquals(before, ops.stat(file));
    assertArrayEquals(new byte[] {1, 2}, ops.read(file));
    assumeTrue(ops.created(file).equals(earlier), "this system does not let it be set");
    Path target = directory.resolve("target");
    ops.create(target);
    ops.move(file, target);
    assertEquals(earlier, ops.created(target), "after the replacement of another file");
  }

  @Test
  void createdDirectoryIsEmptyAndPrivate() throws FileOpsException {
    Path created = directory.resolve("directory");

    ops.createDirectory(created);

    assertEquals(List.of(), ops.list(created));
    assertEquals(FileStat.Type.DIRECTORY, ops.stat(created).type());
    if (ops.posix()) {
      assertEquals(permissions("rwx------"), ops.stat(created).permissions());
    }
  }

  @Test
  void createRefusesTakenName() throws Exception {
    Path file = file("file", "old");
    putLink(directory.resolve("dangling"), directory.resolve("absent"));

    assertFails(FileOpsException.Kind.ALREADY_EXISTS, () -> ops.create(file));
    assertFails(FileOpsException.Kind.ALREADY_EXISTS, () -> ops.createDirectory(file));
    assertFails(
        FileOpsException.Kind.ALREADY_EXISTS, () -> ops.create(directory.resolve("dangling")));
    assertEquals("old", text(file));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.stat(directory.resolve("absent")));
  }

  @Test
  void createNeedsParent() {
    Path orphan = directory.resolve("absent/file");

    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.create(orphan));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.createDirectory(orphan));
  }

  @Test
  void appendAddsBytesAtTheEnd() throws FileOpsException {
    Path file = directory.resolve("file");
    byte[] everyByte = new byte[256];
    for (int i = 0; i < everyByte.length; i++) {
      everyByte[i] = (byte) i;
    }
    ops.create(file);

    ops.append(file, "\r\n".getBytes(StandardCharsets.UTF_8));
    ops.append(file, new byte[0]);
    ops.append(file, everyByte);

    byte[] content = ops.read(file);
    assertEquals(258, content.length);
    assertEquals('\r', content[0]);
    assertEquals('\n', content[1]);
    assertArrayEquals(everyByte, Arrays.copyOfRange(content, 2, 258));
    assertEquals(258, ops.stat(file).size());
  }

  @Test
  void appendNeedsExistingRegularFile() throws Exception {
    Path file = file("file", "old");
    Path link = directory.resolve("link");
    putLink(link, file);

    assertFails(
        FileOpsException.Kind.NOT_FOUND,
        () -> ops.append(directory.resolve("absent"), new byte[] {1}));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.append(link, new byte[] {1}));
    assertFailsAsHere(() -> ops.append(directory, new byte[] {1}));
    assertEquals("old", text(file));
  }

  @Test
  void bytesReadAndWrittenAreCopies() throws FileOpsException {
    Path file = directory.resolve("file");
    byte[] written = {1};
    ops.create(file);
    ops.append(file, written);

    written[0] = 2;
    ops.read(file)[0] = 3;

    assertArrayEquals(new byte[] {1}, ops.read(file));
  }

  @Test
  void permissionsAreSetExactly() throws FileOpsException {
    assumeTrue(ops.posix(), "without POSIX, a file has no permissions");
    Path file = file("file", "x");

    // The usual umask would strip some of these.
    for (String mode : List.of("rw-rw-rw-", "rwxrwxrwx", "rw-r-----", "r--r--r--")) {
      ops.setPermissions(file, permissions(mode));
      assertEquals(permissions(mode), ops.stat(file).permissions());
    }
  }

  @Test
  void permissionsAreEnforced() throws FileOpsException {
    assumeTrue(ops.posix(), "without POSIX, a file has no permissions");
    Path file = file("file", "x");
    assertTrue(ops.isWritable(file));

    ops.setPermissions(file, permissions("r--------"));
    assertFalse(ops.isWritable(file));
    assertFails(FileOpsException.Kind.ACCESS_DENIED, () -> ops.append(file, new byte[] {1}));

    ops.setPermissions(file, permissions("-w-------"));
    assertFails(FileOpsException.Kind.ACCESS_DENIED, () -> ops.read(file));
  }

  @Test
  void namesOfReadOnlyDirectoryCannotChange() throws FileOpsException {
    assumeTrue(ops.posix(), "without POSIX, a file has no permissions");
    Path file = file("file", "x");
    ops.setPermissions(directory, permissions("r-x------"));

    assertFails(FileOpsException.Kind.ACCESS_DENIED, () -> ops.create(directory.resolve("other")));
    assertFails(
        FileOpsException.Kind.ACCESS_DENIED, () -> ops.move(file, directory.resolve("other")));
    assertFails(FileOpsException.Kind.ACCESS_DENIED, () -> ops.delete(file));
    assertEquals(List.of(file), ops.list(directory));
  }

  @Test
  void moveReplacesTheTargetWithTheFileItself() throws FileOpsException {
    Path source = file("source", "new");
    Path target = file("target", "old");
    ops.setPermissions(source, permissions("rw-r-----"));
    FileStat moved = ops.stat(source);
    String replaced = ops.stat(target).identity();

    ops.move(source, target);

    assertEquals("new", text(target));
    assertEquals(moved, ops.stat(target));
    if (ops.posix()) {
      assertNotEquals(replaced, moved.identity());
    } else {
      assertFalse(moved.hasIdentity());
    }
    assertEquals(List.of(target), ops.list(directory));
  }

  @Test
  void moveToFreeNameRenames() throws FileOpsException {
    Path source = file("source", "x");

    ops.move(source, directory.resolve("target"));

    assertEquals(List.of(directory.resolve("target")), ops.list(directory));
  }

  @Test
  void moveOverLinkReplacesTheLinkNotItsTarget() throws Exception {
    Path source = file("source", "new");
    Path target = file("target", "old");
    Path link = directory.resolve("link");
    putLink(link, target);

    ops.move(source, link);

    assertEquals(FileStat.Type.FILE, ops.stat(link).type());
    assertEquals("new", text(link));
    assertEquals("old", text(target));
  }

  @Test
  void moveRefusesWhatIsNotRenamingOneFileInItsDirectory() throws FileOpsException {
    Path file = file("file", "x");
    Path other = directory.resolve("other");
    ops.createDirectory(other);

    assertFails(FileOpsException.Kind.OTHER, () -> ops.move(file, other.resolve("file")));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.move(file, other));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.move(other, directory.resolve("new")));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.move(directory.resolve("absent"), file));
    assertEquals(List.of(file, other), ops.list(directory));
    assertEquals("x", text(file));
  }

  @Test
  void linkGivesAFileASecondNameAndReplacesNothing() throws Exception {
    Path file = file("file", "x");
    Path taken = file("taken", "x");
    Path folder = directory.resolve("folder");
    ops.createDirectory(folder);
    Path symbolic = directory.resolve("symbolic");
    putLink(symbolic, file);
    Path name = folder.resolve("name");

    for (Path target : List.of(taken, folder, symbolic, file)) {
      assertFails(FileOpsException.Kind.ALREADY_EXISTS, () -> ops.link(file, target));
    }
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.link(directory.resolve("absent"), name));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.link(folder, name));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.link(symbolic, name));
    FileStat before = ops.stat(file);
    ops.link(file, name);

    assertEquals(before, ops.stat(file));
    assertTrue(ops.sameFile(file, name));
    assertFalse(ops.sameFile(file, taken), "only the content is the same");
    assertFalse(ops.sameFile(file, symbolic));
    assertFalse(ops.sameFile(folder, folder));
    ops.append(name, new byte[] {'y'});
    assertEquals("xy", text(file));
    ops.delete(file);
    assertEquals("xy", text(name));
    assertEquals("x", text(taken));
  }

  @Test
  void renameGivesAFileAnotherNameOrDirectory() throws FileOpsException {
    Path file = file("file", "x");
    Path other = directory.resolve("other");
    ops.createDirectory(other);
    Object identity = ops.stat(file).identity();

    ops.rename(file, directory.resolve("renamed"));
    ops.rename(directory.resolve("renamed"), other.resolve("moved"));

    assertEquals(List.of(other), ops.list(directory));
    assertEquals("x", text(other.resolve("moved")));
    assertEquals(identity, ops.stat(other.resolve("moved")).identity());
  }

  @Test
  void renameTakesADirectoryWithAllThatIsInIt() throws FileOpsException {
    Path from = directory.resolve("from");
    ops.createDirectory(from);
    ops.createDirectory(from.resolve("deep"));
    ops.create(from.resolve("deep/file"));
    ops.append(from.resolve("deep/file"), new byte[] {'x'});
    Path other = directory.resolve("other");
    ops.createDirectory(other);

    ops.rename(from, other.resolve("to"));

    assertEquals(List.of(other), ops.list(directory));
    assertEquals(List.of(other.resolve("to/deep")), ops.list(other.resolve("to")));
    assertEquals("x", text(other.resolve("to/deep/file")));
  }

  @Test
  void renameReplacesNothing() throws Exception {
    Path file = file("file", "x");
    Path taken = file("taken", "y");
    Path folder = directory.resolve("folder");
    ops.createDirectory(folder);
    Path link = directory.resolve("link");
    putLink(link, directory.resolve("absent"));

    for (Path target : List.of(taken, folder, link)) {
      assertFails(FileOpsException.Kind.ALREADY_EXISTS, () -> ops.rename(file, target));
      assertFails(
          FileOpsException.Kind.NOT_FOUND, () -> ops.rename(directory.resolve("gone"), target));
    }
    assertFails(FileOpsException.Kind.ALREADY_EXISTS, () -> ops.rename(folder, taken));
    assertFailsAsHere(() -> ops.rename(folder, folder.resolve("inside")));
    assertFails(
        FileOpsException.Kind.NOT_FOUND, () -> ops.rename(file, directory.resolve("gone/file")));
    assertEquals(List.of(file, folder, link, taken), ops.list(directory));
    assertEquals("x", text(file));
    assertEquals("y", text(taken));
  }

  @Test
  void renameChangesTheLetterCaseOfAName() throws FileOpsException {
    Path file = file("file", "x");

    ops.rename(file, directory.resolve("FILE"));

    assertEquals(List.of("FILE"), names(directory));
    assertEquals("x", text(directory.resolve("FILE")));
  }

  @Test
  void renameChangesTheLetterCaseOfAFolder() throws FileOpsException {
    Path folder = directory.resolve("folder");
    ops.createDirectory(folder);
    ops.create(folder.resolve("inside"));

    Path upper = directory.resolve("FOLDER");
    ops.rename(folder, upper);

    assertEquals(List.of("FOLDER"), names(directory));
    assertEquals(upper.resolve("inside").toString(), ops.list(upper).getFirst().toString());
    assertEquals(upper.toString(), ops.realPath(upper).toString());
  }

  /** As they are written: on Windows, paths that differ by their letter case are equal. */
  private List<String> names(Path directory) throws FileOpsException {
    return ops.list(directory).stream().map(path -> path.getFileName().toString()).toList();
  }

  @Test
  void whatIsInOneDirectoryIsOnOneVolume() throws FileOpsException {
    Path file = file("file", "x");

    assertTrue(ops.sameVolume(file, directory));
    assertFails(
        FileOpsException.Kind.NOT_FOUND,
        () -> ops.sameVolume(directory.resolve("absent"), directory));
  }

  @Test
  void onlyAnEmptyDirectoryIsDeletedAsOne() throws Exception {
    Path file = file("file", "x");
    Path folder = directory.resolve("folder");
    ops.createDirectory(folder);
    ops.create(folder.resolve("inside"));
    Path link = directory.resolve("link");
    putLink(link, folder);

    assertFailsAsHere(() -> ops.deleteDirectory(folder));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.deleteDirectory(file));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.deleteDirectory(link));
    assertEquals(List.of(folder.resolve("inside")), ops.list(folder));
    ops.delete(folder.resolve("inside"));
    ops.deleteDirectory(folder);

    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.deleteDirectory(folder));
  }

  @Test
  void deleteRemovesFileOrLinkOnly() throws Exception {
    Path file = file("file", "x");
    Path link = directory.resolve("link");
    putLink(link, file);

    ops.delete(link);
    assertEquals("x", text(file));
    ops.delete(file);
    assertEquals(List.of(), ops.list(directory));

    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.delete(file));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.delete(directory));
  }

  @Test
  void statDescribesTheLinkItself() throws Exception {
    // The shape of an Emacs lock file: a link to something that is not a file.
    Path lock = directory.resolve(".#file.org");
    putLink(lock, Systems.lockTarget("user@host.1234:567"));

    assertEquals(FileStat.Type.SYMBOLIC_LINK, ops.stat(lock).type());
    assertEquals(List.of(lock), ops.list(directory));
    assertFalse(ops.isWritable(lock));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.read(lock));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.realPath(lock));
  }

  @Test
  void readLinkGivesWhatTheLinkHoldsAndFollowsNothing() throws Exception {
    Path lock = directory.resolve(".#file.org");
    Path chain = directory.resolve("chain");
    putLink(lock, Systems.lockTarget("user@host.1234:567"));
    putLink(chain, Path.of("../a/./b"));

    assertEquals(Systems.lockTarget("user@host.1234:567").toString(), ops.readLink(lock));
    if (Systems.POSIX) {
      assertEquals("../a/./b", ops.readLink(chain));
    } else {
      // Windows may shorten what it is given, but follows nothing: there is no "a".
      assertEquals(Path.of("../a/b"), Path.of(ops.readLink(chain)).normalize());
    }
    assertFails(FileOpsException.Kind.OTHER, () -> ops.readLink(file("file", "x")));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.readLink(directory));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.readLink(directory.resolve("absent")));
  }

  @Test
  void aPartOfAFileIsRead() throws Exception {
    Path file = file("file", "0123456789");
    assertEquals("234", new String(ops.read(file, 2, 3), StandardCharsets.UTF_8));
    assertEquals("89", new String(ops.read(file, 8, 5), StandardCharsets.UTF_8));
    assertArrayEquals(new byte[0], ops.read(file, 10, 5));
    assertArrayEquals(new byte[0], ops.read(file, 11, 5));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.read(directory.resolve("absent"), 0, 1));
  }

  @Test
  void aLinkIsMadeWithWhatItHolds() throws Exception {
    // It may take a right on Windows that whoever runs this does not have.
    assumeTrue(Systems.POSIX || !(ops instanceof RealFileOps));
    Path link = directory.resolve("link");
    String target = Path.of("..").resolve("absent").toString();
    ops.createSymbolicLink(link, target);
    assertEquals(FileStat.Type.SYMBOLIC_LINK, ops.stat(link).type());
    assertEquals(target, ops.readLink(link));
    assertFails(FileOpsException.Kind.ALREADY_EXISTS, () -> ops.createSymbolicLink(link, target));
  }

  @Test
  void linksAreFollowedToTheRealFile() throws Exception {
    ops.createDirectory(directory.resolve("real"));
    Path file = file("real/file", "x");
    putLink(directory.resolve("alias"), Path.of("real"));
    putLink(directory.resolve("first"), Path.of("alias/file"));
    putLink(directory.resolve("second"), directory.resolve("first"));

    for (String name : List.of("real/file", "alias/file", "first", "second", "real/../first")) {
      assertEquals(file, ops.realPath(directory.resolve(name)), name);
      assertEquals("x", text(directory.resolve(name)), name);
    }
    assertEquals(List.of(directory.resolve("alias/file")), ops.list(directory.resolve("alias")));
  }

  @Test
  void linkLoopIsFailure() throws Exception {
    putLink(directory.resolve("a"), Path.of("b"));
    putLink(directory.resolve("b"), Path.of("a"));

    assertFails(FileOpsException.Kind.OTHER, () -> ops.read(directory.resolve("a")));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.realPath(directory.resolve("a")));
  }

  @Test
  void listIsSortedCompleteAndNotRecursive() throws FileOpsException {
    Path b = file("b", "");
    Path hidden = file(".hidden", "");
    Path a = directory.resolve("a");
    ops.createDirectory(a);
    file("a/inside", "");

    assertEquals(List.of(hidden, a, b), ops.list(directory));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.list(b));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.list(directory.resolve("absent")));
  }

  @Test
  void identityBelongsToTheFileNotToItsName() throws FileOpsException {
    assumeTrue(ops.posix(), "without POSIX, a file has no identity");
    Path file = file("file", "x");
    String identity = ops.stat(file).identity();

    ops.append(file, new byte[] {1});
    assertEquals(identity, ops.stat(file).identity());

    ops.move(file, directory.resolve("renamed"));
    file("file", "x");
    assertEquals(identity, ops.stat(directory.resolve("renamed")).identity());
    assertNotEquals(identity, ops.stat(file).identity());
  }

  @Test
  void modificationTimeNeverGoesBack() throws FileOpsException {
    Path file = file("file", "x");
    Instant before = ops.stat(file).modified();

    ops.append(file, new byte[] {1});

    assertFalse(ops.stat(file).modified().isBefore(before));
  }

  @Test
  void forcingChangesNothingVisible() throws Exception {
    Path file = file("file", "x");
    Path link = directory.resolve("link");
    putLink(link, file);
    FileStat before = ops.stat(file);

    ops.force(file);
    ops.force(link);
    ops.forceDirectory(directory);

    assertEquals("x", text(file));
    assertEquals(before, ops.stat(file));
    assertFails(FileOpsException.Kind.NOT_FOUND, () -> ops.force(directory.resolve("absent")));
    assertFails(
        FileOpsException.Kind.NOT_FOUND, () -> ops.forceDirectory(directory.resolve("absent")));
    assertFails(FileOpsException.Kind.OTHER, () -> ops.forceDirectory(file));
  }

  /** Flushing needs no right to write: a file may have been protected since it was written. */
  @Test
  void aFileThatCannotBeWrittenIsFlushed() throws FileOpsException {
    assumeTrue(ops.posix(), "without POSIX, only a file open for writing is flushed");
    Path file = file("file", "x");
    ops.setPermissions(file, permissions("r--------"));

    ops.force(file);

    assertEquals("x", text(file));
  }

  /** Where a directory can be flushed, one that was not is a failure and never passed over. */
  @Test
  void aDirectoryThatCannotBeFlushedIsAFailure() throws FileOpsException {
    assumeTrue(ops.posix(), "without POSIX, no directory is flushed");
    ops.setPermissions(directory, permissions("-wx------"));

    assertFails(FileOpsException.Kind.ACCESS_DENIED, () -> ops.forceDirectory(directory));
  }

  @Test
  void fileInTheMiddleOfPathIsFailure() throws FileOpsException {
    Path below = file("file", "x").resolve("below");

    // The kind is not specified: for the same cause the JDK says "no such file" here only.
    assertThrows(FileOpsException.class, () -> ops.stat(below));
    assertFailsAsHere(() -> ops.read(below));
    assertFailsAsHere(() -> ops.create(below));
  }

  @Test
  void failureNamesOperationAndPathNotContent() throws FileOpsException {
    assumeTrue(ops.posix(), "without POSIX, a file has no permissions");
    Path file = file("file", "secret");
    ops.setPermissions(file, permissions("r--------"));

    FileOpsException failure =
        assertThrows(
            FileOpsException.class,
            () -> ops.append(file, "more secret".getBytes(StandardCharsets.UTF_8)));

    assertTrue(failure.getMessage().contains("append to " + file), failure.getMessage());
    assertFalse(failure.getMessage().contains("secret"), failure.getMessage());
  }

  private Path file(String name, String content) throws FileOpsException {
    Path file = directory.resolve(name);
    ops.create(file);
    ops.append(file, content.getBytes(StandardCharsets.UTF_8));
    return file;
  }

  private String text(Path file) throws FileOpsException {
    return new String(ops.read(file), StandardCharsets.UTF_8);
  }

  private static Set<PosixFilePermission> permissions(String mode) {
    return PosixFilePermissions.fromString(mode);
  }

  /** Windows does not tell these failures from those of a missing file or a missing right. */
  private static void assertFailsAsHere(Executable call) {
    FileOpsException failure = assertThrows(FileOpsException.class, call);
    if (Systems.POSIX) {
      assertEquals(FileOpsException.Kind.OTHER, failure.kind());
    }
  }

  private static void assertFails(FileOpsException.Kind kind, Executable call) {
    assertEquals(kind, assertThrows(FileOpsException.class, call).kind());
  }
}
