package orgami.engine.ical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.ical.ReadTask.Priority;
import orgami.engine.query.Days;

/** The tasks of a calendar that is read, and the notes and addresses of its events. */
class ReadTaskTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final Days YEAR =
      new Days(LocalDate.parse("2024-01-01"), LocalDate.parse("2024-12-31"));

  /** Always five hours behind, whatever Java thinks of its name. */
  private static final String ZONE_OF_THE_FILE =
      """
      BEGIN:VTIMEZONE
      TZID:Invented Standard Time
      BEGIN:STANDARD
      DTSTART:19700101T000000
      TZOFFSETFROM:-0500
      TZOFFSETTO:-0500
      END:STANDARD
      END:VTIMEZONE
      """;

  private static ReadCalendar read(String components) {
    return ReadCalendar.of(
            ("BEGIN:VCALENDAR\n" + components + "END:VCALENDAR\n").getBytes(StandardCharsets.UTF_8),
            PARIS)
        .orElseThrow();
  }

  private static String component(String name, String lines) {
    return "BEGIN:" + name + "\n" + lines.strip() + "\nEND:" + name + "\n";
  }

  /** Reads tasks, given by their lines without BEGIN and END. */
  private static ReadCalendar calendar(String... tasks) {
    StringBuilder text = new StringBuilder();
    for (String task : tasks) {
      text.append(component("VTODO", task));
    }
    return read(text.toString());
  }

  private static ReadTask only(ReadCalendar calendar) {
    assertEquals(1, calendar.tasks().size());
    return calendar.tasks().getFirst();
  }

  private static List<String> titles(ReadCalendar calendar) {
    return calendar.tasks().stream().map(ReadTask::title).toList();
  }

  // --- What a task says --------------------------------------------------------

  @Test
  void readsAllThatATaskSays() {
    ReadCalendar calendar =
        calendar(
            """
            UID:one@example.org
            SUMMARY:Water the plants\\, then\\nrest
            DTSTART;VALUE=DATE:20240301
            DUE;TZID=America/New_York:20240305T200000
            PRIORITY:5
            DESCRIPTION:The fern\\; first\\n\\n  the cactus\\\\never
            URL;VALUE=URI:https://example.org/plants?a=1\\,2;b
            STATUS:COMPLETED
            COMPLETED:20240304T233000Z
            BEGIN:VALARM
            DESCRIPTION:An alarm
            TRIGGER:-PT15M
            END:VALARM
            """);
    assertEquals(
        new ReadTask(
            "one@example.org",
            "Water the plants, then rest",
            Optional.of(LocalDate.parse("2024-03-06")),
            Optional.of(LocalTime.parse("02:00")),
            true,
            Optional.of(LocalDate.parse("2024-03-05")),
            Priority.MEDIUM,
            Optional.of("The fern; first\n\n  the cactus\\never"),
            Optional.of("https://example.org/plants?a=1\\,2;b")),
        only(calendar));
    assertEquals(0, calendar.undatedTasks());
    assertEquals(0, calendar.repeatedTasks());
    assertEquals(0, calendar.unknownTaskZones());
  }

  @Test
  void aTaskThatSaysNothingIsOneWithoutADay() {
    ReadCalendar calendar = calendar("UID:a", "");
    ReadTask nothing =
        new ReadTask(
            "",
            "",
            Optional.empty(),
            Optional.empty(),
            false,
            Optional.empty(),
            Priority.NONE,
            Optional.empty(),
            Optional.empty());
    assertEquals(2, calendar.tasks().size());
    assertEquals(Optional.empty(), calendar.tasks().getFirst().due());
    assertEquals(nothing, calendar.tasks().getLast());
    assertEquals(0, calendar.undatedTasks());
    assertEquals(nothing, only(calendar("DESCRIPTION: \\n \nURL:\nPRIORITY:0")));
  }

  // --- Its date ----------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "DUE;VALUE=DATE:20240229, 2024-02-29,",
    "DTSTART;VALUE=DATE:20240229, 2024-02-29,",
    "DTSTART:20240229T101500, 2024-02-29, 10:15",
    "DUE:20240229T000000, 2024-02-29, 00:00",
    "DUE:20240229T233000Z, 2024-03-01, 00:30",
    "DUE;TZID=Europe/Paris:20240731T180000, 2024-07-31, 18:00",
    "DUE;TZID=Asia/Tokyo:20240801T030000, 2024-07-31, 20:00",
    "DUE;TZID=Invented Standard Time:20240131T200000, 2024-02-01, 02:00",
    // The clock leaves that hour out: one without a zone is there all the same.
    "DUE:20240331T023000, 2024-03-31, 02:30",
    "DUE;TZID=Europe/Paris:20240331T023000, 2024-03-31, 03:30"
  })
  void isDueByTheClockOfTheUserAsAnEventStarts(String line, LocalDate day, LocalTime time) {
    // A zone may be defined after what has it.
    ReadCalendar calendar =
        read(
            component("VTODO", line)
                + component("VEVENT", line.replace("DUE", "DTSTART"))
                + ZONE_OF_THE_FILE);
    ReadTask task = only(calendar);
    assertEquals(Optional.of(day), task.due());
    assertEquals(Optional.ofNullable(time), task.time());
    assertEquals(0, calendar.unknownTaskZones());

    Occurrence event = calendar.on(YEAR).getFirst();
    assertEquals(event.start().toLocalDate(), day);
    assertEquals(event.wholeDay(), time == null);
    assertEquals(event.start().toLocalTime(), time == null ? LocalTime.MIDNIGHT : time);
  }

  @Test
  void aZoneThatIsNotKnownIsThatOfTheUserAndIsCounted() {
    ReadCalendar calendar = calendar("DUE;TZID=Nowhere:20240229T101500", "DUE:20240101");
    assertEquals(Optional.of(LocalTime.parse("10:15")), calendar.tasks().getFirst().time());
    assertEquals(1, calendar.unknownTaskZones());
    assertEquals(0, calendar.unknownZones());
  }

  @ParameterizedTest
  @ValueSource(strings = {"DUE:soon", "DUE:20240230", "DUE:", "DTSTART:2024-01-01"})
  void oneWhoseDateCannotBeReadIsKeptWithoutADayAndCounted(String line) {
    ReadCalendar calendar = calendar("SUMMARY:Kept\n" + line);
    assertEquals("Kept", only(calendar).title());
    assertEquals(Optional.empty(), only(calendar).due());
    assertEquals(Optional.empty(), only(calendar).time());
    assertEquals(1, calendar.undatedTasks());
    assertEquals(0, calendar.undated());
  }

  @Test
  void aDayThatItIsDueIsNotGuessedFromItsStart() {
    ReadCalendar calendar = calendar("DTSTART:20240101\nDUE:soon");
    assertEquals(Optional.empty(), only(calendar).due());
    assertEquals(1, calendar.undatedTasks());
  }

  // --- Done, priority ----------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "STATUS:COMPLETED, true,",
    "STATUS:completed, true,",
    "COMPLETED:20240229T233000Z, true, 2024-03-01",
    "COMPLETED;VALUE=DATE:20240229, true, 2024-02-29",
    "COMPLETED:once, true,",
    "STATUS:NEEDS-ACTION, false,",
    "STATUS:IN-PROCESS, false,",
    "PERCENT-COMPLETE:50, false,"
  })
  void isDoneByItsStatusOrByTheTimeItWas(String line, boolean done, LocalDate day) {
    ReadCalendar calendar = calendar(line);
    assertEquals(done, only(calendar).done());
    assertEquals(Optional.ofNullable(day), only(calendar).doneOn());
    assertEquals(0, calendar.undatedTasks());
  }

  @ParameterizedTest
  @CsvSource({
    "0, NONE",
    "1, HIGH",
    "4, HIGH",
    "5, MEDIUM",
    "6, LOW",
    "9, LOW",
    "10, NONE",
    "-1, NONE",
    "high, NONE",
    "٣, NONE"
  })
  void hasOneOfThreePriorities(String written, Priority priority) {
    assertEquals(priority, only(calendar("PRIORITY:" + written)).priority());
  }

  // --- Which tasks -------------------------------------------------------------

  @Test
  void aCancelledOneIsLeftOut() {
    ReadCalendar calendar =
        calendar(
            "UID:a\nSUMMARY:There",
            "UID:b\nSUMMARY:Gone\nSTATUS:CANCELLED\nDUE;TZID=Nowhere:x\nRRULE:FREQ=DAILY",
            "SUMMARY:Gone too\nSTATUS:cancelled");
    assertEquals(List.of("There"), titles(calendar));
    assertEquals(0, calendar.undatedTasks() + calendar.repeatedTasks());
  }

  @Test
  void oneThatRepeatsIsThereOnceAtItsDate() {
    ReadCalendar calendar =
        calendar(
            "UID:a\nDUE:20240105\nRRULE:FREQ=WEEKLY",
            "UID:b\nDUE:20240106\nRRULE:FREQ=NEVER-HEARD-OF",
            "UID:c\nDUE:20240107");
    assertEquals(
        List.of("2024-01-05", "2024-01-06", "2024-01-07"),
        calendar.tasks().stream().map(task -> task.due().orElseThrow().toString()).toList());
    assertEquals(2, calendar.repeatedTasks());
    assertEquals(0, calendar.unknownRules());
  }

  @Test
  void ofOneIdentityTheLatestRevisionIsThere() {
    assertEquals(
        List.of("New", "Last", "No identity", "No identity"),
        titles(
            calendar(
                "UID:a\nSUMMARY:Old\nSEQUENCE:1",
                "UID:b\nSUMMARY:First",
                "SUMMARY:No identity",
                "UID:a\nSUMMARY:New\nSEQUENCE:10",
                "UID:a\nSUMMARY:Older\nSEQUENCE:2",
                "UID:b\nSUMMARY:Last",
                "SUMMARY:No identity")));
    assertEquals(
        List.of(), titles(calendar("UID:a\nSEQUENCE:1\nSTATUS:CANCELLED", "UID:a\nSUMMARY:Old")));
  }

  /** That one time of it is done or cancelled does not take the others away. */
  @Test
  void theWholeSeriesComesBeforeOneOfItsTimes() {
    String series = "UID:a\nSUMMARY:Series\nDUE:20240105\nRRULE:FREQ=WEEKLY";
    String time = "UID:a\nSUMMARY:Time\nRECURRENCE-ID:20240112\nSEQUENCE:7\nSTATUS:CANCELLED";
    assertEquals(List.of("Series"), titles(calendar(series, time)));
    assertEquals(List.of("Series"), titles(calendar(time, series)));
    assertEquals(
        List.of("Later"),
        titles(
            calendar(
                "UID:a\nSUMMARY:Later\nRECURRENCE-ID:20240112\nSEQUENCE:2",
                "UID:a\nSUMMARY:Sooner\nRECURRENCE-ID:20240105\nSEQUENCE:1")));
  }

  @Test
  void tasksAndEventsAreCountedApart() {
    ReadCalendar calendar =
        read(
            component("VTODO", "UID:a\nDUE:20240105")
                + component("VEVENT", "UID:a\nDTSTART:20240105")
                + component("VJOURNAL", "UID:a\nDTSTART:20240105"));
    assertEquals(1, calendar.events());
    assertEquals(1, calendar.on(YEAR).size());
    assertEquals(1, calendar.tasks().size());
  }

  // --- Events ------------------------------------------------------------------

  @Test
  void anEventHasItsNotesAndItsAddressAtEachOfItsTimes() {
    ReadCalendar calendar =
        read(
            component(
                    "VEVENT",
                    """
                    UID:a
                    DTSTART:20240105
                    RRULE:FREQ=DAILY;COUNT=2
                    DESCRIPTION:Bring\\n- a cake\\n- a \\, knife\\n
                    URL:https://example.org/party
                    """)
                + component("VEVENT", "UID:b\nDTSTART:20240201"));
    List<Occurrence> found = calendar.on(YEAR);
    assertEquals(3, found.size());
    for (Occurrence one : found.subList(0, 2)) {
      assertEquals(Optional.of("Bring\n- a cake\n- a , knife"), one.notes());
      assertEquals(Optional.of("https://example.org/party"), one.address());
    }
    assertEquals(Optional.empty(), found.getLast().notes());
    assertEquals(Optional.empty(), found.getLast().address());
  }

  @Test
  void longNotesAreCutAndALongAddressIsLeftOut() {
    String lines =
        "DESCRIPTION:"
            + "\uD83C\uDF35".repeat(20_000)
            + "\nURL:https://example.org/"
            + "a".repeat(3000);
    ReadTask task = only(calendar(lines));
    String notes = task.notes().orElseThrow();
    // Each of these characters takes two places, and none is cut in two.
    assertEquals("\uD83C\uDF35".repeat(5000), notes);
    assertEquals(Optional.empty(), task.address());
    assertEquals(Optional.empty(), only(calendar("URL:https://example.org/\u0007")).address());
  }

  // --- Bounds ------------------------------------------------------------------

  @Test
  void nothingOfATextIsInADescription() {
    String lines = "UID:Zqx\nSUMMARY:Zqx\nDESCRIPTION:Zqx\nURL:Zqx\n";
    ReadCalendar calendar =
        read(component("VTODO", lines) + component("VEVENT", lines + "DTSTART:20240105"));
    assertEquals(1, calendar.on(YEAR).size());
    assertFalse((calendar + " " + calendar.tasks() + calendar.on(YEAR)).contains("Zqx"));
  }

  @Test
  void aTimeNeedsADayAndADayItWasDoneNeedsThatItIs() {
    assertThrows(
        IllegalArgumentException.class,
        () -> task(Optional.empty(), Optional.of(LocalTime.NOON), false, Optional.empty()));
    assertThrows(
        IllegalArgumentException.class,
        () -> task(Optional.empty(), Optional.empty(), false, Optional.of(LocalDate.EPOCH)));
  }

  private static ReadTask task(
      Optional<LocalDate> due, Optional<LocalTime> time, boolean done, Optional<LocalDate> doneOn) {
    return new ReadTask(
        "", "", due, time, done, doneOn, Priority.NONE, Optional.empty(), Optional.empty());
  }

  /** Any bytes, alone and inside a task, in the whole file or in place of a part of a good one. */
  @Test
  void anyBytesAreReadToTheEnd() {
    byte[] good =
        ("BEGIN:VCALENDAR\r\n"
                + ZONE_OF_THE_FILE
                + component("VTODO", "UID:a\nDUE;TZID=Invented Standard Time:20240105T100000")
                + component("VEVENT", "UID:b\nDTSTART:20240105\nRRULE:FREQ=DAILY;COUNT=3")
                + "END:VCALENDAR\r\n")
            .getBytes(StandardCharsets.UTF_8);
    for (int seed = 0; seed < 5000; seed++) {
      Random random = new Random(seed);
      byte[] bytes = new byte[random.nextInt(200)];
      random.nextBytes(bytes);
      endsWell(bytes, seed);

      byte[] changed = good.clone();
      for (int i = random.nextInt(1, 6); i > 0; i--) {
        changed[random.nextInt(changed.length)] = (byte) random.nextInt(256);
      }
      endsWell(changed, seed);
      endsWell(Arrays.copyOf(good, random.nextInt(good.length)), seed);
    }
  }

  /** What follows is made of what the reader looks for, so that each way through it is taken. */
  @Test
  void anyLinesInATaskAreReadToTheEnd() {
    List<String> names =
        List.of(
            "UID",
            "SUMMARY",
            "DUE",
            "DTSTART",
            "COMPLETED",
            "STATUS",
            "PRIORITY",
            "DESCRIPTION",
            "URL",
            "RRULE",
            "RDATE",
            "RECURRENCE-ID",
            "SEQUENCE",
            "X-OTHER",
            "");
    List<String> parameters =
        List.of(
            "",
            "",
            "",
            ";VALUE=DATE",
            ";TZID=Europe/Paris",
            ";TZID=Nowhere",
            ";TZID=",
            ";TZID=\"Invented Standard Time\"",
            ";=",
            ";;",
            ";TZID=/a/b");
    List<String> values =
        List.of(
            "20240105",
            "20240105T100000",
            "20240105T100000Z",
            "00000101T000000Z",
            "99991231T235960Z",
            "99991231",
            "20240230",
            "20240105T250000",
            "COMPLETED",
            "CANCELLED",
            "5",
            "999999999",
            "99999999999",
            "FREQ=DAILY",
            "\\",
            "a\\nb",
            "",
            " ",
            "https://example.org/");
    int kept = 0;
    for (int seed = 0; seed < 20_000; seed++) {
      Random random = new Random(seed);
      StringBuilder lines = new StringBuilder();
      for (int i = random.nextInt(8); i > 0; i--) {
        lines
            .append(any(names, random))
            .append(any(parameters, random))
            .append(random.nextInt(20) == 0 ? "" : ":")
            .append(random.nextInt(4) == 0 ? noise(random) : any(values, random))
            .append(random.nextInt(10) == 0 ? "\n " : "\n");
      }
      String text =
          "BEGIN:VCALENDAR\n"
              + ZONE_OF_THE_FILE
              + "BEGIN:VTODO\n"
              + lines
              + "X-END:\nEND:VTODO\nEND:VCALENDAR\n";
      Optional<ReadCalendar> calendar = endsWell(text.getBytes(StandardCharsets.UTF_8), seed);
      int which = seed;
      assertTrue(calendar.isPresent(), () -> "seed " + which);
      kept += calendar.get().tasks().size();
    }
    assertTrue(kept > 10_000, "the lines are hardly ever a task");
  }

  private static String any(List<String> all, Random random) {
    return all.get(random.nextInt(all.size()));
  }

  /** Any characters that do not end the line. */
  private static String noise(Random random) {
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(12); i > 0; i--) {
      char c = (char) random.nextInt(random.nextBoolean() ? 128 : 65_536);
      text.append(c == '\n' ? ' ' : c);
    }
    return text.toString();
  }

  private static Optional<ReadCalendar> endsWell(byte[] bytes, int seed) {
    try {
      Optional<ReadCalendar> calendar = ReadCalendar.of(bytes, PARIS);
      calendar.ifPresent(one -> {
        one.on(YEAR);
        assertTrue(one.undatedTasks() <= one.tasks().size());
        assertTrue(one.repeatedTasks() <= one.tasks().size());
        assertTrue(one.unknownTaskZones() <= one.tasks().size());
      });
      return calendar;
    } catch (RuntimeException e) {
      return fail("seed " + seed, e);
    }
  }
}
