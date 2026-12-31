package orgami.engine.ical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.ical.CalendarExport.Calendar;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.query.QueryError;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.WorkspaceAgenda;

class CalendarExportTest {
  private static final Path ROOT = Path.of("/work").toAbsolutePath();
  private static final String ALL = "[ical]\nenabled = true\ninclude = \"date:any\"\n";

  /** Still the second of December in UTC, but not in Paris. */
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-12-02T23:30:00Z"), ZoneId.of("Europe/Paris"));

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

  // --- Whole calendars ---------------------------------------------------------

  /** The expected files have LF, which Git leaves alone; the rules check the CR LF. */
  @ParameterizedTest
  @ValueSource(strings = {"dates", "repeaters", "texts"})
  void theCalendarIsTheExpectedOne(String name) {
    Calendar calendar = export(ALL, resource(name + ".txt"));

    IcalendarRules.check(calendar.text());
    assertEquals(resource(name + ".ics"), calendar.text().replace("\r\n", "\n"));
    assertEquals(IcalendarRules.events(calendar.text()).size(), calendar.events());
  }

  /** Without repeater in the file, there is an event for each line of the agenda of all times. */
  @Test
  void theDemonstrationFileHasTheDatesOfItsAgenda() {
    for (boolean everything : List.of(false, true)) {
      Preferences demo = Files.preferences(Files.resource("/demo/preferences.toml"));
      AgendaPreferences agenda = everything ? AgendaPreferences.DEFAULTS : demo.agenda();
      List<FileOutline> files = List.of(FileOutline.of(Files.demo()));

      Calendar calendar =
          assertInstanceOf(
              Calendar.class,
              CalendarExport.of(files, List.of(ROOT), withExport(demo, agenda), CLOCK));

      TreeMap<LocalDate, Integer> expected = new TreeMap<>();
      LocalDate last = LocalDate.of(2040, 1, 1);
      for (AgendaItem item :
          WorkspaceAgenda.of(files, agenda).items(files, LocalDate.EPOCH, last, last)) {
        boolean counts =
            switch (item.kind()) {
              case SCHEDULED, DEADLINE, TIMESTAMP -> true;
              case RANGE -> item.part().map(part -> part.day() == 1).orElse(true);
              default -> false;
            };
        if (counts) {
          expected.merge(item.day().orElseThrow(), 1, Integer::sum);
        }
      }
      TreeMap<LocalDate, Integer> found = new TreeMap<>();
      for (IcalendarRules.Component event : IcalendarRules.events(calendar.text())) {
        LocalDate day = IcalendarRules.time(event.all("DTSTART").getFirst()).toLocalDate();
        found.merge(day, 1, Integer::sum);
      }
      assertEquals(expected, found);
      assertTrue(calendar.events() > (everything ? 100 : 10));
    }
  }

  private static Preferences withExport(Preferences p, AgendaPreferences agenda) {
    return new Preferences(
        p.workspace(),
        p.todo(),
        p.checkboxes(),
        p.tags(),
        p.priorities(),
        p.log(),
        p.clock(),
        p.format(),
        p.durations(),
        p.ids(),
        p.startup(),
        p.dates(),
        p.properties(),
        agenda,
        p.views(),
        p.lists(),
        p.search(),
        p.commandPalette(),
        p.edit(),
        p.projects(),
        p.capture(),
        p.refile(),
        p.archive(),
        p.attach(),
        p.notes(),
        p.links(),
        p.reminders(),
        p.notifications(),
        p.menuBar(),
        p.git(),
        p.history(),
        Files.preferences(ALL).ical(),
        p.report(),
        p.calendar(),
        p.safety(),
        p.emacs(),
        p.ui(),
        p.editor(),
        p.diagnostics(),
        p.shortcuts());
  }

  @Test
  void aCalendarWithoutEventIsValidToo() {
    Calendar calendar = export(ALL, "* Nothing\n");

    IcalendarRules.check(calendar.text());
    assertEquals(0, calendar.events());
  }

  @Test
  void theDescriptionHasNoContent() {
    assertEquals(
        "Calendar[events=1, unevaluated=1]",
        export(ALL, "* secret <2026-12-02 Wed>\n<%%(my-days)>\n").toString());
  }

  // --- Preferences -------------------------------------------------------------

  @Test
  void theQueryAndTheSwitchDecide() {
    String text = "* a <2026-12-02 Wed> :x:\n* b <2026-12-02 Wed>\n";

    assertEquals(
        List.of("a"), summaries(export("[ical]\nenabled = true\ninclude = \"tag:x\"\n", text)));
    assertInstanceOf(
        CalendarExport.Disabled.class,
        CalendarExport.of(List.of(), List.of(), Files.preferences(""), CLOCK));
    assertEquals(
        new CalendarExport.InvalidQuery(new QueryError(QueryError.Kind.UNCLOSED_PARENTHESIS, 0, 1)),
        CalendarExport.of(
            List.of(),
            List.of(),
            Files.preferences("[ical]\nenabled = true\ninclude = \"(done\"\n"),
            CLOCK));
  }

  /** The zone of the clock, not UTC, tells the day. */
  @Test
  void todayIsTheDayOfTheClock() {
    assertEquals(
        List.of("b"),
        summaries(
            export(
                "[ical]\nenabled = true\ninclude = \"date:today\"\n",
                "* a <2026-12-02 Wed>\n* b <2026-12-03 Thu>\n")));
  }

  @Test
  void datesThatTheAgendaSkipsAreSkipped() {
    String text =
        "* DONE a\nSCHEDULED: <2026-12-02 Wed> DEADLINE: <2026-12-03 Thu>\n<2026-12-04 Fri>\n";
    assertEquals(List.of("SC", "DL", "TS1"), kinds(export(ALL, text)));
    for (String[] skip :
        new String[][] {{"scheduled", "SC"}, {"deadline", "DL"}, {"timestamp", "TS1"}}) {
      List<String> kinds =
          kinds(export(ALL + "[agenda]\nskip_" + skip[0] + "_if_done = true\n", text));
      assertEquals(2, kinds.size());
      assertFalse(kinds.contains(skip[1]));
    }
  }

  @Test
  void aTimeWithoutEndHasTheLengthOfTheViews() {
    String text = "* a <2026-12-02 Wed 23:50>\nDEADLINE: <2026-12-02 Wed 9:00>\n";
    List<IcalendarRules.Component> events =
        IcalendarRules.events(
            export(
                    ALL + "[agenda]\ndefault_event_minutes = 15\n",
                    "* b\nDEADLINE: " + "<2026-12-02 Wed 9:00>\n" + text)
                .text());

    assertEquals(List.of(), events.getFirst().all("DTEND"));
    assertEquals("20261203T000500", events.get(2).value("DTEND"));
  }

  // --- Repeaters ---------------------------------------------------------------

  /**
   * The rule, read as the RFC says, or the events written out have the days of the agenda, which
   * the oracle proves.
   */
  @ParameterizedTest
  @CsvSource({
    "2026-11-30 Mon, false", "2026-01-31 Sat, false", "2024-02-29 Thu, false",
    "2025-12-28 Sun, false", "2025-02-30 Sun, false", "2026-10-12 Mon 21:15, false",
    "2027-01-31 Sun, false", "2026-11-30 Mon, true", "2026-01-31 Sat 7:00, true",
    "2024-02-29 Thu, true"
  })
  void repeatsAreOnTheDaysOfTheAgenda(String date, boolean planned) {
    for (String kind : List.of("+", "++", ".+")) {
      for (String step :
          List.of(
              "1h",
              "5h",
              "24h",
              "25h",
              "36h",
              "48h",
              "100h",
              "1d",
              "3d",
              "1w",
              "2w",
              "1m",
              "5m",
              "12m",
              "1y",
              "2y",
              "999999999y",
              "999999999w")) {
        String stamp = "<" + date + " " + kind + step + ">";
        List<FileOutline> files =
            List.of(outline("a.org", "* TODO a\n" + (planned ? "SCHEDULED: " : "") + stamp + "\n"));
        LocalDate first = planned ? TODAY.plusDays(1) : TODAY.minusDays(366);
        LocalDate last = TODAY.plusDays(366);

        TreeSet<LocalDate> expected = new TreeSet<>();
        for (AgendaItem item :
            WorkspaceAgenda.of(files, AgendaPreferences.DEFAULTS)
                .items(files, first, last, TODAY)) {
          if (item.kind() != AgendaItem.Kind.SCHEDULED_REMINDER) {
            expected.add(item.day().orElseThrow());
          }
        }

        assertEquals(expected, days(export(ALL, files), first, last), stamp);
      }
    }
  }

  /** Reads rules without the code of the export: a day that a month lacks is skipped. */
  private static TreeSet<LocalDate> days(Calendar calendar, LocalDate first, LocalDate last) {
    TreeSet<LocalDate> days = new TreeSet<>();
    for (IcalendarRules.Component event : IcalendarRules.events(calendar.text())) {
      LocalDate start = IcalendarRules.time(event.all("DTSTART").getFirst()).toLocalDate();
      days.add(start);
      if (event.all("RRULE").isEmpty()) {
        continue;
      }
      String[] rule = event.value("RRULE").split("[=;]");
      long interval = rule.length > 2 ? Long.parseLong(rule[3]) : 1;
      for (long i = interval; i < 4000; i += interval) {
        LocalDate day =
            switch (rule[1]) {
              case "DAILY" -> start.plusDays(i);
              case "WEEKLY" -> start.plusWeeks(i);
              case "MONTHLY" -> start.plusMonths(i);
              default -> start.plusYears(i);
            };
        boolean sameDay = day.getDayOfMonth() == start.getDayOfMonth();
        if (sameDay || rule[1].equals("DAILY") || rule[1].equals("WEEKLY")) {
          days.add(day);
        }
      }
    }
    days.removeIf(day -> day.isBefore(first) || day.isAfter(last));
    return days;
  }

  /** A plain sign is a rule where it can be; the other kinds never are. */
  @ParameterizedTest
  @CsvSource({
    "2026-12-28 Mon, +1m, FREQ=MONTHLY",
    "2026-12-29 Tue, +1m, ",
    "2026-12-31 Thu, +24m, FREQ=MONTHLY;INTERVAL=24",
    "2024-02-29 Thu, +1y, ",
    "2024-02-29 Thu, +12m, ",
    "2026-12-31 Thu, +1y, FREQ=YEARLY",
    "2026-12-28 Mon 25:00, +1m, ",
    "2026-12-28 Mon 25:00, +1w, FREQ=WEEKLY",
    "2026-12-28 Mon, +1h, FREQ=DAILY",
    "2026-12-28 Mon, +48h, FREQ=DAILY;INTERVAL=2",
    "2026-12-28 Mon, +25h, ",
    "2026-02-30 Mon, +1w, ",
    "2026-12-28 Mon, ++1w, ",
    "2026-12-28 Mon, .+1w, ",
  })
  void aRepeaterIsARuleOnlyWhenItIsExact(String date, String repeater, String rule) {
    List<IcalendarRules.Component> events =
        IcalendarRules.events(
            export(ALL, "* a\nSCHEDULED: <" + date + " " + repeater + ">\n").text());

    if (rule == null) {
      assertTrue(events.stream().allMatch(event -> event.all("RRULE").isEmpty()));
      assertTrue(events.size() > 1);
    } else {
      assertEquals(1, events.size());
      assertEquals(rule, events.getFirst().value("RRULE"));
    }
  }

  // --- Identifiers -------------------------------------------------------------

  private static final String TARGET = "* Part\n** Task <2026-12-02 Wed>\n";

  @Test
  void theIdentifierOfAnEntryWithoutIdIgnoresOtherText() {
    String uid = uid(TARGET);

    assertTrue(uid.matches("TS1-place-[0-9a-f]{32}@orgami"));
    for (String same :
        List.of(
            "* New <2026-12-01 Tue>\nbody\n" + TARGET + "* Other\n",
            "* Part\n** Before\n** Task <2026-12-02 Wed>\n",
            "* TODO [#A] Part [1/2] :x:\n** DONE [#B] *Task* <2027-01-09 Sat 9:00> :y:\nbody\n",
            "* Part\n** Task <2026-12-02 Wed>\n** Task\n")) {
      assertEquals(uid, uid(same));
    }
    for (String other :
        List.of(
            "* Part\n** Task renamed <2026-12-02 Wed>\n",
            "* Renamed\n** Task <2026-12-02 Wed>\n",
            "* Task <2026-12-02 Wed>\n",
            "* Part\n** Task\n** Task <2026-12-02 Wed>\n")) {
      assertNotEquals(uid, uid(other));
    }
  }

  /** The folder of the workspace may be anywhere; the place of the file in it counts. */
  @Test
  void theIdentifierDependsOnThePathInTheWorkspace() {
    assertEquals(uid("/work", "/work/a.org"), uid("/other/place", "/other/place/a.org"));
    assertNotEquals(uid("/work", "/work/a.org"), uid("/work", "/work/sub/a.org"));
  }

  private static String uid(String root, String file) {
    Calendar calendar =
        (Calendar)
            CalendarExport.of(
                List.of(FileOutline.of(Files.file(file, ALL, TARGET))),
                List.of(Path.of(root)),
                Files.preferences(ALL),
                CLOCK);
    return IcalendarRules.events(calendar.text()).getFirst().value("UID");
  }

  @Test
  void anEntryWithAnIdKeepsItWhateverChanges() {
    String drawer = ":PROPERTIES:\n:ID: x\n:END:\n";
    String uid = uid("* Task <2026-12-02 Wed>\n" + drawer);

    assertEquals("TS1-x@orgami", uid);
    assertEquals(uid, uid("* Before\n* Part\n** Renamed <2027-01-01 Fri +1w>\n" + drawer));
  }

  @Test
  void anIdUsedTwiceNamesNoEntry() {
    String entry = "* a <2026-12-02 Wed>\n:PROPERTIES:\n:ID: x\n:END:\n";

    Calendar calendar = export(ALL, entry + entry.replace("* a", "* b"));

    for (IcalendarRules.Component event : IcalendarRules.events(calendar.text())) {
      assertTrue(event.value("UID").startsWith("TS1-place-"));
    }
  }

  @Test
  void entriesWithTheSamePlaceDiffer() {
    IcalendarRules.check(export(ALL, "* a <2026-12-02 Wed>\n* a <2026-12-02 Wed>\n").text());
  }

  // --- What the preferences choose -----------------------------------------------

  private static final String EVERY_DATE =
      """
      #+CATEGORY: garden
      * Beds :bed:sun:
      ** TODO Dig :spade:sun:
      SCHEDULED: <2026-12-04 Fri> DEADLINE: <2026-12-05 Sat>
      One <2026-12-06 Sun>, another <2026-12-07 Mon>.
      %%(diary-date 12 8 2026) Frost
      """;

  /** What is left out changes nothing in the identifiers of the others. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "'scheduled', 'deadline', 'timestamp', 'diary' | SC DL TS1 TS2 DS1",
        "'scheduled' | SC",
        "'deadline' | DL",
        "'timestamp' | TS1 TS2",
        "'diary' | DS1",
        "'diary', 'deadline' | DL DS1",
        "'' | ''",
      },
      quoteCharacter = '`')
  void onlyTheKindsOfDatesThatAreWantedAreExported(String wanted, String expected) {
    String words = wanted.equals("''") ? "" : wanted;
    String kinds = expected.equals("''") ? "" : expected;

    Calendar calendar = export(ALL + "dates = [" + words + "]\n", EVERY_DATE);

    IcalendarRules.check(calendar.text());
    assertEquals(kinds, String.join(" ", kinds(calendar)));
  }

  @Test
  void aKindThatIsLeftOutIsNotCountedAsUnread() {
    String text = "* a\n%%(secret 4)\n";

    assertEquals(1, export(ALL, text).unevaluated());
    assertEquals(0, export(ALL + "dates = ['timestamp']\n", text).unevaluated());
  }

  /** As ox-icalendar with {@code org-icalendar-scheduled-summary-prefix} and the other one. */
  @Test
  void aPrefixIsForThePlannedDatesOnly() {
    Calendar calendar =
        export(
            ALL + "scheduled_prefix = 'To do: '\ndeadline_prefix = 'Due; '\n",
            EVERY_DATE.replace("%%(diary-date 12 8 2026) Frost\n", ""));

    IcalendarRules.check(calendar.text());
    assertEquals(List.of("To do: Dig", "Due\\; Dig", "Dig", "Dig"), summaries(calendar));
  }

  /** The expected texts are what ox-icalendar of Org 9.8.7 writes for these entries. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "'tags' | bed,spade,sun",
        "'own-tags' | spade,sun",
        "'category', 'own-tags' | garden,spade,sun",
        "'keyword', 'category', 'tags' | TODO,garden,bed,spade,sun",
        "'tags', 'own-tags' | bed,spade,sun",
      })
  void theCategoriesAreThoseThatAreWantedInTheirOrder(String wanted, String expected) {
    Calendar calendar = export(ALL + "categories = [" + wanted + "]\n", EVERY_DATE);

    IcalendarRules.check(calendar.text());
    assertTrue(calendar.text().contains("\r\nCATEGORIES:" + expected + "\r\n"), calendar.text());
  }

  @Test
  void anEventMayHaveNoCategory() {
    assertFalse(export(ALL + "categories = []\n", EVERY_DATE).text().contains("CATEGORIES"));
  }

  /**
   * A repeat that a calendar has no rule for, here for its text, is written out as far as the
   * preferences say.
   */
  @Test
  void theHorizonIsThatOfThePreferences() {
    String text = "* TODO a\nSCHEDULED: <2026-12-03 Thu>\n%%(diary-cyclic 1 12 1 2026) Day %d\n";
    String only = "dates = ['diary']\n";

    assertEquals(367, export(ALL + only, text).events());
    assertEquals(11, export(ALL + only + "horizon_days = 10\n", text).events());
    assertEquals(
        2,
        export(
                ALL
                    + "include_holidays = true\nhorizon_days = 31\n"
                    + "[[agenda.holiday]]\nname = 'Near'\ndate = '12-25'\n"
                    + "[[agenda.holiday]]\nname = 'Next'\ndate = '01-01'\n"
                    + "[[agenda.holiday]]\nname = 'Far'\ndate = '02-01'\n",
                "* a\n")
            .events());
  }

  /**
   * As ox-icalendar of Org 9.8.7 with {@code org-icalendar-alarm-time}: an alarm for what has a
   * time, the deadline as well, none for a whole day, and the title in it. Org writes the time
   * before the start as {@code -P0DT0H90M0S}.
   */
  @Test
  void anEventWithATimeHasTheAlarmThatIsWanted() {
    String text =
        "* TODO Dig, plant\nSCHEDULED: <2026-12-04 Fri 09:00-10:00> DEADLINE: <2026-12-05 Sat 18:00>\n"
            + "<2026-12-06 Sun>\n";
    String only = "deadline_prefix = 'Due: '\n";
    Calendar calendar = export(ALL + only + "alarm_minutes = 90\n", text);

    IcalendarRules.check(calendar.text());
    assertTrue(
        calendar
            .text()
            .contains(
                "BEGIN:VALARM\r\nACTION:DISPLAY\r\nDESCRIPTION:Due: Dig\\, plant\r\n"
                    + "TRIGGER:-PT90M\r\nEND:VALARM\r\nEND:VEVENT\r\n"),
        calendar.text());
    assertEquals(
        List.of(1, 1, 0),
        IcalendarRules.events(calendar.text()).stream()
            .map(event -> event.components().size())
            .toList());
    assertFalse(export(ALL + only, text).text().contains("VALARM"));
  }

  private static final String WITH_TEXT =
      """
      * Trip <2026-12-04 Fri>
      :PROPERTIES:
      :SECRET: property
      :END:
      :LOGBOOK:
      CLOCK: [2026-12-01 Tue 09:00]--[2026-12-01 Tue 10:00] =>  1:00
      - Note taken on [2026-12-01 Tue 09:00]
      :END:
      Bring *water*, bread; and \\ [[https://example.org][a map]].

      # not for you
      - one
        # nor this
      - [ ] two
      %%(diary-date 12 8 2026) Frost



      #+begin_comment
      nor that
      #+end_comment
      #+begin_src sh
      ls
      #+end_src
      ** Below
      Text of the other.
      """;

  /**
   * The text goes only where it is asked for, without what an export of Org leaves out: {@code
   * org-icalendar-include-body} then gives the same parts, drawn by its exporter for plain text.
   */
  @Test
  void theTextOfTheEntryIsThereOnlyIfItIsWanted() {
    assertFalse(export(ALL, WITH_TEXT).text().contains("DESCRIPTION"));

    Calendar calendar = export(ALL + "description = true\n", WITH_TEXT);

    IcalendarRules.check(calendar.text());
    // Folded after 75 octets, and escaped.
    assertTrue(
        calendar
            .text()
            .replace("\r\n ", "")
            .contains(
                "\r\nDESCRIPTION:Bring *water*\\, bread\\; and \\\\ [[https://example.org][a map]]"
                    + ".\\n\\n- one\\n- [ ] two\\n\\n#+begin_src sh\\nls\\n#+end_src\r\n"),
        calendar.text());
    for (String event :
        IcalendarRules.events(calendar.text()).stream()
            .map(one -> IcalendarRules.unescape(one.value("DESCRIPTION")))
            .toList()) {
      assertEquals(
          """
          Bring *water*, bread; and \\ [[https://example.org][a map]].

          - one
          - [ ] two

          #+begin_src sh
          ls
          #+end_src\
          """,
          event);
    }
  }

  @Test
  void anEntryWithoutTextHasNoDescription() {
    String text = "* a <2026-12-04 Fri>\n:LOGBOOK:\n- x\n:END:\n# y\n** b\nz\n";
    assertFalse(export(ALL + "description = true\n", text).text().contains("DESCRIPTION"));
  }

  // --- Helpers -----------------------------------------------------------------

  private static String uid(String text) {
    return IcalendarRules.events(export(ALL, text).text()).stream()
        .filter(event -> !event.value("DTSTART").equals("20261201"))
        .findFirst()
        .orElseThrow()
        .value("UID");
  }

  private static List<String> summaries(Calendar calendar) {
    return IcalendarRules.events(calendar.text()).stream()
        .map(event -> event.value("SUMMARY"))
        .toList();
  }

  private static List<String> kinds(Calendar calendar) {
    return IcalendarRules.events(calendar.text()).stream()
        .map(event -> event.value("UID").replaceAll("-.*", ""))
        .toList();
  }

  private static Calendar export(String preferences, String text) {
    return assertInstanceOf(
        Calendar.class,
        CalendarExport.of(
            List.of(outline("a.org", text)), List.of(ROOT), Files.preferences(preferences), CLOCK));
  }

  private static Calendar export(String preferences, List<FileOutline> files) {
    return assertInstanceOf(
        Calendar.class,
        CalendarExport.of(files, List.of(ROOT), Files.preferences(preferences), CLOCK));
  }

  private static FileOutline outline(String name, String text) {
    return FileOutline.of(Files.file(ROOT.resolve(name).toString(), "", text));
  }

  private static String resource(String name) {
    return Files.resource("/orgami/engine/ical/" + name);
  }

  // --- The choices of the agenda ------------------------------------------------

  /** As in Org, which reads none of these variables when it exports. */
  @Test
  void whatTheListsLeaveOutIsExportedAllTheSame() {
    String text =
        "* TODO a\nSCHEDULED: <2026-11-02 Mon +1w> DEADLINE: <2026-11-02 Mon +1w>\n"
            + "* b 14:00\n<2026-12-04 Fri>\n* TODO c\nSCHEDULED: <2026-11-02 Mon +30h>\n";
    String usual = export(ALL, text).text();
    for (String key :
        List.of(
            "scheduled_past_days = 0",
            "deadline_past_days = 0",
            "future_repeats = false",
            "future_repeats = \"next\"",
            "skip_scheduled_if_deadline_is_shown = true",
            "skip_deadline_warning_if_scheduled = true",
            "untimed_last = false",
            "time_in_headline = false")) {
      assertEquals(usual, export(ALL + "[agenda]\n" + key + "\n", text).text(), key);
    }
  }
}
