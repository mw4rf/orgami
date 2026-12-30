package orgami.cli.apply;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.abort;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The operations {@code rename-file} and {@code trash-file} of {@code apply}. */
class FileChangeTest {
  private static final byte[] CONTENT = "* Zorglub\r\nNo end".getBytes(StandardCharsets.UTF_8);

  @TempDir private Path directory;
  private ApplyFiles files;
  private Path file;

  @BeforeEach
  void open() throws IOException {
    files = new ApplyFiles(directory);
    file = Files.write(files.org.resolve("a.org"), CONTENT);
    Files.createDirectory(files.org.resolve("sub"));
  }

  @Test
  void aDryRunSaysWhatWouldBeDoneAndDoesNothing() throws IOException {
    files.assertDryRun(0, "rename-file", "a.org", "--to", "sub/b.org");
    assertTrue(files.out.contains("dry run: nothing is written\nmove-file\n"), files.out);
    assertTrue(files.out.contains("would be done"), files.out);
    files.assertDryRun(0, "trash-file", "a.org");
    assertTrue(files.out.contains("would be done"), files.out);
    assertFalse(files.out.contains("Zorglub"), "text of the file");
    files.assertDryRun(0, "rename-file", "a.org", "--to", "a.org");
    assertTrue(files.out.contains("no change"), files.out);
  }

  @Test
  void aFileIsRenamedWithItsBytes() throws IOException {
    assertEquals(0, files.runAndWrite("rename-file", "a.org", "--to", "sub/b.org"), files.err);

    assertFalse(Files.exists(file));
    assertArrayEquals(CONTENT, Files.readAllBytes(files.org.resolve("sub/b.org")));
    assertTrue(files.out.contains("outcome  done"), files.out);
  }

  @Test
  void theLinksFollowTheFileUnlessTheyAreLeft() throws IOException {
    files.write("c.org", "[[file:a.org]] ~/oracle/a.org\n");
    files.write("c.org_archive", "file:a.org\n");
    files.assertDryRun(0, "rename-file", "a.org", "--to", "sub/b.org");
    assertTrue(files.out.contains("links to change: 1 in c.org\n"), files.out);
    assertTrue(files.out.contains("links left behind: 1 in c.org_archive, READ_ONLY\n"), files.out);
    assertEquals(0, files.runAndWrite("rename-file", "a.org", "--to", "sub/b.org"), files.err);
    assertEquals("[[file:sub/b.org]] ~/oracle/a.org\n", files.read("c.org"));
    assertEquals(
        0, files.runAndWrite("rename-file", "sub/b.org", "--to", "a.org", "--leave-links"));
    assertFalse(files.out.contains("links"), files.out);
    assertEquals("[[file:sub/b.org]] ~/oracle/a.org\n", files.read("c.org"));
  }

  @Test
  void aLinkInCodeThatWouldChangeItIsSaid() throws IOException {
    files.write("c.org", "src_sh{cat file:a.org}\n");
    assertEquals(0, files.runAndWrite("rename-file", "a.org", "--to", "new name.org"), files.err);
    assertTrue(files.out.contains("links left behind: 1 in c.org, IN_CODE\n"), files.out);
    assertEquals("src_sh{cat file:a.org}\n", files.read("c.org"));
  }

  @Test
  void aLinkByTheOtherNameOfAFolderFollows() throws IOException {
    Files.move(file, files.org.resolve("sub/a.org"));
    try {
      Files.createSymbolicLink(files.org.resolve("ln"), Path.of("sub"));
    } catch (FileSystemException e) {
      abort("this account may make no symbolic link");
    }
    files.write("c.org", "[[file:ln/a.org]] [[file:sub/a.org]]\n");
    assertEquals(0, files.runAndWrite("rename-file", "sub/a.org", "--to", "sub/b.org"), files.err);
    assertEquals("[[file:ln/b.org]] [[file:sub/b.org]]\n", files.read("c.org"));
  }

  @Test
  void aFileGoesToTheTrashOfTheData() throws IOException {
    assertEquals(0, files.runAndWrite("trash-file", "a.org"), files.err);

    assertFalse(Files.exists(file));
    try (Stream<Path> tree = Files.walk(files.data.resolve("trash"))) {
      List<Path> found = tree.filter(path -> path.endsWith("a.org")).toList();
      assertEquals(1, found.size());
      assertArrayEquals(CONTENT, Files.readAllBytes(found.getFirst()));
    }
  }

  @Test
  void aFolderGoesToTheTrashWithAllThatIsInIt() throws IOException {
    files.write("sub/b.org", "* B\n");
    Files.createDirectory(files.org.resolve("sub").resolve("deep"));
    files.write("sub/deep/picture.png", "png");
    files.assertDryRun(0, "trash-folder", "sub");
    assertTrue(files.out.contains("goes     1 Org, 1 other\n"), files.out);
    assertTrue(files.out.contains("org      " + Path.of("sub", "b.org") + "\n"), files.out);
    assertTrue(
        files.out.contains("other    " + Path.of("sub", "deep", "picture.png") + "\n"), files.out);
    assertTrue(files.out.contains("would be done"), files.out);

    assertEquals(0, files.runAndWrite("trash-folder", "sub"), files.err);
    assertTrue(files.out.contains("outcome  done"), files.out);
    assertFalse(Files.exists(files.org.resolve("sub")));
    try (Stream<Path> tree = Files.walk(files.data.resolve("trash"))) {
      assertEquals(1, tree.filter(path -> path.endsWith(Path.of("sub", "b.org"))).count());
    }
  }

  @Test
  void aFolderThatMustStayIsRefused() throws IOException {
    Files.createDirectory(files.org.resolve("sub").resolve(".git"));
    files.write("sub/.git/HEAD", "ref");
    files.assertDryRun(1, "trash-folder", "sub");
    assertTrue(files.out.contains("refused GIT_FOLDER"), files.out);
    assertEquals(1, files.runAndWrite("trash-folder", "sub"));
    assertEquals("ref", files.read("sub/.git/HEAD"));
    files.assertDryRun(2, "trash-folder", "a.org");
    files.assertDryRun(2, "trash-folder", "absent");
    files.assertDryRun(2, "trash-folder", "..");
  }

  @Test
  void aTakenNameIsRefused() throws IOException {
    files.write("b.org", "* B\n");
    files.assertDryRun(1, "rename-file", "a.org", "--to", "B.org");
    assertTrue(files.out.contains("refused FILE_EXISTS"), files.out);
    assertEquals(1, files.runAndWrite("rename-file", "a.org", "--to", "B.org"));
    assertArrayEquals(CONTENT, Files.readAllBytes(file));
    assertEquals("* B\n", files.read("b.org"));
  }

  @Test
  void wrongArgumentsAreSaid() throws IOException {
    files.assertDryRun(2, "rename-file", "a.org");
    files.assertDryRun(2, "rename-file", "absent.org", "--to", "b.org");
    files.assertDryRun(2, "rename-file", "a.org", "--to", "../b.org");
    files.assertDryRun(2, "trash-file", "a.org:1");
    files.assertDryRun(2, "trash-file", "a.org", "--to", "b.org");
    files.assertDryRun(2, "trash-file", "a.org", "--diff");
  }

  @Test
  void theHelpNamesThem() {
    assertEquals(0, files.runAsWritten(List.of("--help")));
    assertTrue(files.out.contains("  rename-file\n"), files.out);
    assertTrue(files.out.contains("  trash-file\n"), files.out);
  }
}
