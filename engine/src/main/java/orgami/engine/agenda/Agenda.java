package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.LongConsumer;
import java.util.stream.IntStream;
import orgami.engine.agenda.DateSource.Diary;
import orgami.engine.agenda.DateSource.Log;
import orgami.engine.agenda.DateSource.Plain;
import orgami.engine.agenda.DateSource.Planned;
import orgami.engine.agenda.DateSource.Range;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.HabitPreferences;
import orgami.engine.preferences.LogRecordKind;
import orgami.orgcore.diary.DiaryRule;

/**
 * What the agenda of Emacs lists for a period (plan/ORG-FORMAT.md §9). Every rule here is one that
 * a dump of {@code oracle/cases/agenda} shows, but for the order between files: the dumps have one
 * file each. That rule is read in Org 9.8.7: for each day {@code org-agenda-list} appends the
 * entries of one file after the other, in the order of {@code org-agenda-files}, and {@code
 * org-agenda-finalize-entries} sorts them with {@code sort}, which is stable. Immutable.
 *
 * @param days every day of the period, in order, also those without occurrence
 * @param unevaluated the diary expressions of the files that are not read, which would be on days
 *     that only Emacs knows
 */
public record Agenda(List<AgendaDay> days, List<UnevaluatedDate> unevaluated) {
  /** Emacs stops reminding after that many days ({@code org-scheduled-past-days} and the like). */
  private static final long PAST_DAYS = 10_000;

  /** An entry that waits is more urgent than its priority, by this and the days since its date. */
  private static final long SCHEDULED_URGENCY = 99;

  private static final long LOG_URGENCY = 100_000;

  public Agenda {
    days = List.copyOf(days);
    unevaluated = List.copyOf(unevaluated);
  }

  /**
   * Returns the agenda of some files. A pure function: the present is an argument, and there is no
   * time zone.
   *
   * @param files in the order in which occurrences that are equal otherwise are listed
   * @param today the only day with reminders and warnings; repeats of planned dates come after it
   */
  public static Agenda of(
      List<AgendaFile> files, AgendaPeriod period, LocalDate today, AgendaPreferences preferences) {
    Builder builder = new Builder(period, today, preferences);
    for (AgendaFile file : files) {
      file.sources().forEach(builder::add);
    }
    return new Agenda(builder.days(), builder.unevaluated);
  }

  private static final class Builder {
    private final LocalDate first;
    private final long start;
    private final long end;
    private final long today;
    private final AgendaPreferences preferences;
    private final List<List<Occurrence>> days;
    private final List<UnevaluatedDate> unevaluated = new ArrayList<>();

    private Builder(AgendaPeriod period, LocalDate today, AgendaPreferences preferences) {
      this.first = period.first();
      this.start = first.toEpochDay();
      this.end = start + period.days();
      this.today = today.toEpochDay();
      this.preferences = preferences;
      this.days =
          IntStream.range(0, period.days())
              .<List<Occurrence>>mapToObj(_ -> new ArrayList<>())
              .toList();
    }

    private List<AgendaDay> days() {
      List<AgendaDay> found = new ArrayList<>();
      for (List<Occurrence> occurrences : days) {
        occurrences.sort(Occurrence.EMACS_ORDER);
        found.add(new AgendaDay(first.plusDays(found.size()), occurrences));
      }
      return found;
    }

    private void add(DateSource source) {
      switch (source) {
        case Planned planned when planned.deadline() -> addDeadline(planned);
        case Planned planned when planned.habit().isPresent() ->
            addHabit(planned, planned.habit().get());
        case Planned planned -> addScheduled(planned);
        case Plain plain -> addPlain(plain);
        case Range range -> addRange(range);
        case Diary diary -> addDiary(diary);
        case Log record -> {
          if (preferences.logMode().contains(record.kind()) && isInPeriod(record.day())) {
            put(
                record,
                record.day(),
                kind(record.kind()),
                Optional.empty(),
                record.time(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                LOG_URGENCY);
          }
        }
      }
    }

    /** A done entry is on the date itself only, and not even there if the preferences say so. */
    private void addScheduled(Planned planned) {
      long day = planned.day();
      if (planned.entry().done()) {
        if (!preferences.skipScheduledIfDone() && isInPeriod(day)) {
          addScheduled(planned, day, OccurrenceKind.SCHEDULED);
        }
        return;
      }
      if (isInPeriod(day)) {
        addScheduled(planned, day, OccurrenceKind.SCHEDULED);
      }
      if (isInPeriod(today) && day < today) {
        addScheduled(planned, today, OccurrenceKind.SCHEDULED_REMINDER);
      }
      forEachRepeat(
          planned.repetition(),
          Math.max(today, day) + 1,
          repeat -> addScheduled(planned, repeat, OccurrenceKind.SCHEDULED));
    }

    private void addScheduled(Planned planned, long day, OccurrenceKind kind) {
      if (isListed(planned, day)) {
        long waited = day - planned.day();
        putPlanned(planned, day, kind, planned.entry().priority() + SCHEDULED_URGENCY + waited);
      }
    }

    private static boolean isListed(Planned planned, long day) {
      long waited = day - planned.day();
      return waited >= planned.cookie().orElse(0) && waited <= PAST_DAYS;
    }

    /**
     * A habit is on today, or on all its days if the preferences say so, and never once its keyword
     * is a done one (oracle {@code agenda/habits-listed.org.*}).
     */
    private void addHabit(Planned planned, Habit habit) {
      if (planned.entry().done()) {
        return;
      }
      HabitPreferences shown = preferences.habit();
      Optional<HabitGraph> graph = Optional.of(habit.graph(LocalDate.ofEpochDay(today), shown));
      long urgency = habit.urgency(LocalDate.ofEpochDay(today));
      long day = planned.day();
      LongConsumer put =
          at -> {
            OccurrenceKind kind =
                at == today && day < today
                    ? OccurrenceKind.SCHEDULED_REMINDER
                    : OccurrenceKind.SCHEDULED;
            put(
                planned,
                at,
                kind,
                Optional.of(LocalDate.ofEpochDay(day)),
                planned.time(),
                Optional.empty(),
                due(planned, kind),
                graph,
                urgency);
          };
      if (isInPeriod(today) && (shown.showAllToday() || day <= today && isListed(planned, today))) {
        put.accept(today);
      }
      if (!shown.onlyForToday()) {
        if (isInPeriod(day) && day != today && isListed(planned, day)) {
          put.accept(day);
        }
        forEachRepeat(
            planned.repetition(),
            Math.max(today, day) + 1,
            repeat -> {
              if (isListed(planned, repeat)) {
                put.accept(repeat);
              }
            });
      }
    }

    private void addDeadline(Planned planned) {
      long day = planned.day();
      if (planned.entry().done()) {
        if (!preferences.skipDeadlineIfDone() && isInPeriod(day)) {
          putPlanned(planned, day, OccurrenceKind.DEADLINE, deadlineUrgency(planned, day));
        }
        return;
      }
      if (isInPeriod(day)) {
        putPlanned(planned, day, OccurrenceKind.DEADLINE, deadlineUrgency(planned, day));
      }
      long left = day - today;
      if (isInPeriod(today) && left != 0 && left <= warningDays(planned) && -left <= PAST_DAYS) {
        OccurrenceKind kind =
            left > 0 ? OccurrenceKind.DEADLINE_WARNING : OccurrenceKind.DEADLINE_OVERDUE;
        putPlanned(planned, today, kind, deadlineUrgency(planned, today));
      }
      forEachRepeat(
          planned.repetition(),
          today + 1,
          repeat -> {
            if (repeat != day) {
              putPlanned(
                  planned, repeat, OccurrenceKind.DEADLINE, deadlineUrgency(planned, repeat));
            }
          });
    }

    private long deadlineUrgency(Planned planned, long day) {
      return planned.entry().priority() + (day == today ? today - planned.day() : 0);
    }

    /** A period that is not positive replaces the one of the timestamp, too. */
    private long warningDays(Planned planned) {
      int standard = preferences.deadlineWarningDays();
      return standard <= 0 ? -(long) standard : planned.cookie().orElse(standard);
    }

    private void putPlanned(Planned planned, long day, OccurrenceKind kind, long urgency) {
      put(
          planned,
          day,
          kind,
          Optional.of(LocalDate.ofEpochDay(planned.day())),
          kind.isReminder() ? Optional.empty() : planned.time(),
          Optional.empty(),
          due(planned, kind),
          Optional.empty(),
          urgency);
    }

    /** Only a late date has it: the date of a warning is still to come. */
    private Optional<DueRepeat> due(Planned planned, OccurrenceKind kind) {
      boolean late =
          kind == OccurrenceKind.SCHEDULED_REMINDER || kind == OccurrenceKind.DEADLINE_OVERDUE;
      return late && planned.repetition().filter(found -> found.occursOn(today)).isPresent()
          ? Optional.of(new DueRepeat(planned.time()))
          : Optional.empty();
    }

    /** Unlike a planned date, it has its repeats before today too, and for done entries. */
    private void addPlain(Plain plain) {
      if (isSkipped(plain)) {
        return;
      }
      plain
          .written()
          .filter(date -> isInPeriod(date.toEpochDay()))
          .ifPresent(date -> putPlain(plain, date.toEpochDay(), date));
      forEachRepeat(
          plain.repetition(),
          start,
          repeat -> {
            if (plain.written().filter(date -> date.toEpochDay() == repeat).isEmpty()) {
              putPlain(plain, repeat, LocalDate.ofEpochDay(plain.day()));
            }
          });
    }

    private void putPlain(Plain plain, long day, LocalDate date) {
      put(
          plain,
          day,
          OccurrenceKind.TIMESTAMP,
          Optional.of(date),
          plain.time(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          plain.entry().priority());
    }

    private void addRange(Range range) {
      if (isSkipped(range)) {
        return;
      }
      long length = range.last() - range.first() + 1;
      for (long day = Math.max(start, range.first()); day < end && day <= range.last(); day++) {
        Optional<TimeOfDay> time =
            day == range.first()
                ? range.firstTime()
                : day == range.last() ? range.lastTime() : Optional.empty();
        put(
            range,
            day,
            OccurrenceKind.RANGE,
            Optional.empty(),
            time,
            length == 1
                ? Optional.empty()
                : Optional.of(new RangePart((int) (day - range.first() + 1), (int) length)),
            Optional.empty(),
            Optional.empty(),
            range.entry().priority());
      }
    }

    private boolean isSkipped(DateSource source) {
      return preferences.skipTimestampIfDone() && source.entry().done();
    }

    /** There are no reminders and no warnings: the date is always the day itself. */
    private void addDiary(Diary diary) {
      if (!isShown(diary)) {
        return;
      }
      Optional<DiaryRule> rule = diary.rule(preferences.diaryDateStyle().order());
      if (rule.isEmpty()) {
        unevaluated.add(new UnevaluatedDate(diary.entry().info(), diary.place(), diary.span()));
        return;
      }
      for (long day = start; day < end; day++) {
        List<String> texts = rule.get().on(LocalDate.ofEpochDay(day));
        if (texts.isEmpty()) {
          continue;
        }
        long priority = diary.entry().priority();
        switch (diary.place()) {
          case SCHEDULED ->
              putDiary(diary, day, OccurrenceKind.SCHEDULED, priority + SCHEDULED_URGENCY);
          case DEADLINE -> putDiary(diary, day, OccurrenceKind.DEADLINE, priority);
          case TIMESTAMP -> putDiary(diary, day, OccurrenceKind.TIMESTAMP, priority);
          case LINE -> {
            for (String text : texts) {
              days.get((int) (day - start))
                  .add(
                      new Occurrence(
                          diary.entry().info(),
                          LocalDate.ofEpochDay(day),
                          OccurrenceKind.SEXP,
                          diary.span(),
                          Optional.empty(),
                          TimeText.find("", DatedEntry.withoutTimestamps(text)),
                          0,
                          Optional.empty(),
                          Optional.empty(),
                          Optional.of(text),
                          Optional.empty(),
                          0));
            }
          }
        }
      }
    }

    private void putDiary(Diary diary, long day, OccurrenceKind kind, long urgency) {
      put(
          diary,
          day,
          kind,
          Optional.of(LocalDate.ofEpochDay(day)),
          diary.time(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          urgency);
    }

    private boolean isShown(Diary diary) {
      boolean skipped =
          switch (diary.place()) {
            case SCHEDULED -> preferences.skipScheduledIfDone();
            case DEADLINE -> preferences.skipDeadlineIfDone();
            case TIMESTAMP -> preferences.skipTimestampIfDone();
            case LINE -> false;
          };
      return !skipped || !diary.entry().done();
    }

    /** Calls an action with each day of the period, from a day on, that has a repeat. */
    private void forEachRepeat(Optional<Repetition> repetition, long from, LongConsumer action) {
      if (repetition.isEmpty()) {
        return;
      }
      for (long day = Math.max(start, from); day < end; day++) {
        if (repetition.get().occursOn(day)) {
          action.accept(day);
        }
      }
    }

    private boolean isInPeriod(long day) {
      return start <= day && day < end;
    }

    private void put(
        DateSource source,
        long day,
        OccurrenceKind kind,
        Optional<LocalDate> date,
        Optional<TimeOfDay> time,
        Optional<RangePart> part,
        Optional<DueRepeat> due,
        Optional<HabitGraph> habit,
        long urgency) {
      int distance = kind.isReminder() ? (int) Math.abs(day - date.orElseThrow().toEpochDay()) : 0;
      days.get((int) (day - start))
          .add(
              new Occurrence(
                  source.entry().info(),
                  LocalDate.ofEpochDay(day),
                  kind,
                  source.span(),
                  date,
                  time,
                  distance,
                  part,
                  due,
                  Optional.empty(),
                  habit,
                  urgency));
    }

    private static OccurrenceKind kind(LogRecordKind kind) {
      return switch (kind) {
        case CLOSED -> OccurrenceKind.CLOSED;
        case CLOCK -> OccurrenceKind.CLOCK;
        case STATE -> OccurrenceKind.STATE;
      };
    }
  }
}
