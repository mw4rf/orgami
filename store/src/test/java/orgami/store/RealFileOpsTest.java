package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RealFileOpsTest extends FileOpsContract {
  @TempDir Path temporary;

  @Override
  FileOps ops() {
    return new RealFileOps();
  }

  @Override
  Path directory() throws IOException {
    return temporary.toRealPath();
  }

  @Override
  void putLink(Path link, Path target) throws IOException {
    Systems.link(link, target);
  }

  /** What is done on Windows, on the file system of this machine, whatever it is. */
  @Nested
  class WithoutPosix extends FileOpsContract {
    @Override
    FileOps ops() {
      return new RealFileOps(false);
    }

    @Override
    Path directory() throws IOException {
      return temporary.toRealPath();
    }

    @Override
    void putLink(Path link, Path target) throws IOException {
      Systems.link(link, target);
    }

    @Test
    void aFileIsReplacedAsAWhole() throws IOException {
      Path file = Files.write(directory().resolve("file"), new byte[] {1, 2, 3});

      assertEquals(
          new ReplaceOutcome.Replaced(),
          ((AtomicReplace.Prepared) new AtomicReplace(ops()).prepare(file, new byte[] {4}))
              .commit());

      assertEquals(4, Files.readAllBytes(file)[0]);
      assertEquals(1, Files.size(file));
      try (var names = Files.list(directory())) {
        assertEquals(1, names.count());
      }
    }

    /**
     * A flush of a file open for reading does nothing on Windows, and nobody is told. The file must
     * be opened for writing, which a protected one here shows.
     */
    @Test
    void aFlushOpensTheFileForWriting() throws IOException {
      Systems.needPosix();
      Path file = Files.write(directory().resolve("file"), new byte[] {1});
      Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r--------"));

      FileOpsException failure =
          assertThrows(FileOpsException.class, () -> new RealFileOps(false).force(file));

      assertEquals(FileOpsException.Kind.ACCESS_DENIED, failure.kind());
    }
  }

  /** The code is tested in memory everywhere; this is the only test of the lists of a volume. */
  @Test
  void aFileOfWindowsKeepsItsOwnAccessList() throws Exception {
    assumeFalse(Systems.POSIX, "only Windows gives access lists to Java");
    assumeTrue(new RealFileOps().keepsAccess(directory()), "this volume has no access lists");
    Path file = Files.write(directory().resolve("file"), new byte[] {1});
    AclFileAttributeView access = Files.getFileAttributeView(file, AclFileAttributeView.class);
    RealFileOps.makePrivate(access);
    List<AclEntry> own = access.getAcl();
    assertEquals(1, own.size());

    assertEquals(
        new ReplaceOutcome.Replaced(),
        ((AtomicReplace.Prepared) new AtomicReplace(ops()).prepare(file, new byte[] {2})).commit());

    assertEquals(2, Files.readAllBytes(file)[0]);
    assertEquals(own, access.getAcl());
  }

  /** The numbers of Windows do not reach Java: these are the forms in which they do. */
  @Test
  void aMoveIsRefusedBecauseOfAnotherProgramOnlyInTheFormsOfThat() {
    assertTrue(RealFileOps.mayBeInUse(new AccessDeniedException("a", "b", null)));
    assertTrue(RealFileOps.mayBeInUse(new FileSystemException("a", "b", "used by another")));
    assertFalse(RealFileOps.mayBeInUse(new AtomicMoveNotSupportedException("a", "b", "device")));
    assertFalse(RealFileOps.mayBeInUse(new IOException("anything")));
  }

  @Test
  void aJunctionIsALinkAndNotADirectory() {
    assertEquals(FileStat.Type.SYMBOLIC_LINK, type(false, true, true));
    assertEquals(FileStat.Type.DIRECTORY, type(false, true, false));
    assertEquals(FileStat.Type.FILE, type(true, false, false));
    assertEquals(FileStat.Type.OTHER, type(false, false, true));
  }

  private static FileStat.Type type(boolean file, boolean directory, boolean other) {
    return RealFileOps.typeWithoutPosix(new Attributes(file, directory, false, other, false));
  }

  /** Linux cannot tell of a link whether it is read-only, and macOS of no file. */
  @Test
  void onlyARegularFileIsAskedWhetherItIsReadOnly() throws IOException {
    for (Attributes other :
        List.of(
            new Attributes(false, false, true, false, false),
            new Attributes(false, true, false, false, false),
            new Attributes(false, false, false, true, false))) {
      FileStat stat =
          RealFileOps.describe(
              () -> other,
              Optional.of(() -> {
                throw new FileSystemException("link", null, "too many levels of links");
              }));
      assertEquals(RealFileOps.typeWithoutPosix(other), stat.type());
      assertEquals(PosixFilePermissions.fromString("rw-------"), stat.permissions());
    }
    Attributes file = new Attributes(true, false, false, false, true);
    assertEquals(
        PosixFilePermissions.fromString("r--------"),
        RealFileOps.describe(() -> file, Optional.of(() -> file)).permissions());
    assertEquals(FileStat.Type.FILE, RealFileOps.describe(() -> file, Optional.empty()).type());
  }

  private record Attributes(
      boolean isRegularFile,
      boolean isDirectory,
      boolean isSymbolicLink,
      boolean isOther,
      boolean isReadOnly)
      implements DosFileAttributes {
    @Override
    public FileTime lastModifiedTime() {
      return FileTime.fromMillis(0);
    }

    @Override
    public FileTime lastAccessTime() {
      return lastModifiedTime();
    }

    @Override
    public FileTime creationTime() {
      return lastModifiedTime();
    }

    @Override
    public long size() {
      return 0;
    }

    @Override
    public Object fileKey() {
      return null;
    }

    @Override
    public boolean isHidden() {
      return false;
    }

    @Override
    public boolean isArchive() {
      return false;
    }

    @Override
    public boolean isSystem() {
      return false;
    }
  }
}
