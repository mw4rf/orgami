package orgami.engine.ical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.query.Days;

/** The files are made here; the user is in Paris. */
class ReadCalendarTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final Days YEAR = days("2024-01-01", "2024-12-31");

  private static Days days(String first, String last) {
    return new Days(LocalDate.parse(first), LocalDate.parse(last));
  }

  private static Optional<ReadCalendar> read(String text) {
    return ReadCalendar.of(text.getBytes(StandardCharsets.UTF_8), PARIS);
  }

  /** Reads events, given by their lines without BEGIN and END. */
  private static ReadCalendar calendar(String... events) {
    StringBuilder text = new StringBuilder("BEGIN:VCALENDAR\nVERSION:2.0\n");
    for (String event : events) {
      text.append("BEGIN:VEVENT\n").append(event.strip()).append("\nEND:VEVENT\n");
    }
    return read(text + "END:VCALENDAR\n").orElseThrow();
  }

  /** Reads the same after definitions of time zones, as {@link #definition} makes them. */
  private static ReadCalendar calendar(List<String> definitions, String... events) {
    StringBuilder text = new StringBuilder("BEGIN:VCALENDAR\r\nPRODID:Outlook-shaped\r\n");
    definitions.forEach(text::append);
    for (String event : events) {
      text.append("BEGIN:VEVENT\r\n").append(event.strip()).append("\r\nEND:VEVENT\r\n");
    }
    return read(text + "END:VCALENDAR\r\n").orElseThrow();
  }

  /**
   * @param parts STANDARD or DAYLIGHT, the offsets from and to, the start and what comes after it,
   *     with a space between them
   */
  private static String definition(String name, String... parts) {
    StringBuilder text = new StringBuilder("BEGIN:VTIMEZONE\r\nTZID:" + name + "\r\n");
    for (String part : parts) {
      String[] words = part.split(" ");
      text.append(
          "BEGIN:%s\r\nDTSTART:%s\r\nTZOFFSETFROM:%s\r\nTZOFFSETTO:%s\r\n"
              .formatted(words[0], words[3], words[1], words[2]));
      for (String line : List.of(words).subList(4, words.length)) {
        text.append(line).append("\r\n");
      }
      text.append("END:").append(words[0]).append("\r\n");
    }
    return text + "END:VTIMEZONE\r\n";
  }

  /** As Outlook writes them, with a start in 1601 that is no change of clock. */
  private static final String ROMANCE =
      definition(
          "Romance Standard Time",
          "STANDARD +0200 +0100 16010101T030000 RRULE:FREQ=YEARLY;BYDAY=-1SU;BYMONTH=10",
          "DAYLIGHT +0100 +0200 16010101T020000 RRULE:FREQ=YEARLY;BYDAY=-1SU;BYMONTH=3");

  private static final String EASTERN =
      definition(
          "(UTC-05:00) Eastern Time (US & Canada)",
          "STANDARD -0400 -0500 16010101T020000 RRULE:FREQ=YEARLY;BYDAY=1SU;BYMONTH=11",
          "DAYLIGHT -0500 -0400 16010101T020000 RRULE:FREQ=YEARLY;BYDAY=2SU;BYMONTH=3");

  private static List<String> starts(ReadCalendar calendar, Days days) {
    return calendar.on(days).stream().map(one -> one.start().toString()).sorted().toList();
  }

  // --- Lines -------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"\n", "\r\n"})
  void readsFoldsEscapesQuotesAndAMark(String end) {
    String text =
        """
        \uFEFFBEGIN:VCALENDAR
        X-WR-CALNAME:Home\\, sweet
        COLOR:tomato
        X-APPLE-CALENDAR-COLOR:#1BADF8FF
        BEGIN:VTIMEZONE
        TZID:Europe/Paris
        BEGIN:STANDARD
        DTSTART:19701025T030000
        END:STANDARD
        END:VTIMEZONE
        BEGIN:VEVENT
        SUMMARY;ALTREP="cid:a;b:c";LANGUAGE=en:Lunch\\; with\\nfr
         iends \\\\ co
        LOCATION:Caf
        \té
        DTSTART;TZID="Europe/Paris":20240229T123000
        DURATION:PT1H30M
        BEGIN:VALARM
        SUMMARY:Alarm
        DTSTART:20200101
        END:VALARM
        END:VEVENT
        BEGIN:VTODO
        DTSTART:20240229
        END:VTODO
        END:VCALENDAR
        """
            .replace("\n", end);
    ReadCalendar calendar = read(text).orElseThrow();

    assertEquals(Optional.of("Home, sweet"), calendar.name());
    assertEquals(Optional.of("#1BADF8"), calendar.color());
    assertEquals(
        List.of(
            new Occurrence(
                "Lunch; with friends \\ co",
                Optional.of("Café"),
                LocalDateTime.parse("2024-02-29T12:30"),
                LocalDateTime.parse("2024-02-29T14:00"),
                false)),
        calendar.on(YEAR));
    assertEquals(0, calendar.unknownZones());
  }

  /** Some programs fold after 75 bytes, in the middle of a character. */
  @Test
  void aFoldWithinACharacterIsTakenOut() {
    byte[] start = "BEGIN:VCALENDAR\r\nX-WR-CALNAME:Et".getBytes(StandardCharsets.UTF_8);
    byte[] end = "\r\nEND:VCALENDAR\r\n".getBytes(StandardCharsets.UTF_8);
    byte[] text = new byte[start.length + 5 + end.length];
    System.arraycopy(start, 0, text, 0, start.length);
    System.arraycopy(
        new byte[] {(byte) 0xC3, '\r', '\n', ' ', (byte) 0xA9}, 0, text, start.length, 5);
    System.arraycopy(end, 0, text, start.length + 5, end.length);

    assertEquals(Optional.of("Eté"), ReadCalendar.of(text, PARIS).flatMap(ReadCalendar::name));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "secret",
        "<html>: secret",
        "BEGIN:VCARD\nEND:VCARD",
        "BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:secret",
        "BEGIN:VCALENDAR\nBEGIN:VEVENT\nEND:VCALENDAR",
        "BEGIN:VCALENDAR\nEND:VCALENDAR\nSUMMARY:secret"
      })
  void whatIsNoWholeCalendarIsNone(String text) {
    assertTrue(read(text).isEmpty());
  }

  @Test
  void knowsTheExportOfOrgami() {
    assertTrue(
        ReadCalendar.isOwnExport(
            (CalendarExport.MARKER + "END:VCALENDAR").getBytes(StandardCharsets.UTF_8)));
    assertFalse(ReadCalendar.isOwnExport("BEGIN:VCALENDAR".getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  void nothingOfTheContentIsInAText() {
    ReadCalendar calendar = calendar("SUMMARY:Zqx\nLOCATION:Zqx\nDTSTART:20240229");
    assertEquals("ReadCalendar[events=1]", calendar.toString());
    assertFalse(calendar.on(YEAR).toString().contains("Zqx"));
    assertFalse(
        CalendarLine.of("SUMMARY:Zqx".getBytes(StandardCharsets.UTF_8)).toString().contains("Zqx"));
  }

  // --- Times -------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "DTSTART:20240710T120000,                                2024-07-10T12:00, 2024-07-10T12:00",
    "DTSTART:20240710T120000Z,                               2024-07-10T14:00, 2024-07-10T14:00",
    "DTSTART;TZID=America/New_York:20240710T120000,          2024-07-10T18:00, 2024-07-10T18:00",
    "DTSTART;TZID=/x.org/2024/Asia/Tokyo:20240710T120000,    2024-07-10T05:00, 2024-07-10T05:00",
    "DTSTART;VALUE=DATE:20240710,                            2024-07-10T00:00, 2024-07-11T00:00",
    "DTSTART:20240710/DTEND:20240713,                        2024-07-10T00:00, 2024-07-13T00:00",
    "DTSTART:20240710/DURATION:P1W,                          2024-07-10T00:00, 2024-07-17T00:00",
    "DTSTART:20240710T220000/DTEND:20240711T010000,          2024-07-10T22:00, 2024-07-11T01:00",
    "DTSTART:20240710T220000/DTEND:20240710T210000,          2024-07-10T22:00, 2024-07-10T22:00",
    // A day of the calendar has 23 hours when the clocks go forward.
    "DTSTART;TZID=Europe/Paris:20240330T120000/DURATION:P1D, 2024-03-30T12:00, 2024-03-31T12:00",
    "DTSTART;TZID=Europe/Paris:20240330T120000/DURATION:PT24H, 2024-03-30T12:00, 2024-03-31T13:00"
  })
  void readsATime(String lines, String start, String end) {
    ReadCalendar calendar = calendar(lines.replaceAll("/(?=D(TEND|URATION))", "\n"));
    Occurrence one = calendar.on(YEAR).getFirst();
    assertEquals(LocalDateTime.parse(start), one.start());
    assertEquals(LocalDateTime.parse(end), one.end());
    assertEquals(0, calendar.unknownZones());
  }

  @Test
  void anUnknownZoneIsThatOfTheUserAndIsCounted() {
    ReadCalendar calendar =
        calendar(
            "DTSTART;TZID=Zqx Standard Time:20240710T120000"
                + "\nDTEND;TZID=Zqx Standard Time:20240710T130000",
            "DTSTART:20240711T120000Z");
    assertEquals(List.of("2024-07-10T12:00", "2024-07-11T14:00"), starts(calendar, YEAR));
    assertEquals(1, calendar.unknownZones());
  }

  /** Seen from Paris; the hours are those of 2024, worked out by hand. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          Romance Standard Time                   | 20240330T120000 | 2024-03-30T12:00
          Romance Standard Time                   | 20240331T120000 | 2024-03-31T12:00
          Romance Standard Time                   | 20241026T120000 | 2024-10-26T12:00
          Romance Standard Time                   | 20241027T120000 | 2024-10-27T12:00
          (UTC-05:00) Eastern Time (US & Canada)  | 20240309T120000 | 2024-03-09T18:00
          (UTC-05:00) Eastern Time (US & Canada)  | 20240310T015959 | 2024-03-10T07:59:59
          (UTC-05:00) Eastern Time (US & Canada)  | 20240310T030000 | 2024-03-10T08:00
          (UTC-05:00) Eastern Time (US & Canada)  | 20240310T120000 | 2024-03-10T17:00
          (UTC-05:00) Eastern Time (US & Canada)  | 20241102T120000 | 2024-11-02T17:00
          (UTC-05:00) Eastern Time (US & Canada)  | 20241103T120000 | 2024-11-03T18:00
          (UTC-05:00) Eastern Time (US & Canada)  | 20240310T023000 | 2024-03-10T08:30
          (UTC-05:00) Eastern Time (US & Canada)  | 20241103T013000 | 2024-11-03T06:30
          """)
  void aZoneThatTheFileDefinesIsUsed(String zone, String time, String expected) {
    ReadCalendar calendar =
        calendar(List.of(ROMANCE, EASTERN), "DTSTART;TZID=\"" + zone + "\":" + time);
    assertEquals(List.of(expected), starts(calendar, YEAR));
    assertEquals(0, calendar.unknownZones());
  }

  /** The user is elsewhere: an event of Paris is not at the same hour. */
  @Test
  void aDefinedZoneDoesNotDependOnThatOfTheUser() {
    String text =
        "BEGIN:VCALENDAR\nBEGIN:VEVENT\nDTSTART;TZID=Romance Standard Time:20240710T120000\n"
            // Defined after its use.
            + "END:VEVENT\n"
            + ROMANCE
            + "END:VCALENDAR\n";
    ReadCalendar calendar =
        ReadCalendar.of(text.getBytes(StandardCharsets.UTF_8), ZoneId.of("Asia/Tokyo"))
            .orElseThrow();
    assertEquals(List.of("2024-07-10T19:00"), starts(calendar, YEAR));
  }

  @Test
  void readsOtherDefinitions() {
    List<String> definitions =
        List.of(
            // Escaped as a text here, and not in the parameter.
            definition("Fixed\\, at half", "STANDARD +0530 +0530 16010101T000000"),
            definition(
                "By dates",
                "STANDARD +0200 +0100 20230901T030000 RDATE:20241001T030000",
                "DAYLIGHT +0100 +0200 20230401T020000 RDATE:20240501T020000,20250501T020000"),
            definition(
                "Until",
                "DAYLIGHT +0000 +0100 20200101T000000 RRULE:FREQ=YEARLY;UNTIL=20240101T000000Z",
                "STANDARD +0100 +0000 20200701T000000 RRULE:FREQ=YEARLY;COUNT=4"),
            // Java knows this one.
            definition("Asia/Tokyo", "STANDARD +0000 +0000 16010101T000000"));
    ReadCalendar calendar =
        calendar(
            definitions,
            "DTSTART;TZID=\"Fixed, at half\":20240101T120000",
            "DTSTART;TZID=Fixed\\, at half:20240102T120000",
            "DTSTART;TZID=By dates:20240430T120000",
            "DTSTART;TZID=By dates:20240502T130000",
            "DTSTART;TZID=By dates:20241002T120000",
            "DTSTART;TZID=Until:20241201T120000",
            "DTSTART;TZID=Asia/Tokyo:20241210T120000");
    assertEquals(
        List.of(
            "2024-01-01T07:30",
            "2024-01-02T07:30",
            "2024-04-30T13:00",
            "2024-05-02T13:00",
            "2024-10-02T13:00",
            "2024-12-01T12:00",
            "2024-12-10T04:00"),
        starts(calendar, YEAR));
    assertEquals(0, calendar.unknownZones());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "STANDARD +0900 +0900 soon",
        "STANDARD +0900 +0900 16010101",
        "STANDARD +0900 +9900 16010101T000000",
        "STANDARD +0900 Tokyo 16010101T000000",
        "STANDARD +0900 +0800 16010101T000000 RRULE:FREQ=YEARLY;BYWEEKNO=20",
        "STANDARD +0900 +0800 16010101T000000 RDATE:soon",
        "STANDARD +0900 +0800 16010101T000000 RRULE:FREQ=YEARLY RRULE:FREQ=MONTHLY",
        "STANDARD +0900 +0800 16010101T000000 RRULE:FREQ=YEARLY EXDATE:20200101T000000",
        "STANDARD +0900 +0800 16010101T000000/DAYLIGHT +0800 +0900 16010101T000000",
        "OTHER +0900 +0900 16010101T000000"
      })
  void aBrokenDefinitionIsAnUnknownZone(String parts) {
    ReadCalendar calendar =
        calendar(List.of(definition("Zqx", parts.split("/"))), "DTSTART;TZID=Zqx:20240710T120000");
    assertEquals(List.of("2024-07-10T12:00"), starts(calendar, YEAR));
    assertEquals(1, calendar.unknownZones());
  }

  /**
   * What Java knows of the two zones is what the definitions say, since their last change of law.
   */
  @Test
  void aDefinitionGivesTheSameTimesAsTheZoneOfJava() {
    Random random = new Random(20241027);
    for (int i = 0; i < 3000; i++) {
      boolean europe = random.nextBoolean();
      LocalDateTime start =
          LocalDateTime.of(2008, 1, 1, 0, 0).plusMinutes(random.nextInt(80 * 365 * 24 * 60));
      if (random.nextBoolean()) {
        // Around a change of clock.
        start =
            start
                .withMonth(random.nextBoolean() ? 3 : europe ? 10 : 11)
                .withDayOfMonth(1 + random.nextInt(30))
                .withHour(random.nextInt(4));
      }
      String event =
          "DTSTART;TZID=%s:%s\r\nDURATION:P%dDT%dH\r\nRRULE:%s"
              .formatted(
                  "%s",
                  start.format(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")),
                  random.nextInt(3),
                  random.nextInt(30),
                  rule(random));
      LocalDate first = start.toLocalDate().plusDays(random.nextInt(2000));
      Days days = new Days(first, first.plusDays(random.nextInt(400)));
      assertEquals(
          calendar(event.formatted(europe ? "Europe/Paris" : "America/New_York")).on(days),
          calendar(
                  List.of(ROMANCE, EASTERN),
                  event.formatted(
                      europe
                          ? "Romance Standard Time"
                          : "\"(UTC-05:00) Eastern Time (US & Canada)\""))
              .on(days),
          () -> event + " " + days);
    }
  }

  @Test
  void anEventWithoutADateIsCounted() {
    ReadCalendar calendar = calendar("SUMMARY:a", "DTSTART:20240231", "DTSTART:20240229");
    assertEquals(1, calendar.events());
    assertEquals(2, calendar.undated());
  }

  @Test
  void anEventOfSeveralDaysIsThereOnEachOfThem() {
    ReadCalendar calendar = calendar("DTSTART:20240228\nDTEND:20240302");
    assertEquals(0, calendar.on(days("2024-02-27", "2024-02-27")).size());
    assertEquals(1, calendar.on(days("2024-02-28", "2024-02-28")).size());
    assertEquals(1, calendar.on(days("2024-03-01", "2024-03-01")).size());
    assertEquals(0, calendar.on(days("2024-03-02", "2024-03-02")).size());
  }

  // --- Repeats -----------------------------------------------------------------

  /** The days are those of the RFC 5545, worked out by hand. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          20240101 | FREQ=DAILY;COUNT=3                            | 01-01 01-02 01-03
          20240101 | FREQ=DAILY;INTERVAL=10;UNTIL=20240121         | 01-01 01-11 01-21
          20240130 | FREQ=DAILY;BYMONTH=1                          | 01-30 01-31
          20240101 | FREQ=DAILY;BYDAY=SA;COUNT=3                   | 01-01 01-06 01-13
          20240102 | FREQ=WEEKLY;COUNT=3                           | 01-02 01-09 01-16
          20240102 | FREQ=WEEKLY;BYDAY=TU,TH;UNTIL=20240111T000000Z | 01-02 01-04 01-09 01-11
          20240102 | FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=MO | 01-02 01-07 01-16 01-21
          20240102 | FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=SU | 01-02 01-14 01-16 01-28
          20240131 | FREQ=MONTHLY;COUNT=4                          | 01-31 03-31 05-31 07-31
          20240102 | FREQ=MONTHLY;BYDAY=1TU;COUNT=3                | 01-02 02-06 03-05
          20240126 | FREQ=MONTHLY;BYDAY=-1FR;COUNT=3               | 01-26 02-23 03-29
          20240131 | FREQ=MONTHLY;BYMONTHDAY=-1;COUNT=3            | 01-31 02-29 03-31
          20240105 | FREQ=MONTHLY;BYMONTHDAY=5,20;COUNT=4          | 01-05 01-20 02-05 02-20
          20240913 | FREQ=MONTHLY;BYDAY=FR;BYMONTHDAY=13;COUNT=2   | 09-13 12-13
          20200229 | FREQ=YEARLY                                   | 02-29
          20200310 | FREQ=YEARLY;INTERVAL=2                        | 03-10
          20210310 | FREQ=YEARLY;INTERVAL=2                        | ''
          20230326 | FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU              | 03-31
          20230515 | FREQ=YEARLY;BYDAY=20MO                        | 05-13
          20230110 | FREQ=YEARLY;BYMONTH=1,3                       | 01-10 03-10
          20230110 | FREQ=YEARLY;BYMONTH=6;BYMONTHDAY=9,10         | 06-09 06-10
          """)
  void followsTheUsualRules(String start, String rule, String expected) {
    ReadCalendar calendar = calendar("DTSTART:" + start + "\nRRULE:" + rule);
    assertEquals(0, calendar.unknownRules());
    assertEquals(
        expected,
        starts(calendar, YEAR).stream()
            .map(day -> day.substring(5, 10))
            .collect(Collectors.joining(" ")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=-1",
        "FREQ=YEARLY;BYWEEKNO=20",
        "FREQ=YEARLY;BYYEARDAY=1",
        "FREQ=HOURLY",
        "FREQ=SECONDLY;INTERVAL=0",
        "FREQ=DAILY;INTERVAL=0",
        "FREQ=DAILY;COUNT=0",
        "FREQ=DAILY;UNTIL=soon",
        "FREQ=WEEKLY;BYDAY=1MO",
        "FREQ=MONTHLY;BYDAY=XX",
        "FREQ=MONTHLY;BYMONTHDAY=32",
        "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30;COUNT=2",
        "FREQ=DAILY;FREQ=WEEKLY",
        "INTERVAL=2",
        "secret",
        "FREQ=DAILY\nRRULE:FREQ=WEEKLY",
        "FREQ=DAILY\nEXRULE:FREQ=WEEKLY"
      })
  void anyOtherRuleIsTheFirstTimeOnlyAndIsCounted(String rule) {
    ReadCalendar calendar = calendar("DTSTART:20240101\nRRULE:" + rule);
    assertEquals(List.of("2024-01-01T00:00"), starts(calendar, YEAR));
    assertEquals(1, calendar.unknownRules());
  }

  /** The meeting stays at nine on the clock of New York, whose clocks change at other dates. */
  @Test
  void aRepeatKeepsTheClockOfItsZone() {
    ReadCalendar calendar =
        calendar(
            """
            DTSTART;TZID=America/New_York:20240306T090000
            DTEND;TZID=America/New_York:20240306T100000
            RRULE:FREQ=WEEKLY;UNTIL=20240403T130000Z
            EXDATE:20240320T130000Z
            """);
    assertEquals(
        List.of("2024-03-06T15:00", "2024-03-13T14:00", "2024-03-27T14:00", "2024-04-03T15:00"),
        starts(calendar, YEAR));
  }

  @Test
  void anHourThatTheClockLeavesOutIsTheNext() {
    ReadCalendar calendar =
        calendar(
            "DTSTART;TZID=Europe/Paris:20240330T023000\nDURATION:PT1H\nRRULE:FREQ=DAILY;COUNT=3");
    assertEquals(
        List.of("2024-03-30T02:30", "2024-03-31T03:30", "2024-04-01T02:30"),
        starts(calendar, YEAR));
  }

  /** On that night, 2:45 to 2:15 is half an hour. */
  @Test
  void anEventDoesNotEndBeforeItStartsWhenTheClocksGoBack() {
    Occurrence one =
        calendar("DTSTART:20241027T004500Z\nDTEND:20241027T011500Z").on(YEAR).getFirst();
    assertEquals(LocalDateTime.parse("2024-10-27T02:45"), one.start());
    assertEquals(one.start(), one.end());
  }

  @Test
  void leavesOutExceptionsAndAddsOtherDates() {
    assertEquals(
        List.of("2024-01-01T09:00", "2024-01-04T09:00", "2024-02-01T10:00", "2024-02-02T11:00"),
        starts(
            calendar(
                """
                DTSTART:20240101T090000
                RRULE:FREQ=DAILY;COUNT=4
                EXDATE:20240102T090000
                EXDATE;VALUE=DATE:20240103,20240301
                RDATE:20240201T100000,20240101T090000
                RDATE;VALUE=PERIOD:20240202T110000/PT3H
                """),
            YEAR));
    assertEquals(
        List.of("2024-01-01T00:00", "2024-01-03T00:00"),
        starts(
            calendar("DTSTART:20240101\nRRULE:FREQ=DAILY;COUNT=3\nEXDATE:20240102T000000Z"), YEAR));
  }

  @Test
  void aChangedTimeTakesThePlaceOfTheOneOfTheRule() {
    ReadCalendar calendar =
        calendar(
            """
            UID:a
            SUMMARY:Old
            DTSTART;TZID=Europe/Paris:20240101T090000
            RRULE:FREQ=DAILY;COUNT=4
            """,
            "UID:a\nSUMMARY:New\nDTSTART:20240110T120000\nRECURRENCE-ID:20240102T080000Z\nSEQUENCE:2",
            "UID:a\nSUMMARY:Older\nDTSTART:20240111\nRECURRENCE-ID:20240102T080000Z\nSEQUENCE:1",
            "UID:a\nSTATUS:CANCELLED\nDTSTART:20240103T090000\n"
                + "RECURRENCE-ID;TZID=Europe/Paris:20240103T090000",
            "UID:b\nSTATUS:cancelled\nDTSTART:20240105");
    assertEquals(
        List.of("2024-01-01T09:00", "2024-01-04T09:00", "2024-01-10T12:00"),
        starts(calendar, YEAR));
    assertEquals(
        List.of("New"),
        calendar.on(days("2024-01-10", "2024-01-11")).stream().map(Occurrence::title).toList());
  }

  @Test
  void aChangeOfAllThatFollowIsCounted() {
    assertEquals(
        1,
        calendar("UID:a\nDTSTART:20240101\nRECURRENCE-ID;RANGE=THISANDFUTURE:20240101")
            .unknownRules());
  }

  // --- Bounds ------------------------------------------------------------------

  @Test
  void tenThousandEventsTakeASmallTime() {
    String[] rules = {
      "FREQ=DAILY", "FREQ=WEEKLY;BYDAY=MO,WE,FR", "FREQ=MONTHLY;BYDAY=2TU;COUNT=900", "FREQ=YEARLY"
    };
    String[] events = new String[10_000];
    for (int i = 0; i < events.length; i++) {
      events[i] =
          "UID:%d%nDTSTART;TZID=Europe/Paris:19700105T090000%nRRULE:%s"
              .formatted(i, rules[i % rules.length]);
    }
    assertTimeoutPreemptively(
        Duration.ofSeconds(30),
        () ->
            assertEquals(
                10_000 / 4 * (31 + 14 + 1 + 1),
                calendar(events).on(days("2024-01-01", "2024-01-31")).size()));
  }

  /** Any rule, any days: what is found touches them, no time is there twice, and it ends. */
  @Test
  void whatIsFoundIsAlwaysWithinTheDaysAndThereOnce() {
    Random random = new Random(20240229);
    String[] zones = {
      "",
      ";TZID=America/New_York",
      ";TZID=Pacific/Apia",
      ";TZID=Nowhere",
      ";TZID=Romance Standard Time"
    };
    List<String> defined = List.of(ROMANCE);
    for (int i = 0; i < 4000; i++) {
      boolean wholeDay = random.nextInt(4) == 0;
      LocalDate start =
          LocalDate.of(1900 + random.nextInt(200), 1, 1).plusDays(random.nextInt(365));
      String time =
          start.toString().replace("-", "")
              + (wholeDay ? "" : "T%02d3000".formatted(random.nextInt(24)));
      String event =
          "DTSTART%s:%s%nDURATION:P%dD%nRRULE:%s%nRDATE%s:%s"
              .formatted(
                  wholeDay ? "" : zones[random.nextInt(zones.length)],
                  time,
                  random.nextInt(40),
                  rule(random),
                  "",
                  time);
      LocalDate first = start.plusDays(random.nextInt(30_000) - 1000);
      Days days = new Days(first, first.plusDays(random.nextInt(400)));
      List<Occurrence> found = calendar(defined, event).on(days);
      assertTrue(
          found.stream().allMatch(one -> days.overlaps(one.days())), () -> event + " " + days);
      assertEquals(
          found.size(),
          new HashSet<>(found.stream().map(Occurrence::start).toList()).size(),
          () -> event + " " + days);
      // Whether days are asked for alone or with others makes no difference.
      Days part = new Days(days.first().plusDays(1 + random.nextInt(10)), days.last().plusDays(20));
      assertEquals(
          found.stream().filter(one -> part.overlaps(one.days())).map(Occurrence::start).toList(),
          calendar(defined, event).on(part).stream()
              .filter(one -> days.overlaps(one.days()))
              .map(Occurrence::start)
              .toList(),
          () -> event + " " + days);
    }
  }

  private static String rule(Random random) {
    StringBuilder rule =
        new StringBuilder("FREQ=")
            .append(List.of("DAILY", "WEEKLY", "MONTHLY", "YEARLY").get(random.nextInt(4)));
    if (random.nextBoolean()) {
      rule.append(";INTERVAL=").append(1 + random.nextInt(40));
    }
    switch (random.nextInt(4)) {
      case 0 -> rule.append(";COUNT=").append(1 + random.nextInt(500));
      case 1 -> rule.append(";UNTIL=").append(1950 + random.nextInt(150)).append("0615T120000Z");
      default -> {}
    }
    if (random.nextInt(3) == 0) {
      rule.append(";BYDAY=")
          .append(List.of("MO", "TU,SA", "1FR", "-1SU,2MO").get(random.nextInt(4)));
    }
    if (random.nextInt(3) == 0) {
      rule.append(";BYMONTHDAY=").append(List.of("1", "31", "-1,15", "30").get(random.nextInt(4)));
    }
    if (random.nextInt(3) == 0) {
      rule.append(";BYMONTH=").append(List.of("2", "1,6,12").get(random.nextInt(2)));
    }
    if (random.nextInt(4) == 0) {
      rule.append(";WKST=SU");
    }
    return rule.toString();
  }
}
