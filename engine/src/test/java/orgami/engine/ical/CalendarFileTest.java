package orgami.engine.ical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.ical.CalendarExport.Calendar;
import orgami.engine.index.FileOutline;
import orgami.store.ExportFile.Outcome;
import orgami.store.ExportFile.Reason;
import orgami.store.SyntaxResolver;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WorkspaceSnapshot;

/** The marks of calendars, on the disk; the store tests every other rule. */
class CalendarFileTest {
  @TempDir private Path directory;
  private WorkspaceSnapshot workspace;

  @BeforeEach
  void load() throws IOException {
    Files.writeString(directory.resolve("a.org"), "* a\n");
    Files.writeString(directory.resolve("read.txt"), CalendarExport.MARKER);
    workspace =
        Workspace.open(
                new WorkspaceSettings(
                    List.of(directory), List.of("*.org", "*.txt"), List.of(), List.of(), 4096),
                SyntaxResolver.DEFAULTS,
                Runnable::run)
            .refresh()
            .join();
    assertEquals(2, workspace.files().size());
  }

  @Test
  void anExportReplacesTheFormerOne() throws IOException {
    CalendarFile file = new CalendarFile(directory.resolve("orgami.ics"));

    for (String title : List.of("é", "another")) {
      Calendar calendar = calendar(title);
      assertEquals(new Outcome.Written(), file.write(calendar, workspace));
      assertEquals(calendar.text(), Files.readString(directory.resolve("orgami.ics")));
    }
    try (Stream<Path> names = Files.list(directory)) {
      assertEquals(3, names.count());
    }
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
      })
  void aCalendarThatNoExportMadeStays(String content) throws IOException {
    Path path = Files.writeString(directory.resolve("orgami.ics"), content);

    assertEquals(
        new Outcome.Refused(Reason.FOREIGN_FILE),
        new CalendarFile(path).write(calendar("a"), workspace));
    assertEquals(content, Files.readString(path));
  }

  /** The preferences may load files with any name; one of them has the mark here. */
  @Test
  void theFilesOfTheWorkspaceStay() throws IOException {
    assertEquals(
        new Outcome.Refused(Reason.ORG_NAME),
        new CalendarFile(directory.resolve("a.org")).write(calendar("a"), workspace));
    assertEquals(
        new Outcome.Refused(Reason.WORKSPACE_FILE),
        new CalendarFile(directory.resolve("read.txt")).write(calendar("a"), workspace));
    assertEquals("* a\n", Files.readString(directory.resolve("a.org")));
    assertEquals(CalendarExport.MARKER, Files.readString(directory.resolve("read.txt")));
  }

  @Test
  void onlyACalendarOfOrgamiIsWritten() {
    CalendarFile file = new CalendarFile(directory.resolve("orgami.ics"));

    assertThrows(
        IllegalArgumentException.class,
        () -> file.write(new Calendar("BEGIN:VCALENDAR\r\n", 0, 0), workspace));
  }

  private static Calendar calendar(String title) {
    String preferences = "[ical]\nenabled = true\ninclude = \"date:any\"\n";
    return (Calendar)
        CalendarExport.of(
            List.of(
                FileOutline.of(
                    orgami.engine.Files.file(
                        "/a.org", preferences, "* " + title + " <2026-12-02 Wed>\n"))),
            List.of(),
            orgami.engine.Files.preferences(preferences),
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
  }
}
