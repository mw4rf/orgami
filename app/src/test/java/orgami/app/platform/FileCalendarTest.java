package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.FileCalendar.Fault;
import orgami.app.platform.FileCalendar.Report;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemReminder.Priority;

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
                "",
                DAY.minusDays(1),
                DAY,
                "Office",
                Optional.of(ShownCalendar.COLORS.getFirst()),
                Optional.empty())),
        events());
  }

  // --- Reminders and calendars -------------------------------------------------

  private static String task(String lines) {
    return "BEGIN:VTODO\n" + lines + "\nEND:VTODO\n";
  }

  private static CalendarInfo info(String name, String color, Kind kind) {
    return new CalendarInfo(name, Optional.empty(), Optional.of(color), kind, Origin.FILE);
  }

  @Test
  void aReminderHasWhatTheFileSays() throws IOException {
    Path file =
        write(
            "chores.ics",
            "COLOR:Tomato\n"
                + task(
                    "UID:1\nSUMMARY:Zqx\nDUE:20240229T093000Z\nPRIORITY:1\nDESCRIPTION:Bring it\n"
                        + "URL:https://example.org/zqx")
                + task("UID:2\nSUMMARY:Lamp\nDUE:20240301\nPRIORITY:5")
                + task("UID:3\nSUMMARY:Some day\nPRIORITY:9")
                + task("UID:4\nSUMMARY:Done\nSTATUS:COMPLETED\nCOMPLETED:20240228T120000Z")
                + task("UID:5\nSUMMARY:Before\nSTATUS:COMPLETED\nCOMPLETED:20240227T120000Z")
                + task("UID:6\nSUMMARY:Once\nSTATUS:COMPLETED"));
    assertEquals(State.ALLOWED, open(file));
    Optional<String> color = Optional.of("#ff6347");
    assertEquals(
        List.of(
            SystemReminder.at("Zqx", DAY.atTime(10, 30), "chores")
                .withPriority(Priority.HIGH)
                .withColor(color)
                .withNotes(Optional.of("Bring it"))
                .withAddress(Optional.of("https://example.org/zqx")),
            SystemReminder.onDay("Lamp", DAY.plusDays(1), "chores")
                .withPriority(Priority.MEDIUM)
                .withColor(color),
            SystemReminder.undated("Some day", "chores")
                .withPriority(Priority.LOW)
                .withColor(color),
            SystemReminder.undated("Done", "chores")
                .withDone(Optional.of(DAY.minusDays(1)))
                .withColor(color)),
        calendar.reminders(DAY.minusDays(1)));
    assertEquals(3, calendar.reminders(DAY).size());
    assertEquals(5, calendar.reminders(DAY.minusDays(2)).size());
    assertEquals(List.of(), events());
    assertEquals(List.of(info("chores", "#ff6347", Kind.REMINDERS)), calendar.calendars());

    calendar.close();
    assertEquals(List.of(), calendar.reminders(DAY));
    assertEquals(List.of(), calendar.calendars());
  }

  @Test
  void anEventHasItsNotesAndItsAddress() throws IOException {
    open(
        write(
            "a.ics", event("DTSTART:20240229\nDESCRIPTION:Bring it\nURL:https://example.org/zqx")));
    assertEquals(Optional.of("Bring it"), events().getFirst().notes());
    assertEquals(Optional.of("https://example.org/zqx"), events().getFirst().address());
  }

  @Test
  void aCalendarIsThereOnceForEachKindOfWhatItHas() throws IOException {
    Path both = write("both.ics", event("DTSTART:20240229") + task("SUMMARY:A"));
    Path events = write("events.ics", "COLOR:blue\n" + event("DTSTART:20240229"));
    Path reminders = write("reminders.ics", task("SUMMARY:B"));
    Path nothing = write("nothing.ics", "");
    String first = ShownCalendar.COLORS.get(0);
    assertEquals(State.ALLOWED, open(both, events, reminders, nothing));
    assertEquals(
        List.of(
            info("both", first, Kind.EVENTS),
            info("both", first, Kind.REMINDERS),
            info("events", "#0000ff", Kind.EVENTS),
            info("reminders", ShownCalendar.COLORS.get(1), Kind.REMINDERS),
            info("nothing", ShownCalendar.COLORS.get(2), Kind.EVENTS)),
        calendar.calendars());
    // What is in a calendar has its name and its colour.
    assertEquals(Optional.of(first), calendar.reminders(DAY).getFirst().color());
    assertEquals(
        List.of("both", "events"), events().stream().map(SystemEvent::calendar).sorted().toList());
  }

  @Test
  void aFolderWithAFileForEachThingIsOneCalendar() throws IOException {
    write("home/a1.ics", event("UID:a1\nDTSTART:20240229"));
    write("home/a2.ics", "COLOR:blue\n" + event("UID:a2\nDTSTART:20240229"));
    write("home/b1.ics", task("UID:b1\nSUMMARY:One"));
    write("home/b2.ics", event("UID:b2\nDTSTART:20240229") + task("UID:b2\nSUMMARY:Two"));
    // What was cancelled leaves a name that nobody has ever seen.
    write("home/c1.ics", event("UID:c1\nDTSTART:20240229\nSTATUS:CANCELLED"));
    write("home/d1.ics", event("UID:other\nDTSTART:20240229") + task("UID:d1\nSUMMARY:Three"));
    write("home/list.ics", task("UID:e1\nSUMMARY:Four") + task("UID:e2\nSUMMARY:Five"));
    open(directory.resolve("home"));
    String first = ShownCalendar.COLORS.get(0);
    String second = ShownCalendar.COLORS.get(1);
    assertEquals(
        List.of(
            info("home", "#0000ff", Kind.EVENTS),
            info("home", "#0000ff", Kind.REMINDERS),
            info("d1", first, Kind.EVENTS),
            info("d1", first, Kind.REMINDERS),
            info("list", second, Kind.REMINDERS)),
        calendar.calendars());
    assertEquals(
        List.of("home", "home", "d1", "list", "list"),
        calendar.reminders(DAY).stream().map(SystemReminder::calendar).toList());

    // Alone in its file, a reminder gives the folder its name as an event does.
    open(directory.resolve("home/b1.ics"));
    assertEquals("b1", calendar.calendars().getFirst().name());
  }

  /** They are read from a file beside the code: a line that is read wrongly would lose one. */
  @Test
  void thereAreNineColoursAndEachIsOne() {
    assertEquals(9, ShownCalendar.COLORS.size());
    assertEquals(9, ShownCalendar.COLORS.stream().distinct().count());
    for (String color : ShownCalendar.COLORS) {
      assertEquals(Optional.of(color), ShownCalendar.color(color));
    }
  }

  @Test
  void theColoursAreTheSameAtEveryStart() throws IOException {
    for (int i = 0; i < ShownCalendar.COLORS.size() + 1; i++) {
      write("home/" + (char) ('a' + i) + ".ics", event("UID:x\nDTSTART:20240229"));
    }
    Path home = directory.resolve("home");
    open(home);
    List<String> colors =
        calendar.calendars().stream().map(one -> one.color().orElseThrow()).toList();
    assertEquals(ShownCalendar.COLORS, colors.subList(0, ShownCalendar.COLORS.size()));
    assertEquals(ShownCalendar.COLORS.getFirst(), colors.getLast());
    FileCalendar later = new FileCalendar(Duration.ofHours(1), () -> zone);
    later.setPaths(List.of(home));
    later.open(false);
    assertEquals(calendar.calendars(), later.calendars());
    later.close();
  }

  @Test
  void theReportCountsTheRemindersApart() throws IOException {
    open(
        write(
            "a.ics",
            event("DTSTART:20240229")
                + task("SUMMARY:A\nDUE:20240229\nRRULE:FREQ=DAILY")
                + task("SUMMARY:B\nDUE:soon")
                + task("SUMMARY:C\nDUE;TZID=Nowhere:20240229T100000")
                + task("SUMMARY:D\nSTATUS:COMPLETED")),
        write("b.ics", task("SUMMARY:E")));
    assertEquals(new Report(2, 1, 0, 0, 0, 5, 1, 1, 1, Map.of()), calendar.report());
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
    // In the order of the preferences, and without a name.
    assertEquals(
        List.of(
            Optional.empty(),
            Optional.of(Fault.NOT_A_CALENDAR),
            Optional.of(Fault.MISSING),
            Optional.of(Fault.TOO_LARGE)),
        calendar.findings().stream().map(FileCalendar.Finding::fault).toList());
    assertEquals(1, calendar.findings().getFirst().counts().orElseThrow().events());
    assertFalse(calendar.findings().toString().contains("bad"));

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
    assertEquals(
        List.of(new FileCalendar.Finding(Optional.empty(), true, Optional.empty())),
        calendar.findings());
    calendar.close();
    assertEquals(List.of(), calendar.findings());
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
