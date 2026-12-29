package orgami.engine.ical;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.ical.CalendarExport.Calendar;
import orgami.engine.ical.CalendarFile.Reason;
import orgami.engine.ical.CalendarFile.Result;

class CalendarFileTest {
  private static final Calendar FIRST = calendar("X-A:1\r\nEND:VCALENDAR\r\n");
  private static final Calendar SECOND = calendar("X-A:é\r\nEND:VCALENDAR\r\n");

  @TempDir private Path directory;
  private final CalendarFile file = new CalendarFile(new DiskStorage());

  @Test
  void aFileIsMadeThenReplaced() throws IOException {
    Path path = directory.resolve("orgami.ics");

    assertEquals(new Result.Written(), file.write(path, FIRST));
    assertEquals(FIRST.text(), Files.readString(path));
    assertEquals(new Result.Written(), file.write(path, SECOND));
    assertEquals(SECOND.text(), Files.readString(path));
    assertEquals(List.of(path), names());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n",
        // Another program that writes our calendar again signs it, or changes the line ends.
        "BEGIN:VCALENDAR\r\nPRODID:-//other//EN\r\nX-ORGAMI-EXPORT:TRUE\r\nEND:VCALENDAR\r\n",
        "BEGIN:VCALENDAR\nPRODID:-//orgami//iCalendar export//EN\nX-ORGAMI-EXPORT:TRUE\n",
        "BEGIN:VCALENDAR\r\nPRODID:-//orgami//iCalendar export//EN\r\n",
        "* An entry\n",
      })
  void aFileThatNoExportMadeStays(String content) throws IOException {
    Path path = Files.writeString(directory.resolve("orgami.ics"), content);

    assertEquals(new Result.Refused(Reason.FOREIGN_FILE), file.write(path, FIRST));
    assertEquals(content, Files.readString(path));
    assertEquals(List.of(path), names());
  }

  /** Even with the mark in it, and even if there is no such file. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "a.org",
        "A.ORG",
        ".org",
        "a.org_archive",
        "a.ORG_Archive",
        "a.org_archive.ics",
        "a.org_archive_2026",
        "a.org~",
        "a.org.~1~",
        "#a.org#",
        "a.org "
      })
  void nothingIsWrittenUnderTheNameOfAnOrgFile(String name) throws IOException {
    Path path = directory.resolve(name);
    Result refused = new Result.Refused(Reason.ORG_FILE);

    assertEquals(refused, file.write(path, FIRST));
    assertEquals(List.of(), names());

    Files.writeString(path, FIRST.text());
    assertEquals(refused, file.write(path, SECOND));
    assertEquals(FIRST.text(), Files.readString(path));
  }

  /** Only the name of the file counts. */
  @Test
  void aFolderMayHaveAnyName() throws IOException {
    Path path = Files.createDirectory(directory.resolve("example.org")).resolve("a.ics");

    assertEquals(new Result.Written(), file.write(path, FIRST));
  }

  @Test
  void aDirectoryStays() throws IOException {
    Path path = Files.createDirectory(directory.resolve("orgami.ics"));

    assertEquals(new Result.Refused(Reason.DIRECTORY), file.write(path, FIRST));
    assertTrue(Files.isDirectory(path));
  }

  /** Whatever is at its end: an Org file, a former export, nothing. */
  @Test
  void aSymbolicLinkStays() throws IOException {
    Path org = Files.writeString(directory.resolve("a.org"), "* a\n");
    Path ours = directory.resolve("ours.ics");
    file.write(ours, FIRST);
    for (Path target : List.of(org, ours, directory.resolve("missing.ics"))) {
      Path link = Files.createSymbolicLink(directory.resolve("link.ics"), target);

      assertEquals(new Result.Refused(Reason.SYMBOLIC_LINK), file.write(link, SECOND));
      assertTrue(Files.isSymbolicLink(link));
      Files.delete(link);
    }
    assertEquals("* a\n", Files.readString(org));
    assertEquals(FIRST.text(), Files.readString(ours));
    assertFalse(Files.exists(directory.resolve("missing.ics"), LinkOption.NOFOLLOW_LINKS));
  }

  @Test
  void aMissingFolderIsNotMade() throws IOException {
    Path folder = directory.resolve("missing");

    assertInstanceOf(Result.Failed.class, file.write(folder.resolve("a.ics"), FIRST));
    assertFalse(Files.exists(folder));
  }

  /** Another program makes or changes the file after it was looked at. */
  @Test
  void aFileThatChangesMeanwhileStays() throws IOException {
    Path path = directory.resolve("orgami.ics");
    for (Optional<Calendar> before : List.of(Optional.<Calendar>empty(), Optional.of(FIRST))) {
      Files.deleteIfExists(path);
      if (before.isPresent()) {
        Files.writeString(path, before.get().text());
      }
      DiskStorage disk = new DiskStorage();
      CalendarStorage late =
          new CalendarStorage() {
            @Override
            public Found look(Path at) throws IOException {
              Found found = disk.look(at);
              Files.writeString(at, "foreign");
              return found;
            }

            @Override
            public void write(Path at, byte[] content, Optional<byte[]> expected)
                throws IOException {
              disk.write(at, content, expected);
            }
          };

      assertInstanceOf(Result.Failed.class, new CalendarFile(late).write(path, SECOND));
      assertArrayEquals("foreign".getBytes(), Files.readAllBytes(path));
      assertEquals(List.of(path), names());
    }
  }

  @Test
  void onlyACalendarOfOrgamiAtAnAbsolutePathIsAccepted() {
    assertThrows(IllegalArgumentException.class, () -> file.write(Path.of("orgami.ics"), FIRST));
    assertThrows(IllegalArgumentException.class, () -> file.write(Path.of("/"), FIRST));
    assertThrows(
        IllegalArgumentException.class,
        () -> file.write(directory.resolve("a.ics"), new Calendar("BEGIN:VCALENDAR\r\n", 0, 0)));
  }

  private List<Path> names() throws IOException {
    try (Stream<Path> names = Files.list(directory)) {
      return names.sorted().toList();
    }
  }

  private static Calendar calendar(String rest) {
    return new Calendar(CalendarExport.MARKER + rest, 0, 0);
  }
}
