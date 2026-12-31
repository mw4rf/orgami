package orgami.engine.ical;

import static java.time.format.DateTimeFormatter.BASIC_ISO_DATE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.Files;
import orgami.engine.ical.CalendarExport.Calendar;
import orgami.engine.index.FileOutline;
import orgami.engine.oracle.AgendaDump;
import orgami.engine.preferences.IcalPreferences;
import orgami.orgcore.diary.DateOrder;
import orgami.orgcore.diary.DiaryExpression;
import orgami.orgcore.diary.DiaryRule;

/** The dates of the diary in the export: their days are those of the agenda of Emacs. */
class DiaryExportTest {
  private static final Path ROOT = Path.of("/work").toAbsolutePath();
  private static final String ALL = "[ical]\nenabled = true\ninclude = \"date:any\"\n";
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 14);

  // --- The days ------------------------------------------------------------------

  /** Those of every form that a rule can say, with others that look alike. */
  private static final List<String> EXPRESSIONS =
      List.of(
          "org-anniversary 1990 5 4",
          "org-anniversary 2000 2 29",
          "org-anniversary 2000 2 28",
          "org-anniversary nil 3 12",
          "org-anniversary 2030 1 31",
          "org-anniversary 2024 2 14",
          "org-anniversary 0 8 8",
          "diary-anniversary 5 4 1990",
          "diary-anniversary 12 31",
          "diary-anniversary 2 29 1996",
          "diary-float t 4 2",
          "diary-float t 0 -4",
          "diary-float t 6 -1",
          "diary-float t 6 5",
          "diary-float 11 4 4",
          "diary-float '(3 6 9 12) 3 3",
          "diary-float '(12 2 13 2) 1 1",
          "diary-float nil 3 3",
          "diary-float 13 3 3",
          "diary-float t 1 1 30",
          "diary-float t 1 -1 3",
          "diary-float t 1 0",
          "diary-float t 7 1",
          "diary-block 1 5 2024 3 9 2024",
          "diary-block 3 5 2024 3 5 2024",
          "diary-block 3 9 2024 3 5 2024",
          "diary-block 12 30 2019 1 2 2020",
          "diary-cyclic 1 3 3 2024",
          "diary-cyclic 10 1 31 2024",
          "diary-cyclic 1000 1 31 1970",
          "diary-date 2 14 t",
          "diary-date t 31 t",
          "diary-date '(1 2 4) '(29 30 31) t",
          "diary-date t t t",
          "diary-date 6 t t",
          "diary-date 2 30 t",
          "diary-date '(1 13) '(0 5 40) t",
          "diary-date 2 14 2024",
          "diary-date t '(1 15) 2025",
          "diary-date 7 t 2025",
          "diary-date 7 t 2020",
          "diary-date t 1 '(2024 2026)",
          "org-class 2024 1 1 2024 12 31 3",
          "org-class 2024 1 1 2024 12 31 0 7 8",
          "org-class 2024 1 1 2024 1 2 5");

  @ParameterizedTest
  @EnumSource(DateOrder.class)
  void anEventHasTheDaysOfItsExpression(DateOrder order) {
    int rules = 0;
    for (String expression : EXPRESSIONS) {
      for (String time : List.of("", " 10:00", " 22:00-23:30", " 25:30")) {
        String stamp = "<%%(" + expression + ")" + time + ">";
        Calendar calendar = export(style(order), "* a\n" + stamp + "\n");
        List<IcalendarRules.Component> events = events(calendar);
        // A date without its day, in some orders, is none.
        Optional<DiaryRule> rule =
            DiaryExpression.parseAt(stamp, 3, stamp.length())
                .orElseThrow()
                .expression()
                .rule(order, "");
        boolean asRule = events.stream().anyMatch(event -> !event.all("RRULE").isEmpty());
        rules += asRule ? 1 : 0;
        LocalDate first = events.isEmpty() || !asRule ? TODAY : date(events.getFirst(), time);
        LocalDate last =
            asRule ? TODAY.plusYears(30) : TODAY.plusDays(IcalPreferences.DEFAULTS.horizonDays());

        List<LocalDate> expected = new ArrayList<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
          if (rule.isPresent() && !rule.get().on(day).isEmpty()) {
            expected.add(day);
          }
        }
        List<LocalDate> found = new ArrayList<>();
        for (IcalendarRules.Component event : events) {
          for (LocalDate day : days(event, last.plusDays(1))) {
            LocalDate shown = time.contains("25:") ? day.minusDays(1) : day;
            // A date that is over is a single event of its own.
            if (!shown.isBefore(first) && !shown.isAfter(last)) {
              found.add(shown);
            }
          }
        }
        assertEquals(expected, found.stream().sorted().toList(), stamp + " " + order);
        assertEquals(rule.isPresent() ? 0 : 1, calendar.unevaluated());
      }
    }
    assertTrue(rules > 40, "rules: " + rules);
  }

  /** Over the days that are exported, as rules or one by one. */
  @ParameterizedTest
  @MethodSource("orgami.engine.oracle.AgendaDump#all")
  void theDaysAreThoseOfTheAgendaOfEmacs(AgendaDump dump) {
    if (!dump.reading().source().equals("diary-forms.org")) {
      return;
    }
    String text = dump.file().document().source().text();
    String[] lines = text.split("\n");
    LocalDate end = dump.first().plusDays(dump.length() - 1);
    int compared = 0;
    for (int i = 0; i < lines.length; i++) {
      if (!lines[i].startsWith("* ")) {
        continue;
      }
      int entry = i + 1;
      List<LocalDate> agenda = new ArrayList<>();
      LocalDate day = null;
      for (String line : dump.days()) {
        if (line.startsWith("day: ")) {
          day = LocalDate.parse(line.substring(5));
        } else if (line.matches(
            "item: (sexp|timestamp|scheduled|deadline) entry=" + entry + " .*")) {
          agenda.add(day);
        }
      }
      String expression = lines[i + 1];
      List<IcalendarRules.Component> events =
          events(
              export(
                  dump.preferences().agenda().diaryDateStyle().order(),
                  dump.today(),
                  lines[i] + "\n" + expression + "\n"));
      boolean asRule = events.stream().anyMatch(event -> !event.all("RRULE").isEmpty());
      LocalDate first = asRule ? later(date(events.getFirst(), ""), dump.first()) : dump.today();
      LocalDate last = asRule ? end : dump.today().plusDays(IcalPreferences.DEFAULTS.horizonDays());
      List<LocalDate> found =
          events.stream()
              .flatMap(event -> days(event, last).stream())
              .filter(date -> !date.isBefore(first) && !date.isAfter(last))
              .sorted()
              .toList();
      List<LocalDate> expected =
          agenda.stream().filter(date -> !date.isBefore(first) && !date.isAfter(last)).toList();
      assertEquals(expected, found, expression);
      compared += expected.size();
    }
    assertTrue(compared > 400, "days: " + compared);
  }

  // --- The export of Org -------------------------------------------------------------

  /** Where the rule of Org has other days than its own agenda, which orgami follows. */
  private static final List<String> OTHER_DAYS_IN_ORG =
      List.of(
          // No month at all: Org writes every month.
          "%%(diary-float '() 3 3) No month",
          "%%(diary-float nil 3 3) No month",
          // A day of the month to count from: Org writes the week of that day.
          "%%(diary-float t 1 1 30) First Monday from the 30th",
          "%%(diary-float t 1 -1 3) Last Monday up to the 3rd",
          "%%(diary-float t 1 1 32) No such day",
          "%%(diary-float t 3 1 31) The 31st",
          // The agenda goes on into the next month.
          "%%(diary-float t 6 5) Fifth Saturday",
          "%%(diary-float t 6 7) Seventh Saturday",
          "%%(diary-float 2 6 -7) Seventh last Saturday",
          // The first day of a period that ends before it starts.
          "%%(diary-block 5 4 2024 5 3 2024) Turned round",
          "%%(diary-block 13 5 2024 14 2 2024) Month that overflows, A");

  /**
   * The days that ox-icalendar gives are those of this export, over the time in which it lists
   * them. Org says nothing for the expressions on which it fails.
   */
  @Test
  void theDaysAreThoseOfTheExportOfOrg() throws Exception {
    Path cases = Path.of(System.getProperty("orgami.agenda.directory"));
    LocalDate last = TODAY.plusDays(IcalPreferences.DEFAULTS.horizonDays());
    List<String> others = new ArrayList<>();
    int same = 0;
    for (DateOrder order : DateOrder.values()) {
      String name =
          switch (order) {
            case MONTH_DAY_YEAR -> "";
            case DAY_MONTH_YEAR -> ".european";
            case YEAR_MONTH_DAY -> ".iso";
          };
      String dump =
          java.nio.file.Files.readString(cases.resolve("diary-forms.org" + name + ".ical"));
      for (String block : dump.split("\nexpression: ")) {
        // Without event, or with one whose only day is left out again, Org has found nothing.
        if (!block.contains("\nical: DTSTART") || block.contains("\nical: EXDATE")) {
          continue;
        }
        String expression = block.substring(0, block.indexOf('\n'));
        List<LocalDate> org = new ArrayList<>();
        LocalDate start = LocalDate.parse(property(block, "DTSTART").getFirst(), BASIC_ISO_DATE);
        org.add(start);
        property(block, "RDATE").forEach(day -> org.add(LocalDate.parse(day, BASIC_ISO_DATE)));
        for (String rule : property(block, "RRULE")) {
          Optional<LocalDate> until =
              rule.contains("UNTIL=")
                  ? Optional.of(LocalDate.parse(rule.replaceAll(".*UNTIL=", ""), BASIC_ISO_DATE))
                  : Optional.empty();
          RepeatRule.of(rule).orElseThrow().between(start, start, last).stream()
              .filter(day -> until.filter(day::isAfter).isEmpty())
              .forEach(org::add);
        }
        List<LocalDate> found =
            events(export(style(order), "* a\n" + expression + "\n")).stream()
                .flatMap(event -> days(event, last).stream())
                .toList();
        if (inPeriod(org, last).equals(inPeriod(found, last))) {
          same++;
        } else {
          others.add(expression);
        }
      }
    }
    assertEquals(
        OTHER_DAYS_IN_ORG.stream().sorted().toList(), others.stream().distinct().sorted().toList());
    assertTrue(same > 80, "same: " + same);
  }

  private static List<LocalDate> inPeriod(List<LocalDate> days, LocalDate last) {
    return days.stream()
        .filter(day -> !day.isBefore(TODAY) && !day.isAfter(last))
        .distinct()
        .sorted()
        .toList();
  }

  /** Returns the values of a property in a block of a dump. */
  private static List<String> property(String block, String name) {
    return block
        .lines()
        .filter(line -> line.matches("ical: " + name + "[;:].*"))
        .flatMap(line ->
            Arrays.stream(
                name.equals("RRULE")
                    ? new String[] {line.substring(line.indexOf(':', 6) + 1)}
                    : line.substring(line.indexOf(':', 6) + 1).split(",")))
        .toList();
  }

  private static LocalDate later(LocalDate a, LocalDate b) {
    return a.isAfter(b) ? a : b;
  }

  private static LocalDate date(IcalendarRules.Component event, String time) {
    LocalDate day = IcalendarRules.time(event.all("DTSTART").getFirst()).toLocalDate();
    return time.contains("25:") ? day.minusDays(1) : day;
  }

  /** Returns the days of an event; its rule is read by the code that shows other calendars. */
  private static List<LocalDate> days(IcalendarRules.Component event, LocalDate last) {
    LocalDate start = date(event, "");
    List<LocalDate> days = new ArrayList<>(List.of(start));
    if (!event.all("RRULE").isEmpty()) {
      String written = event.value("RRULE");
      Optional<LocalDate> until =
          written.contains("UNTIL=")
              ? Optional.of(
                  LocalDate.parse(written.replaceAll(".*UNTIL=(....)(..)(..).*", "$1-$2-$3")))
              : Optional.empty();
      assertEquals(
          event.value("DTSTART").length(),
          written.contains("UNTIL=")
              ? written.replaceAll(".*UNTIL=", "").length()
              : event.value("DTSTART").length());
      RepeatRule rule = RepeatRule.of(written).orElseThrow();
      days.addAll(rule.between(start, start, until.filter(end -> end.isBefore(last)).orElse(last)));
    }
    return days;
  }

  // --- What an event says ----------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "<%%(diary-float t 4 2) 10:00-11:30> | TS1 20230112T100000 20230112T113000 a"
            + " FREQ=MONTHLY;BYDAY=2TH",
        "%%(diary-float 11 4 -1) 9:00 Dinner; and /more/ | DS1 20231130T090000 20231130T100000"
            + " Dinner; and more FREQ=MONTHLY;BYDAY=-1TH;BYMONTH=11",
        "%%(diary-anniversary 5 4 1990) Birthday | DS1 19910504 19910505 Birthday FREQ=YEARLY",
        "%%(diary-anniversary 5 4 1990) | DS1 19910504 19910505 a FREQ=YEARLY",
        "DEADLINE: <%%(diary-block 3 1 2024 3 5 2024) 8:00> | DL 20240301T080000 none a"
            + " FREQ=DAILY;UNTIL=20240305T080000",
        "SCHEDULED: <%%(diary-block 3 1 2024 3 1 2024)> | SC 20240301 20240302 a none",
        "%%(diary-cyclic 14 1 31 2024) Bins | DS1 20240131 20240201 Bins FREQ=DAILY;INTERVAL=14",
        // The number of years is not the same each time.
        "%%(diary-anniversary 5 4 1990) %d%s birthday | DS1.20240504 20240504 20240505"
            + " 34th birthday none",
        "%%(org-anniversary 1990 2 20) %d%s birthday | DS1.20240220 20240220 20240221"
            + " 34th birthday none",
        "[%%(diary-float t 4 2)] | ''",
      })
  void anEventHasTheTimeAndTheTextOfTheAgenda(String date, String expected) {
    Calendar calendar = export("", "* a\n" + date + "\n");
    IcalendarRules.check(calendar.text());

    assertEquals(
        expected,
        String.join(
            ", ",
            events(calendar).stream()
                .map(event ->
                    event.value("UID").replaceAll("-place-.*", "")
                        + " "
                        + event.value("DTSTART")
                        + " "
                        + (event.all("DTEND").isEmpty() ? "none" : event.value("DTEND"))
                        + " "
                        + IcalendarRules.unescape(event.value("SUMMARY"))
                        + " "
                        + (event.all("RRULE").isEmpty() ? "none" : event.value("RRULE")))
                .toList()));
  }

  @Test
  void eachDateHasItsIdentifier() {
    Calendar calendar =
        export(
            "",
            "* a <2024-03-01 Fri>\n<%%(diary-float t 4 2)> <%%(my-days)>\n"
                + "%%(diary-float t 4 2) x\n%%(my-days) y\n"
                + "%%(diary-date 3 1 2024) z\n");

    IcalendarRules.check(calendar.text());
    assertEquals(
        List.of("TS1", "TS2", "DS1", "DS3"),
        events(calendar).stream()
            .map(event -> event.value("UID").replaceAll("-place-.*", ""))
            .toList());
    assertEquals(2, calendar.unevaluated());
  }

  // --- Holidays ----------------------------------------------------------------------

  @Test
  void holidaysAreExportedOnlyIfAsked() {
    String holidays =
        "[[agenda.holiday]]\nname = \"Leap; day\"\ndate = \"02-29\"\n"
            + "[[agenda.holiday]]\nname = \"Today\"\ndate = \"02-14\"\n"
            + "[[agenda.holiday]]\nname = \"Easter\"\neaster = 0\n";

    assertEquals(0, export(holidays, "* a\n").events());
    Calendar calendar = export("include_holidays = true\n" + holidays, "* a\n");
    IcalendarRules.check(calendar.text());
    assertEquals(4, calendar.events());
    TreeMap<String, String> found = new TreeMap<>();
    events(calendar)
        .forEach(event ->
            found.put(event.value("DTSTART"), IcalendarRules.unescape(event.value("SUMMARY"))));
    assertEquals(
        "{20240214=Today, 20240229=Leap; day, 20240331=Easter, 20250214=Today}", found.toString());
    assertTrue(
        events(calendar).getFirst().value("UID").matches("HD\\.20240214-[0-9a-f]{32}@orgami"));
  }

  // --- Helpers -------------------------------------------------------------------------

  private static List<IcalendarRules.Component> events(Calendar calendar) {
    return IcalendarRules.events(calendar.text());
  }

  private static String style(DateOrder order) {
    return "[agenda]\ndiary_date_style = \""
        + switch (order) {
          case MONTH_DAY_YEAR -> "american";
          case DAY_MONTH_YEAR -> "european";
          case YEAR_MONTH_DAY -> "iso";
        }
        + "\"\n";
  }

  private static Calendar export(DateOrder order, LocalDate today, String text) {
    assertEquals(TODAY, today);
    return export(style(order), text);
  }

  /**
   * @param preferences what follows those of the export
   */
  private static Calendar export(String preferences, String text) {
    Clock clock = Clock.fixed(TODAY.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    FileOutline file = FileOutline.of(Files.file(ROOT.resolve("a.org").toString(), "", text));
    return assertInstanceOf(
        Calendar.class,
        CalendarExport.of(
            List.of(file), List.of(ROOT), Files.preferences(ALL + preferences), clock));
  }
}
