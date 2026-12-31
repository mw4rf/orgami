package orgami.app.testing;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import orgami.app.session.SessionState;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DayJournal.EarlierTask;

/** Invented files whose 3 February 2027, at 11:26, has every part of a day of the Journal. */
public final class JournalDays {
  public static final LocalDate TODAY = LocalDate.of(2027, 2, 3);

  /** The time, for a clock of the tests. */
  public static final String NOW = "2027-02-03T11:26:00";

  /** A keyword for work that goes on, a section of the user and a holiday. */
  public static final String PREFERENCES =
      """
      [[todo.sequence]]
      active = ["TODO", "ONGOING"]
      done = ["DONE"]
      [ui.journal]
      under_way = "todo:ONGOING"
      [[ui.journal.section]]
      name = "Bench"
      query = "tag:bench"
      on = "today"
      [[agenda.holiday]]
      name = "Candlemas"
      date = "02-03"
      """;

  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      ** DONE Review of the drawings
      CLOSED: [2027-02-03 Wed 09:40] SCHEDULED: <2027-02-03 Wed 09:00-09:45>
      ** TODO Visit of the building site with the neighbours
      SCHEDULED: <2027-02-03 Wed 10:30-12:00>
      The scaffold is up on the south side.
      ** TODO Call the carpenter
      SCHEDULED: <2027-02-03 Wed 14:00>
      ** TODO Hand in the plans
      DEADLINE: <2027-02-03 Wed 17:00>
      ** TODO Compare the quotes of the painters
      SCHEDULED: <2027-02-03 Wed>
      ** TODO Pay the glazier
      DEADLINE: <2027-02-03 Wed>
      ** TODO Remind the notary
      SCHEDULED: <2027-01-31 Sun>
      ** TODO Pay the insurance of the building site
      DEADLINE: <2027-02-01 Mon>
      ** TODO Send the statement of the account
      DEADLINE: <2027-02-05 Fri -5d>
      ** TODO Order the wood
      DEADLINE: <2027-02-20 Sat -30d>
      ** ONGOING Choose the tiles
      ** TODO Build the fence
      SCHEDULED: <2027-01-20 Wed> DEADLINE: <2027-04-30 Fri>
      * Garden
      ** Fair of the gardens
      <2027-02-02 Tue>--<2027-02-06 Sat>
      ** TODO Write the report of the survey
      :LOGBOOK:
      CLOCK: [2027-02-03 Wed 10:05]
      :END:
      ** TODO Sand the bench :bench:
      ** TODO Oil for the bench :bench:
      ** TODO Water the plants of the hall
      SCHEDULED: <2027-02-03 Wed .+2d/4d>
      :PROPERTIES:
      :STYLE: habit
      :END:
      - State "DONE"       from "TODO"       [2027-02-01 Mon 18:00]
      - State "DONE"       from "TODO"       [2027-01-29 Fri 18:00]
      - State "DONE"       from "TODO"       [2027-01-26 Tue 18:00]
      ** Reading group
      :LOGBOOK:
      CLOCK: [2027-02-03 Wed 08:00]--[2027-02-03 Wed 08:50] =>  0:50
      - Note taken on [2027-02-03 Wed 08:55] \\\\
        Chapter four is the *longest* one of the book, and the best of them.
      :END:
      ** ONGOING Plan of the vegetable garden
      :LOGBOOK:
      - State "ONGOING"    from "TODO"       [2027-02-03 Wed 10:12]
      :END:
      * Days
      %%(diary-anniversary 2 3 1993) Birthday of Zelda (%d)
      """;

  private static final String EARLIER =
      """
      #+title: 2027-02-01
      * TODO Ask who lends a small digger
      """;

  private static final String NOTE =
      """
      #+title: 2027-02-03
      Frost on the panes this morning, and the birds were at the feeder before
      the sun was up.

      * Garden
      - [ ] Ask for the seeds
      * Evening
      Soup, and an early night.
      """;

  private JournalDays() {}

  /** Writes the files; the notes of the days are in the folder {@code days}. */
  public static void write(TestWorkspace files) {
    files.write("house.org", HOUSE);
    files.write("days/2027-02-01.org", EARLIER);
    files.write("days/2027-02-03.org", NOTE);
  }

  /** The preferences for these files, the lists taking the notes as well. */
  public static String preferences(TestWorkspace files, String more) {
    return more
        + PREFERENCES
        + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
        + "[workspace]\nroots = ["
        + TestWorkspace.quoted(files.root())
        + "]\n";
  }

  /** The task left in the note of the 1st, as something else will find it. */
  public static List<EarlierTask> earlier(LocalDate day, SessionState state) {
    return state.content().index().files().stream()
        .flatMap(file -> file.outline().entries().stream())
        .filter(entry -> entry.file().path().endsWith("2027-02-01.org"))
        .filter(entry -> entry.state().equals(Optional.of(EntryInfo.State.ACTIVE)))
        .map(entry -> new EarlierTask(entry, LocalDate.of(2027, 2, 1)))
        .toList();
  }
}
