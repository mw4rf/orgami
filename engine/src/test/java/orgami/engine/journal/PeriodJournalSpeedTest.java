package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.WorkspaceAgenda;

/**
 * A year of a workspace of 10,000 entries, with a note on each day, is ready in a moment, off the
 * JavaFX thread. The time of the processor is measured; the limit is far above it, so that a slow
 * machine passes, and far below that of a {@link DayJournal} for each day.
 */
class PeriodJournalSpeedTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 3);
  private static final int FILES = 20;
  private static final int ENTRIES = 500;

  /** In milliseconds. */
  private static final double LIMIT = 1_500;

  /** How long a measure lasts at least, in nanoseconds. */
  private static final long MEASURE = 500_000_000;

  private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

  private static final String PREFERENCES =
      """
      [[todo.sequence]]
      active = ["TODO", "STARTED"]
      done = ["DONE"]
      [notes.weekly]
      mode = "file"
      [notes.monthly]
      mode = "file"
      [[property]]
      key = "Mood"
      type = "integer"
      [[property]]
      key = "Sleep"
      type = "duration"
      [notes.daily]
      properties = ["Mood", "Sleep"]
      """;

  private static final String SECTION =
      """
      [[ui.journal.section]]
      name = "Yard"
      query = "tag:yard"
      on = "every-day"
      """;

  @Test
  void aYearOfTenThousandEntriesIsFast() {
    double week = millis(PREFERENCES, NotePeriod.WEEK, false);
    double month = millis(PREFERENCES, NotePeriod.MONTH, false);
    double year = millis(PREFERENCES, NotePeriod.YEAR, false);
    double section = millis(PREFERENCES + SECTION, NotePeriod.YEAR, false);
    double tree = millis(PREFERENCES + "mode = \"datetree\"\n", NotePeriod.YEAR, true);

    double inactive =
        millis(PREFERENCES + "[agenda]\ninactive_timestamps = true\n", NotePeriod.YEAR, false);

    System.out.printf(
        Locale.ROOT,
        "MEASURE of %,d entries: a week %.1f ms; a month %.1f ms; a year %.1f ms; with a section of"
            + " every day %.1f ms; with the notes in a date tree %.1f ms; with the inactive dates"
            + " %.1f ms%n",
        FILES * ENTRIES,
        week,
        month,
        year,
        section,
        tree,
        inactive);
    assertTrue(year < LIMIT, "a year takes " + year + " ms");
    assertTrue(section < LIMIT, "a year with a section takes " + section + " ms");
    assertTrue(inactive < LIMIT, "a year with inactive dates takes " + inactive + " ms");
    assertTrue(tree < LIMIT, "a year of a date tree takes " + tree + " ms");
  }

  /** The dates are over the whole year; a tenth of the entries comes again each week. */
  private static String text(int number) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < ENTRIES; i++) {
      LocalDate date = LocalDate.of(2027, 1, 1).plusDays((i * 7L + number * 13L) % 365);
      text.append(i % 50 == 0 ? "* STARTED" : i % 7 == 0 ? "* DONE" : "* TODO")
          .append(" Entry ")
          .append(i)
          .append(i % 40 == 0 ? " :yard:" : "")
          .append(i % 2 == 0 ? "\nSCHEDULED: <" : "\nDEADLINE: <")
          .append(date)
          .append(i % 4 == 0 ? " Wed 09:00" : " Wed")
          .append(i % 10 == 0 ? " +1w>" : ">")
          .append("\n:LOGBOOK:\n- Note taken on [")
          .append(date)
          .append(" Wed 08:00] \\\\\n  Some words.\n- State \"DONE\"       from \"TODO\"       [")
          .append(date)
          .append(" Wed 10:00]\nCLOCK: [")
          .append(date)
          .append(" Wed 09:00]--[")
          .append(date)
          .append(" Wed 09:30] =>  0:30\n:END:\nA few words of text, as an entry has.\n");
    }
    return text.toString();
  }

  private static final String DRAWER = ":PROPERTIES:\n:Mood: 4\n:Sleep: 7:30\n:END:\n";

  private static List<FileIndex> files(String preferences, boolean tree) {
    List<FileIndex> files = new ArrayList<>();
    for (int i = 0; i < FILES; i++) {
      files.add(file("file-" + i + ".org", preferences, text(i)));
    }
    List<LocalDate> days = LocalDate.of(2027, 1, 1).datesUntil(LocalDate.of(2028, 1, 1)).toList();
    if (tree) {
      StringBuilder text = new StringBuilder("* 2027\n");
      for (LocalDate day : days) {
        if (day.getDayOfMonth() == 1) {
          text.append(String.format(Locale.ROOT, "** 2027-%02d Month%n", day.getMonthValue()));
        }
        text.append("*** ").append(day).append(" Day\n").append(DRAWER);
      }
      files.add(file("journal.org", preferences, text.toString().replace("\r", "")));
    } else {
      days.forEach(day -> files.add(file("journal/" + day + ".org", preferences, DRAWER)));
    }
    return files;
  }

  private static FileIndex file(String name, String preferences, String text) {
    return FileIndex.of(Files.file(ROOT.resolve(name).toString(), preferences, text));
  }

  /** Returns the time of the processor for one period, as the mean of many. */
  private static double millis(String text, NotePeriod kind, boolean tree) {
    Preferences preferences = Files.preferences(text);
    List<FileIndex> indexed = files(text, tree);
    List<FileOutline> files = indexed.stream().map(FileIndex::outline).toList();
    AgendaSource agenda = WorkspaceAgenda.of(files, preferences.agenda());
    PeriodJournal.Request request =
        new PeriodJournal.Request(
            JournalPeriod.of(kind, TODAY, preferences.agenda().weekStart()),
            files,
            agenda,
            preferences,
            WorkspaceIndex.of(indexed),
            List.of(ROOT),
            new NoteWriter(preferences, () -> "none"),
            TODAY,
            600,
            _ -> true,
            List::of);
    for (int i = 0; i < 5; i++) {
      PeriodJournal journal = PeriodJournal.of(request, () -> false).orElseThrow();
      assertTrue(journal.totals().notes() >= 7);
      assertTrue(journal.totals().summary().clockedMinutes() > 0);
    }
    long start = THREADS.getCurrentThreadCpuTime();
    long passed;
    int count = 0;
    do {
      PeriodJournal.of(request, () -> false);
      count++;
      passed = THREADS.getCurrentThreadCpuTime() - start;
    } while (passed < MEASURE);
    return passed / 1e6 / count;
  }
}
