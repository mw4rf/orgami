package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.stream.IntStream;
import orgami.engine.agenda.DateSource.Diary;
import orgami.engine.agenda.DateSource.Log;
import orgami.engine.agenda.DateSource.Plain;
import orgami.engine.agenda.DateSource.Planned;
import orgami.engine.agenda.DateSource.Range;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.LastDays;
import orgami.engine.preferences.AgendaPreferences.NamedWarning;
import orgami.engine.preferences.AgendaPreferences.ScheduledBesideDeadline;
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
   * @param files made with the same preferences, in the order in which occurrences that are equal
   *     otherwise are listed
   * @param today the only day with reminders and warnings; repeats of planned dates come after it
   */
  public static Agenda of(
      List<AgendaFile> files, AgendaPeriod period, LocalDate today, AgendaPreferences preferences) {
    Builder builder = new Builder(period, today, preferences);
    for (AgendaFile file : files) {
      file.sources(preferences.inactiveTimestamps()).forEach(builder::add);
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

    /** The days of the period with a deadline of each entry; filled only if they are asked for. */
    private final Map<EntryInfo, Set<Long>> deadlineDays = new IdentityHashMap<>();

    /** The urgency of the entries with a timestamp that are habits, and nothing for the others. */
    private final Map<EntryInfo, OptionalLong> habitUrgencies = new IdentityHashMap<>();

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
        occurrences.sort(Occurrence.emacsOrder(preferences.untimedLast()));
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
      forEachRepeatToCome(
          planned.repetition(),
          day,
          Math.max(today, day) + 1,
          repeat -> addScheduled(planned, repeat, OccurrenceKind.SCHEDULED));
    }

    private void addScheduled(Planned planned, long day, OccurrenceKind kind) {
      if (isListed(planned, day) && !isHiddenByDeadline(planned, day, planned.day())) {
        long waited = day - planned.day();
        putPlanned(planned, day, kind, planned.entry().priority() + SCHEDULED_URGENCY + waited);
      }
    }

    private boolean isListed(Planned planned, long day) {
      long waited = day - planned.day();
      int past = preferences.scheduledPastDays();
      if (planned.habit().isPresent()) {
        past = preferences.habit().pastDays().orElse(past);
      }
      return waited >= planned.cookie().orElse(0) && waited <= past;
    }

    /**
     * Whether an entry is on a day for its deadline only (oracle {@code
     * agenda/planned-twice.org.one-line*}). The deadlines of a file come before its scheduled
     * dates.
     *
     * @param scheduled the scheduled date, of which the day may be a repeat
     */
    private boolean isHiddenByDeadline(DateSource source, long day, long scheduled) {
      boolean may =
          switch (preferences.scheduledBesideDeadline()) {
            case SHOWN -> false;
            case HIDDEN -> true;
            case HIDDEN_IF_PAST -> scheduled < today;
          };
      return may && deadlineDays.getOrDefault(source.entry().info(), Set.of()).contains(day);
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
        forEachRepeatToCome(
            planned.repetition(),
            day,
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
      if (isInPeriod(today)
          && left != 0
          && (left > 0 ? left <= warningDays(planned) : -left <= preferences.deadlinePastDays())) {
        OccurrenceKind kind =
            left > 0 ? OccurrenceKind.DEADLINE_WARNING : OccurrenceKind.DEADLINE_OVERDUE;
        putPlanned(planned, today, kind, deadlineUrgency(planned, today));
      }
      forEachRepeatToCome(
          planned.repetition(),
          day,
          today + 1,
          repeat ->
              putPlanned(
                  planned, repeat, OccurrenceKind.DEADLINE, deadlineUrgency(planned, repeat)));
    }

    private long deadlineUrgency(Planned planned, long day) {
      return planned.entry().priority() + (day == today ? today - planned.day() : 0);
    }

    /**
     * A period that is not positive replaces the one of the timestamp, too. A scheduled date may
     * make the period shorter, never longer (oracle {@code agenda/planned-twice.org.warning-*}).
     * Org gives an error for a scheduled date of the diary with {@code pre-scheduled}; here the
     * deadline is then announced as usual.
     */
    private long warningDays(Planned planned) {
      int standard = preferences.deadlineWarningDays();
      long days = standard <= 0 ? -(long) standard : planned.cookie().orElse(standard);
      if (planned.beside().isEmpty()) {
        return days;
      }
      return switch (preferences.warningIfScheduled()) {
        case NamedWarning.FULL -> days;
        case NamedWarning.NONE -> 0;
        case NamedWarning.FROM_SCHEDULED -> {
          OptionalLong scheduled = planned.beside().get().day();
          yield scheduled.isEmpty()
              ? days
              // The number of the preferences as written: a negative one leaves no warning.
              : Math.min(days, Math.min(planned.day() - scheduled.getAsLong(), standard));
        }
        case LastDays(int count) -> Math.min(days, count);
      };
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

    /**
     * Calls an action with each repeat of a planned date that is listed from a day on, which is
     * after today, and never with the date itself. A deadline with an hour of the next day has a
     * repeat before its date (oracle {@code agenda/repeaters-past-midnight.org.future}).
     */
    private void forEachRepeatToCome(
        Optional<Repetition> repetition, long date, long from, LongConsumer action) {
      forEachRepeat(
          repetition,
          from,
          repeat -> {
            if (repeat != date && isListedRepeat(repetition.get(), date, repeat)) {
              action.accept(repeat);
            }
          });
    }

    /** Whether the preferences want a repeat (oracle {@code agenda/*.next}, {@code no-repeats}). */
    private boolean isListedRepeat(Repetition repetition, long date, long repeat) {
      return repeat <= today
          || repeat == date
          || switch (preferences.futureRepeats()) {
            case ALL -> true;
            case NEXT -> isFirstToCome(repetition, repeat);
            case NONE -> false;
          };
    }

    private boolean isFirstToCome(Repetition repetition, long repeat) {
      for (long day = today + 1; day < repeat; day++) {
        if (repetition.occursOn(day)) {
          return false;
        }
      }
      return true;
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
            if (plain.written().filter(date -> date.toEpochDay() == repeat).isEmpty()
                && isListedRepeat(plain.repetition().get(), plain.day(), repeat)) {
              putPlain(plain, repeat, LocalDate.ofEpochDay(plain.day()));
            }
          });
    }

    private void putPlain(Plain plain, long day, LocalDate date) {
      put(
          plain,
          day,
          plain.inactive() ? OccurrenceKind.INACTIVE : OccurrenceKind.TIMESTAMP,
          Optional.of(date),
          plain.time(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          timestampUrgency(plain));
    }

    /**
     * Org sorts the timestamps of a habit by the urgency of the habit, but lists them as those of
     * any other entry (oracle {@code agenda/inactive-log.org}).
     */
    private long timestampUrgency(DateSource source) {
      return habitUrgencies
          .computeIfAbsent(
              source.entry().info(),
              info ->
                  Habit.readable(info)
                      .map(habit -> OptionalLong.of(habit.urgency(LocalDate.ofEpochDay(today))))
                      .orElse(OptionalLong.empty()))
          .orElse(source.entry().priority());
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
            range.inactive() ? OccurrenceKind.INACTIVE : OccurrenceKind.RANGE,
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
          case SCHEDULED -> {
            if (!isHiddenByDeadline(diary, day, day)) {
              putDiary(diary, day, OccurrenceKind.SCHEDULED, priority + SCHEDULED_URGENCY);
            }
          }
          case DEADLINE -> putDiary(diary, day, OccurrenceKind.DEADLINE, priority);
          case TIMESTAMP -> putDiary(diary, day, OccurrenceKind.TIMESTAMP, timestampUrgency(diary));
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
                          preferences.timeInHeadline()
                              ? TimeText.find("", DatedEntry.withoutTimestamps(text))
                              : Optional.empty(),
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
      if (preferences.scheduledBesideDeadline() != ScheduledBesideDeadline.SHOWN
          && isDeadline(kind)) {
        deadlineDays.computeIfAbsent(source.entry().info(), _ -> new HashSet<>()).add(day);
      }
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

    private static boolean isDeadline(OccurrenceKind kind) {
      return switch (kind) {
        case DEADLINE, DEADLINE_WARNING, DEADLINE_OVERDUE -> true;
        default -> false;
      };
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
