package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.WorkspaceAgenda;

/**
 * The day of a workspace of 10,000 entries is ready within a few frames, off the JavaFX thread. The
 * time of the processor is measured; the limit is far above it, so that a slow machine passes.
 */
class DayJournalSpeedTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 3);
  private static final int FILES = 20;
  private static final int ENTRIES = 500;

  /** In milliseconds. */
  private static final double LIMIT = 200;

  /** How long a measure lasts at least, in nanoseconds. */
  private static final long MEASURE = 300_000_000;

  private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

  private static final String STATES =
      """
      [[todo.sequence]]
      active = ["TODO", "STARTED"]
      done = ["DONE"]
      """;

  @Test
  void aDayOfTenThousandEntriesIsFast() {
    List<FileOutline> files =
        IntStream.range(0, FILES).mapToObj(DayJournalSpeedTest::file).toList();

    double without = millis(files, "[ui.journal]\nparts = [\"schedule\", \"to-do\"]\n", TODAY);
    double noQuery = millis(files, "", TODAY);
    double noNotes =
        millis(files, "[ui.journal]\ndone = [\"closed\", \"clock\", \"state\"]\n", TODAY);
    double all =
        millis(
            files,
            """
            [ui.journal]
            under_way = "todo:STARTED"
            [[ui.journal.section]]
            name = "Yard"
            query = "tag:yard"
            """,
            TODAY);
    double text = millis(files, "[ui.journal]\nunder_way = \"nowhere\"\n", TODAY);
    double past = millis(files, "", TODAY.minusDays(30));

    double inactive = millis(files, "[agenda]\ninactive_timestamps = true\n", TODAY);

    System.out.printf(
        Locale.ROOT,
        "MEASURE a day of %,d entries: all parts with a query and a section %.1f ms; without them"
            + " %.1f ms; without the notes of the logs %.1f ms; two parts %.1f ms; a query of a"
            + " text %.1f ms; a past day %.1f ms; with the inactive dates %.1f ms%n",
        FILES * ENTRIES,
        all,
        noQuery,
        noNotes,
        without,
        text,
        past,
        inactive);
    assertTrue(all < LIMIT, "a day takes " + all + " ms");
    assertTrue(inactive < LIMIT, "a day with the inactive dates takes " + inactive + " ms");
  }

  /** A tenth is on the day, for one reason or another; each has a log of three records. */
  private static FileOutline file(int number) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < ENTRIES; i++) {
      LocalDate date = TODAY.plusDays(i % 30 - 15);
      text.append(i % 50 == 0 ? "* STARTED" : i % 7 == 0 ? "* DONE" : "* TODO")
          .append(" Entry ")
          .append(i)
          .append(i % 40 == 0 ? " :yard:" : "")
          .append(i % 2 == 0 ? "\nSCHEDULED: <" : "\nDEADLINE: <")
          .append(date)
          .append(i % 4 == 0 ? " Wed 09:00>" : " Wed>")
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
    return FileOutline.of(Files.file("file-" + number + ".org", STATES, text.toString()));
  }

  /** Returns the time of the processor for one day, as the mean of many. */
  private static double millis(List<FileOutline> files, String journal, LocalDate day) {
    Preferences preferences = Files.preferences(STATES + journal);
    AgendaSource agenda = WorkspaceAgenda.of(files, preferences.agenda());
    DayJournal.Request request =
        new DayJournal.Request(files, agenda, preferences, day, TODAY, 600, _ -> true, List::of);
    for (int i = 0; i < 10; i++) {
      assertEquals(day, DayJournal.of(request).day());
    }
    long start = THREADS.getCurrentThreadCpuTime();
    long passed;
    int count = 0;
    do {
      DayJournal.of(request);
      count++;
      passed = THREADS.getCurrentThreadCpuTime() - start;
    } while (passed < MEASURE);
    return passed / 1e6 / count;
  }
}
