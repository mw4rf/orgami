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
    String[] zones = {"", ";TZID=America/New_York", ";TZID=Pacific/Apia", ";TZID=Nowhere"};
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
      List<Occurrence> found = calendar(event).on(days);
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
          calendar(event).on(part).stream()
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
