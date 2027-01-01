package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.api.function.Executable;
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
  void onlyATomlFileOrTheCopyOfACalendarIsOne() {
    String copy = "0123456789ab.ics";
    new ApplicationFile(directory.resolve("calendars").resolve(copy));
    for (String name :
        List.of(
            "notes.org",
            "notes.org_archive",
            "preferences",
            copy,
            "other/" + copy,
            "calendars/team.ics",
            "calendars/0123456789ab.org")) {
      assertThrows(
          IllegalArgumentException.class, () -> new ApplicationFile(directory.resolve(name)));
    }
    assertThrows(IllegalArgumentException.class, () -> new ApplicationFile(Path.of("a.toml")));
  }

  @Test
  void aPaletteAndAStylesheetAreWrittenReadAndRemoved() throws IOException {
    Path data = directory.resolve("new/data");
    ApplicationFile palette = ApplicationFile.palette(data, "mine");
    ApplicationFile stylesheet = ApplicationFile.stylesheet(data, "own.css");
    assertEquals(data.resolve("themes/mine.css"), palette.path());
    assertEquals(data.resolve("own.css"), stylesheet.path());

    for (ApplicationFile style : List.of(palette, stylesheet)) {
      assertEquals(Optional.empty(), style.read());
      style.write(bytes(".a {}\n"), Optional.empty());
      style.write(bytes(".b {}\n"), style.read());
      assertArrayEquals(bytes(".b {}\n"), Files.readAllBytes(style.path()));
      assertThrows(IOException.class, () -> style.write(bytes("c"), Optional.empty()));
      style.remove();
      assertFalse(Files.exists(style.path()));
    }
  }

  @Test
  void noConstructorTakesAStylesheet() {
    for (String name : List.of("x.css", "themes/mine.css", "own.css")) {
      assertThrows(
          IllegalArgumentException.class, () -> new ApplicationFile(directory.resolve(name)));
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        ".",
        "..",
        "a/b",
        "../x",
        ".x",
        "a\\b",
        "..\\x",
        "C:x",
        "x:y",
        "/x",
        "a\u0000b",
        "a\nb",
        "a\u0085b",
        "con",
        "LPT1",
        "a*",
        "marked?",
        "marked\ud800"
      })
  void aNameThatIsNotPlainIsRefusedAndNotRepeated(String name) {
    for (Executable make :
        List.<Executable>of(
            () -> ApplicationFile.palette(directory, name),
            () -> ApplicationFile.stylesheet(directory, name + ".css"))) {
      String message = assertThrows(IllegalArgumentException.class, make).getMessage();
      assertFalse(message.contains("marked"), message);
    }
  }

  @Test
  void aNameHasAtMost100CharactersAndAStylesheetItsEnding() {
    ApplicationFile.palette(directory, "é".repeat(100));
    ApplicationFile.stylesheet(directory, "a".repeat(96) + ".css");
    for (Executable make :
        List.<Executable>of(
            () -> ApplicationFile.palette(directory, "a".repeat(101)),
            // More than 255 bytes, which is all that Linux takes.
            () -> ApplicationFile.palette(directory, "\u65e5".repeat(85)),
            () -> ApplicationFile.palette(directory, "blank at the end "),
            () -> ApplicationFile.stylesheet(directory, "a".repeat(97) + ".css"),
            () -> ApplicationFile.stylesheet(directory, "own"),
            () -> ApplicationFile.stylesheet(directory, "own.toml"),
            () -> ApplicationFile.stylesheet(directory, "notes.org"),
            () -> ApplicationFile.palette(Path.of("data"), "mine"),
            () -> ApplicationFile.stylesheet(Path.of("data"), "own.css"))) {
      assertThrows(IllegalArgumentException.class, make);
    }
  }

  @Test
  void whatAWriteLeftIsRemovedAndNothingElse() throws IOException {
    Path calendars = directory.resolve("calendars");
    ApplicationFile.removeLeftovers(calendars);
    ApplicationFile copy = new ApplicationFile(calendars.resolve("0123456789ab.ics"));
    copy.write(bytes("a"), Optional.empty());
    Path other = Files.write(calendars.resolve("other.tmp"), bytes("b"));
    Path left = Files.write(TempFileName.nextTo(copy.path()), bytes("c"));

    ApplicationFile.removeLeftovers(calendars);

    assertTrue(Files.exists(copy.path()) && Files.exists(other) && Files.notExists(left));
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
