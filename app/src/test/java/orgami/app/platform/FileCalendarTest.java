package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.platform.FileCalendar.Fault;
import orgami.app.platform.SystemCalendar.State;

/** The calendar of files made here. */
class FileCalendarTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);
  private static final String POLLER = "orgami-calendar-poll";

  @TempDir private Path directory;
  private final Semaphore changes = new Semaphore(0);
  private volatile ZoneId zone = ZoneId.of("Europe/Paris");
  private final FileCalendar calendar = new FileCalendar(Duration.ofMillis(20), () -> zone);

  @BeforeEach
  void listen() {
    calendar.setOnChange(changes::release);
  }

  @AfterEach
  void close() {
    calendar.close();
  }

  private static String event(String lines) {
    return "BEGIN:VEVENT\n" + lines + "\nEND:VEVENT\n";
  }

  private Path write(String name, String content) throws IOException {
    Path file = directory.resolve(name);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, "BEGIN:VCALENDAR\n" + content + "END:VCALENDAR\n");
  }

  private State open(Path... paths) {
    calendar.setPaths(List.of(paths));
    return calendar.open(true);
  }

  private List<SystemEvent> events() {
    return calendar.events(DAY, DAY);
  }

  private static boolean polls() {
    return Thread.getAllStackTraces().keySet().stream()
        .anyMatch(thread -> thread.getName().equals(POLLER) && thread.isAlive());
  }

  @Test
  void anEventHasWhatTheFileSays() throws IOException {
    Path file =
        write(
            "work.ics",
            "COLOR:Tomato\n"
                + event("SUMMARY:Zqx\nLOCATION:Hall\nDTSTART:20240229T093000Z\nDURATION:PT1H"));
    assertEquals(State.ALLOWED, open(file));
    assertEquals(
        List.of(
            SystemEvent.timed(
                "Zqx",
                DAY.atTime(10, 30),
                DAY.atTime(11, 30),
                "work",
                Optional.of("#ff6347"),
                Optional.of("Hall"))),
        events());

    write(
        "work.ics",
        "X-WR-CALNAME:Office\nCOLOR:no colour\n" + event("DTSTART:20240228\nDTEND:20240301"));
    calendar.open(false);
    assertEquals(
        List.of(
            SystemEvent.allDay(
                "", DAY.minusDays(1), DAY, "Office", Optional.empty(), Optional.empty())),
        events());
  }

  @Test
  void aFolderStandsForItsOwnFilesOnly() throws IOException {
    write("home/a1.ics", event("UID:a1\nSUMMARY:One\nDTSTART:20240229"));
    write("home/club.ICS", event("UID:b\nSUMMARY:Two\nDTSTART:20240229"));
    write("home/.a2.ics", event("SUMMARY:Hidden\nDTSTART:20240229"));
    write("home/notes.txt", event("SUMMARY:Text\nDTSTART:20240229"));
    write("home/below/a3.ics", event("SUMMARY:Below\nDTSTART:20240229"));
    Path home = directory.resolve("home");
    // Named twice, it is there once.
    assertEquals(State.ALLOWED, open(home, home.resolve("a1.ics")));
    assertEquals(
        List.of("One in home", "Two in club"),
        events().stream()
            .map(event -> event.title() + " in " + event.calendar())
            .sorted()
            .toList());
    assertEquals(2, calendar.report().files());
    assertEquals(2, calendar.report().events());
  }

  @Test
  void whatCannotBeReadIsNamedAndTheRestIsShown() throws IOException {
    Path good = write("good.ics", event("DTSTART:20240229"));
    Path bad = Files.writeString(directory.resolve("bad.ics"), "secret");
    Path missing = directory.resolve("missing.ics");
    Path large = directory.resolve("large.ics");
    try (var channel = new java.io.RandomAccessFile(large.toFile(), "rw")) {
      channel.setLength(FileCalendar.LARGEST_MB * 1024L * 1024 + 1);
    }
    assertEquals(State.ALLOWED, open(good, bad, missing, large));
    assertEquals(1, events().size());
    assertEquals(1, calendar.report().files());
    assertEquals(
        Map.of(bad, Fault.NOT_A_CALENDAR, missing, Fault.MISSING, large, Fault.TOO_LARGE),
        calendar.report().faults());

    assertEquals(State.FAILED, open(bad));
    assertEquals(State.NOT_AVAILABLE, open());
  }

  @Test
  void theExportOfOrgamiIsLeftOut() throws IOException {
    Path file =
        Files.writeString(
            directory.resolve("orgami.ics"),
            orgami.engine.ical.CalendarExport.MARKER
                + event("DTSTART:20240229").replace("\n", "\r\n")
                + "END:VCALENDAR\r\n");
    assertEquals(State.ALLOWED, open(file));
    assertEquals(List.of(), events());
    assertEquals(Map.of(), calendar.report().faults());
  }

  @Test
  void aChangeIsToldUntilItIsClosed() throws Exception {
    Path file = write("home/a.ics", event("DTSTART:20240229"));
    open(file.getParent());
    Thread.sleep(100);
    assertEquals(0, changes.availablePermits());

    write("home/b.ics", event("DTSTART:20240229"));
    assertTrue(changes.tryAcquire(10, TimeUnit.SECONDS));
    calendar.open(false);
    assertEquals(2, events().size());

    Files.delete(file);
    changes.drainPermits();
    assertTrue(changes.tryAcquire(10, TimeUnit.SECONDS));
    calendar.open(false);
    assertEquals(1, events().size());

    assertTrue(polls());
    calendar.close();
    changes.drainPermits();
    write("home/c.ics", event("DTSTART:20240229"));
    for (int i = 0; polls() && i < 100; i++) {
      Thread.sleep(20);
    }
    assertTrue(!polls());
    assertEquals(0, changes.availablePermits());
    assertEquals(List.of(), events());
  }

  @Test
  void anotherTimeZoneOfTheUserCountsAtOnce() throws IOException {
    open(write("a.ics", event("DTSTART:20240229T093000Z")));
    zone = ZoneId.of("Asia/Tokyo");
    calendar.open(false);
    assertEquals(DAY.atTime(18, 30), events().getFirst().start());
  }
}
