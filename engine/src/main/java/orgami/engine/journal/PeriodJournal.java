package orgami.engine.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.journal.DayJournal.DayName;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.journal.DayJournalBuilder.Head;
import orgami.engine.journal.DayProperties.Sum;
import orgami.engine.journal.DayProperties.Table;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.report.Total;
import orgami.engine.view.AgendaSource;

/**
 * A week, a month or a year of the journal: its days with their figures, its weeks or its months,
 * its totals, the properties of its days, and its note. Immutable, and a pure function of its
 * {@link Request}. It goes through the whole workspace: not for the thread of the interface.
 *
 * <p><b>The figures are those of the days.</b> The summary and the names of a day are those of its
 * {@link DayJournal}, with the same rules: what is late and what runs count on today only. The
 * {@link #totals} are the sums over the days of the period, so that a task that is listed on
 * several days counts on each of them. The totals of the {@link #parts} add up to those of the
 * period.
 *
 * @param days every day that is shown, in order: those from {@link JournalPeriod#firstShown} to
 *     {@link JournalPeriod#lastShown}
 * @param parts the weeks of a month or the months of a year, those of {@link JournalPeriod#parts};
 *     none for a week
 * @param properties the properties of {@code notes.daily.properties} for the days of the period,
 *     without the others that are shown, with their sums; {@link Total#mean} is over the days that
 *     have a value. Without any column nor day if there is no such property or if daily notes are
 *     off
 * @param note the note of the period as {@link NoteWriter#periodic} finds it for {@link
 *     JournalPeriod#dayOfNote}: there, missing with the file that it would have, or refused;
 *     nothing if the mode of this kind of notes is {@code off}
 */
public record PeriodJournal(
    JournalPeriod period,
    List<DayCell> days,
    List<Part> parts,
    Totals totals,
    Table properties,
    Optional<DailyNote> note) {
  public PeriodJournal {
    Objects.requireNonNull(period);
    days = List.copyOf(days);
    parts = List.copyOf(parts);
    Objects.requireNonNull(totals);
    Objects.requireNonNull(properties);
    Objects.requireNonNull(note);
  }

  /**
   * What a period is made from. The arguments are those of {@link DayJournal.Request}, but for
   * these.
   *
   * @param index has the notes, which may be in files that contribute to no list
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @param notes made with the same preferences; its time, names and identifiers are those of the
   *     operation that would create the note of the period
   */
  public record Request(
      JournalPeriod period,
      List<FileOutline> files,
      AgendaSource agenda,
      Preferences preferences,
      WorkspaceIndex index,
      List<Path> roots,
      NoteWriter notes,
      LocalDate today,
      int now,
      Predicate<EntryInfo> filter,
      Supplier<List<EarlierTask>> earlier) {
    /**
     * @throws IllegalArgumentException if there is no folder
     */
    public Request {
      files = List.copyOf(files);
      roots = List.copyOf(roots);
      if (roots.isEmpty()) {
        throw new IllegalArgumentException("no folder");
      }
    }
  }

  /**
   * A day that is shown.
   *
   * @param inPeriod whether it is a day of the period: a month is shown by whole weeks, whose other
   *     days count in no total
   * @param hasNote whether {@link NoteWriter#daily} finds a note of the day
   * @param names those of {@link DayJournal#dates}: the holidays, then the diary lines without a
   *     time
   */
  public record DayCell(
      LocalDate date, boolean inPeriod, boolean hasNote, Summary summary, List<DayName> names) {
    public DayCell {
      names = List.copyOf(names);
    }
  }

  /**
   * The sums over some days.
   *
   * @param summary the sum of those of the days
   * @param notes how many days have a note
   */
  public record Totals(Summary summary, int notes) {
    private static Totals of(Collection<DayCell> days) {
      int done = 0;
      int tasks = 0;
      long minutes = 0;
      int notes = 0;
      for (DayCell day : days) {
        done += day.summary().done();
        tasks += day.summary().tasks();
        minutes += day.summary().clockedMinutes();
        notes += day.hasNote() ? 1 : 0;
      }
      return new Totals(new Summary(done, tasks, minutes), notes);
    }
  }

  /**
   * A week of a month, or a month of a year.
   *
   * @param period the whole of it, also if some of its days are of another month
   * @param hasNote whether it has a note of its own, a weekly or a monthly one
   * @param totals over its days that are in the larger period
   * @param sums the properties over the same days, one for each column of {@link #properties}
   */
  public record Part(
      JournalPeriod period, boolean hasNote, Totals totals, List<Optional<Sum>> sums) {
    public Part {
      sums = List.copyOf(sums);
    }
  }

  /**
   * Makes the journal of a period.
   *
   * @param dropped asked between two days, between two files and between two steps
   * @return nothing if {@code dropped} said yes
   */
  public static Optional<PeriodJournal> of(Request request, BooleanSupplier dropped) {
    JournalPeriod period = request.period();
    LocalDate first = period.firstShown();
    LocalDate last = period.lastShown();
    Optional<Map<LocalDate, Head>> heads =
        new PeriodHeads(ofDay(request, first), first, last, dropped).find();
    if (heads.isEmpty() || dropped.getAsBoolean()) {
      return Optional.empty();
    }
    Set<LocalDate> written = request.notes().days(request.index(), request.roots(), first, last);
    List<DayCell> days = new ArrayList<>();
    heads
        .get()
        .forEach((day, head) ->
            days.add(
                new DayCell(
                    day,
                    period.contains(day),
                    written.contains(day),
                    head.summary(),
                    head.names())));

    List<JournalPeriod> smaller = period.parts();
    List<Table> tables = new ArrayList<>();
    List<Part> parts = new ArrayList<>();
    for (JournalPeriod part : smaller.isEmpty() ? List.of(period) : smaller) {
      if (dropped.getAsBoolean()) {
        return Optional.empty();
      }
      Table table = table(request, later(part.first(), period.first()), part.last());
      tables.add(table);
      if (!smaller.isEmpty()) {
        List<DayCell> own =
            days.stream().filter(day -> day.inPeriod() && part.contains(day.date())).toList();
        parts.add(new Part(part, hasNote(request, part), Totals.of(own), table.sums()));
      }
    }
    return Optional.of(
        new PeriodJournal(
            period,
            days,
            parts,
            Totals.of(days.stream().filter(DayCell::inPeriod).toList()),
            joined(tables),
            note(request, period)));
  }

  private static DayJournal.Request ofDay(Request request, LocalDate day) {
    return new DayJournal.Request(
        request.files(),
        request.agenda(),
        request.preferences(),
        day,
        request.today(),
        request.now(),
        request.filter(),
        request.earlier());
  }

  private static Optional<DailyNote> note(Request request, JournalPeriod period) {
    return request
        .notes()
        .periodic(period.kind(), request.index(), request.roots(), period.dayOfNote());
  }

  private static boolean hasNote(Request request, JournalPeriod period) {
    return note(request, period)
        .filter(note -> note instanceof DailyNote.InFile || note instanceof DailyNote.AtHeading)
        .isPresent();
  }

  private static LocalDate later(LocalDate one, LocalDate other) {
    return one.isBefore(other) ? other : one;
  }

  /**
   * @param last may be after the period, whose days then end before it
   */
  private static Table table(Request request, LocalDate first, LocalDate last) {
    NotePreferences.Daily daily = request.preferences().notes().daily();
    if (daily.mode() == NotePreferences.DailyMode.OFF || daily.properties().isEmpty()) {
      return new Table(List.of(), List.of(), List.of());
    }
    LocalDate end = request.period().last();
    // It only looks: the identifiers, the time and the names are for what it would write.
    return new DayProperties(
            request.preferences(),
            () -> "none",
            LocalDate.EPOCH.atStartOfDay(),
            DateNames.ENGLISH,
            request.index(),
            request.roots())
        .table(first, last.isAfter(end) ? end : last, daily.properties());
  }

  /**
   * Returns one table of consecutive ones, which have the same columns.
   *
   * @param tables one or more
   */
  private static Table joined(List<Table> tables) {
    List<Optional<Sum>> sums = new ArrayList<>(tables.getFirst().sums());
    for (Table table : tables.subList(1, tables.size())) {
      for (int i = 0; i < sums.size(); i++) {
        Optional<Sum> more = table.sums().get(i);
        sums.set(i, sums.get(i).map(sum -> sum(sum, more.orElseThrow())));
      }
    }
    return new Table(
        tables.getFirst().columns(),
        tables.stream().flatMap(table -> table.days().stream()).toList(),
        sums);
  }

  private static Sum sum(Sum one, Sum other) {
    Total a = one.total();
    Total b = other.total();
    return new Sum(
        new Total(
            a.type(),
            a.entries() + b.entries(),
            a.values() + b.values(),
            a.sum().add(b.sum()),
            List.of()),
        one.invalid() + other.invalid());
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PeriodJournal[period=" + period + ", days=" + days.size() + ", totals=" + totals + "]";
  }
}
