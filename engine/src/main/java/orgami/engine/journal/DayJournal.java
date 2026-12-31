package orgami.engine.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;

/**
 * What concerns a day, in the parts of {@code ui.journal.parts} (plan/UI.md §3, "Journal, as the
 * journal of a day"). Immutable, and a pure function of its {@link Request}: it can be made on any
 * thread.
 *
 * <p><b>What a part takes.</b> Habits: what the agenda lists as a habit. Schedule: what has a time
 * on the day. To do: what has its date on the day and no time, and the expressions of the diary
 * that are not read. Under way: the entries whose clock runs, then the ranges of several days, then
 * the open entries scheduled before today whose deadline is after today (if the preferences want
 * them there: they are then neither in Late nor in Deadlines, whatever the order), then what the
 * query {@code ui.journal.under_way} finds. Late: what was scheduled or due before. Deadlines: what
 * is announced. Earlier notes: what the request gives. A section of the user: what its query finds.
 * All but the ranges, the first two and the sections of every day are on today only.
 *
 * <p>An inactive timestamp, which the agenda lists with {@code agenda.inactive_timestamps}, comes
 * after everything else: it takes its entry from no part, wherever this one is in the list, and
 * adds no line to an entry that stands in a part for another reason. An entry that nothing else
 * puts on the day is placed as by an active date: in Schedule with a time, in To do without one,
 * and Under way on each day of a range of several. The one of a line that Done lists is in no other
 * part: the clock line of a clock that was stopped, a change of state, a note of a logbook or a
 * line {@code CLOSED:}, if Done is in the list and {@code ui.journal.done} has the word of this
 * line.
 *
 * <p><b>One part only.</b> An entry stands in the first part of the list that takes it, for
 * whichever of its dates; the lines that it would have in a later part are left out. There are two
 * exceptions. Habits take their entries from all the other parts, wherever it is in the list. Done
 * says what happened: it lists its entries whether another part has them or not, and takes them
 * from none. In its part, an entry has a line for each date of the agenda, as in the lists of days;
 * under way and in a section it has one line.
 *
 * <p><b>A part that is not in the list</b> gives its lines back to the part where the list of the
 * day has them: Schedule for what has a time, else To do; if this one is not in the list either,
 * they are not shown. So nothing is lost with {@code parts = ["schedule", "to-do"]}, which are the
 * lines of the list of the day. The records of {@code agenda.log_mode} follow the same rule,
 * without taking their entry from another part, and are left out where Done is in the list, since
 * {@code ui.journal.done} then says what is wanted.
 *
 * <p>The holidays and the diary lines without a time are {@link #dates} and in no part; a diary
 * line with a time is a line of Schedule. Archived and commented entries are nowhere, nor in the
 * {@link #summary}, as in every view.
 *
 * @param parts those that have a line, in the order of the preferences
 * @param dates the holidays, then the diary lines without a time
 * @param listed every part of the preferences, in order
 * @param problems the queries that were asked on this day and could not be evaluated. The section
 *     of such a query is not in {@link #parts}
 */
public record DayJournal(
    LocalDate day,
    List<DayPart> parts,
    List<DayName> dates,
    Summary summary,
    List<Part> listed,
    List<DayProblem> problems) {
  public DayJournal {
    parts = List.copyOf(parts);
    dates = List.copyOf(dates);
    listed = List.copyOf(listed);
    problems = List.copyOf(problems);
  }

  /**
   * What a day is made from.
   *
   * @param files those that contribute to lists, in the order of the workspace
   * @param agenda the agenda of these files. Its log is chosen here
   * @param today the day that has the reminders
   * @param now the minute of today, for the clocks that run
   * @param filter the entries that the window shows; it applies to every line and to the summary,
   *     but not to the holidays
   * @param earlier gives the tasks of the notes of earlier days, in order; it is asked only if they
   *     are listed on this day
   */
  public record Request(
      List<FileOutline> files,
      AgendaSource agenda,
      Preferences preferences,
      LocalDate day,
      LocalDate today,
      int now,
      Predicate<EntryInfo> filter,
      Supplier<List<EarlierTask>> earlier) {
    public Request {
      files = List.copyOf(files);
    }
  }

  /**
   * A task left in the note of an earlier day.
   *
   * @param day that of the note
   */
  public record EarlierTask(EntryInfo entry, LocalDate day) {}

  /**
   * A name of the day, for the head of its note.
   *
   * @param text as the preferences or the diary line give it; the title of the entry for a diary
   *     line without text
   * @param item the diary line; nothing for a holiday
   */
  public record DayName(String text, Optional<AgendaItem> item) {
    /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "DayName[holiday=" + item.isEmpty() + "]";
    }
  }

  /**
   * The count of a day. The tasks of the day are the entries with a keyword that Schedule, To do
   * and Late list for a date, and those that were closed on the day wherever they are listed, so
   * that a task done ahead of its date, or late, still counts once done. Each counts once. A habit,
   * a deadline that is only announced and an expression of the diary that is not read count for
   * nothing, also where these parts have them. An inactive timestamp is a mention and no plan: the
   * count is the one that the day has without {@code agenda.inactive_timestamps}. A task with a
   * repeater that was done on the day is open again on another one: it counts only if the day still
   * lists it.
   *
   * @param done how many of them have a done keyword now
   * @param tasks how many they are
   * @param clockedMinutes the time clocked on the day: that of {@link
   *     orgami.engine.clock.ClockedTime} for the day, without the clock lines that have a duration
   *     and no date, which are of no day. It is the sum of the clock lines of Done, if the
   *     preferences list them: a clock that runs over midnight has a line on each of its days, with
   *     the minutes of that day
   */
  public record Summary(int done, int tasks, long clockedMinutes) {}

  /** Makes the journal of a day. */
  public static DayJournal of(Request request) {
    return new DayJournalBuilder(request).build();
  }

  /** Returns a part, if it has a line. */
  public Optional<DayPart> part(Part part) {
    return parts.stream().filter(found -> found.part().equals(part)).findFirst();
  }

  /**
   * Returns the parts with one of them in its place even if it has no line, provided that the
   * preferences list it.
   *
   * <p>It is for the events of the calendar of the system, which the engine does not know: who
   * shows them asks for {@link NamedPart#SCHEDULE}, puts first the events without a time on the
   * day, and each other one before the first line whose {@link DayLine#start} is not less than its
   * own; the lines are in the order of their start. If there are neither lines nor events the part
   * is not to be shown.
   */
  public List<DayPart> partsWith(NamedPart wanted) {
    if (part(wanted).isPresent() || !listed.contains(wanted)) {
      return parts;
    }
    List<DayPart> all = new ArrayList<>(parts);
    int place = listed.indexOf(wanted);
    int at = 0;
    while (at < all.size() && listed.indexOf(all.get(at).part()) < place) {
      at++;
    }
    all.add(at, new DayPart(wanted, List.of()));
    return List.copyOf(all);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DayJournal[day=" + day + ", parts=" + parts + ", summary=" + summary + "]";
  }
}
