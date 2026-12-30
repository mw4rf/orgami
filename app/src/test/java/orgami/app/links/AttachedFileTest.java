package orgami.app.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.links.AttachedFile.Look;
import orgami.app.links.AttachedFile.Look.Allowed;
import orgami.app.links.AttachedFile.Look.Refused;
import orgami.app.links.AttachedFile.Reason;
import orgami.app.testing.Systems;
import orgami.engine.preferences.AttachPreferences;

/** Which files the system may open, by names that try to look like something else. */
class AttachedFileTest {
  @TempDir private Path directory;
  private Path root;
  private AttachedFile rule;

  @BeforeEach
  void prepare() throws IOException {
    root = Files.createDirectory(directory.resolve("files"));
    rule = new AttachedFile(List.of(root), new AttachPreferences("data", List.of("html")));
  }

  /** Makes a file, unless the system has no such names or writes them otherwise. */
  private Path file(String name) throws IOException {
    Path file;
    try {
      file = Files.createFile(root.resolve(name));
    } catch (InvalidPathException e) {
      assumeTrue(false, "no such name on this system");
      return root;
    }
    assumeTrue(file.toRealPath().getFileName().toString().equals(name), "another name");
    return file;
  }

  @ParameterizedTest
  @ValueSource(strings = {"x.pdf", "X.PDF", "x.Pdf", "x.exe.pdf", "x.html", ".x.pdf"})
  void aDocumentIsAllowedWhateverTheCaseOfItsLetters(String name) throws IOException {
    Path file = file(name);
    assertEquals(new Allowed(file.toRealPath()), rule.look(file));
  }

  /** Of two extensions the last one counts. */
  @ParameterizedTest
  @CsvSource({
    "x.exe, PROGRAM, exe",
    "x.pdf.exe, PROGRAM, exe",
    "x.pdf.EXE, PROGRAM, exe",
    "x.docm, PROGRAM, docm",
    "x.fileloc, PROGRAM, fileloc",
    "x.svg, NOT_ALLOWED, svg",
    "x.zip, NOT_ALLOWED, zip",
    "x.unheard-of, NOT_ALLOWED, unheard-of",
  })
  void anyOtherExtensionIsRefusedAndNamed(String name, Reason reason, String extension)
      throws IOException {
    assertEquals(new Refused(reason, extension), rule.look(file(name)));
  }

  /** A dot or a blank at the end, some of them hard to see, and letters of other scripts. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "x.pdf.",
        "x.pdf ",
        "x.exe.",
        "x.exe ",
        "x.pdf\u00a0",
        "x.pdf\u200b",
        "x.\u0440df",
        "x",
        ".pdf",
        "x.abcdefghijklmnopq"
      })
  void aNameWithoutAPlainExtensionIsRefused(String name) throws IOException {
    assertEquals(new Refused(Reason.NO_EXTENSION, ""), rule.look(file(name)));
  }

  /** The first one is shown as "xexe.pdf". */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "x\u202efdp.exe",
        "x\u202e.pdf",
        "\u061cx.pdf",
        "x\u200e.pdf",
        "x\u200f.pdf",
        "x\u202a.pdf",
        "x\u2066.pdf",
        "x\u2069.pdf"
      })
  void aNameThatChangesTheDirectionOfTheTextIsRefused(String name) throws IOException {
    assertEquals(new Refused(Reason.MISLEADING_NAME, ""), rule.look(file(name)));
  }

  @Test
  void ofASymbolicLinkWhatItLeadsToCounts() throws IOException {
    Path document = file("x.pdf");
    Path program = file("x.command");
    Path outside = Files.createFile(directory.resolve("y.pdf"));

    assertEquals(
        new Allowed(document.toRealPath()),
        rule.look(Systems.link(root.resolve("a.command"), document)));
    assertEquals(
        new Refused(Reason.PROGRAM, "command"),
        rule.look(Systems.link(root.resolve("b.pdf"), program)));
    assertEquals(
        new Refused(Reason.OUTSIDE, ""), rule.look(Systems.link(root.resolve("c.pdf"), outside)));
  }

  @Test
  void whatIsNoFileOfTheFoldersIsRefused() throws IOException {
    Look noFile = new Refused(Reason.NO_FILE, "");
    assertEquals(noFile, rule.look(root.resolve("none.pdf")));
    assertEquals(noFile, rule.look(Files.createDirectory(root.resolve("folder.pdf"))));
    Path outside = Files.createFile(directory.resolve("y.pdf"));
    assertEquals(new Refused(Reason.OUTSIDE, ""), rule.look(outside));
    assertEquals(
        new Refused(Reason.OUTSIDE, ""),
        rule.look(root.resolve("..").resolve(outside.getFileName())));
  }
}
