package orgami.engine.reminders;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.ical.EntryIdentities;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ReminderPreferences;
import orgami.engine.preferences.ReminderPreferences.DateKind;
import orgami.engine.preferences.ReminderPreferences.LeadTime;
import orgami.engine.query.Days;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.query.TagGroups;
import orgami.engine.settings.OrgFile;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.orgcore.timestamp.ClockTime;

/**
 * Computes when the reminders of the preferences fall due (plan/CONFIG.md §11). Immutable, and a
 * pure function of its arguments: it may be used by several threads.
 *
 * <p><b>Which dates.</b> Those that the agenda lists on their own day: the scheduled date, the
 * deadline, the active timestamps and their repeats, done entries as {@code agenda.skip_*_if_done}
 * says. A range is announced once, for its first day. A scheduled date that a delay such as {@code
 * -3d} keeps out of the agenda is not announced, nor are the warnings of deadlines, log records and
 * holidays. A date that an expression of the diary gives is announced on each of its days when it
 * is a timestamp; a line {@code %%(…)} is not, as {@code org-agenda-to-appt} leaves it out too. A
 * repeat counts even if an earlier one was never marked as done, as in the agenda of a day to come,
 * and even if {@code agenda.future_repeats} keeps it out of the lists until its day. An entry that
 * is scheduled for the day of its deadline is announced for both dates, whatever {@code
 * agenda.skip_scheduled_if_deadline_is_shown} says. Of these, a rule announces the kinds that its
 * {@code dates} name.
 *
 * <p><b>When.</b> A date with a time is due before it by each lead time of the rule, or at that
 * time if the rule has none. The time is the one of the agenda, which also reads it in the
 * headline; hours of 24 and more are in the next day. A date without time is due on that day at
 * {@code all_day_at}, and at the same time of an earlier day for each lead time in days or weeks;
 * lead times in minutes and hours do not apply to it, not even {@code 24h}. A rule with {@code
 * whole_days = false} announces no such date.
 *
 * <p><b>Today</b>, for a query such as {@code sched:today}, is the day on which the reminder is
 * due: a rule says what a view would show when the reminder appears. So nothing depends on when the
 * schedule is computed, and the schedules of two adjacent intervals are together the schedule of
 * both.
 *
 * <p><b>Once.</b> When several rules or lead times give the same date of an entry at the same time,
 * there is one reminder. It names the first rule in the order of the preferences, and its first
 * lead time as written.
 */
public final class ReminderPlanner {
  /** A time may be that many days after the day under which the agenda lists it: 99:99. */
  private static final int LATEST_DAY = new ClockTime(99, 99).toMinutes() / (24 * 60);

  private final Preferences preferences;
  private final AgendaSource agenda;
  private final List<Rule> rules = new ArrayList<>();
  private final List<ReminderSchedule.BadRule> problems = new ArrayList<>();

  /**
   * @param agenda made with the same preferences
   */
  public ReminderPlanner(Preferences preferences, AgendaSource agenda) {
    this.preferences = preferences;
    // A list may leave out the habits and the repeats of the days to come, and the scheduled date
    // of an entry that it has for its deadline; they are due all the same. An inactive date never
    // is.
    this.agenda =
        agenda
            .withHabitsOnEveryDay()
            .withEveryRepeat()
            .withScheduledBesideDeadline()
            .withoutInactive();
    List<ReminderPreferences> written = preferences.reminders();
    for (int i = 0; i < written.size(); i++) {
      switch (QueryParser.parse(written.get(i).query(), preferences.properties())) {
        case ParsedQuery.Valid(Query query) -> rules.add(new Rule(i, query, written.get(i)));
        case ParsedQuery.Invalid(QueryError error) ->
            problems.add(new ReminderSchedule.BadRule(i, error));
      }
    }
  }

  /**
   * Returns the reminders that fall due in an interval, the earliest first; those of the same time
   * in the order of the files, then of the text.
   *
   * @param files those that contribute to the agenda, in the order of the workspace
   * @param from included
   * @param to not included; there is no reminder if it is not after {@code from}
   */
  public ReminderSchedule between(List<FileOutline> files, LocalDateTime from, LocalDateTime to) {
    if (rules.isEmpty() || !from.isBefore(to)) {
      return new ReminderSchedule(List.of(), problems);
    }
    return new ReminderSchedule(new Search(List.copyOf(files), from, to).reminders(), problems);
  }

  /**
   * Returns the reminders that fell due while nobody looked, the latest first, {@code
   * notifications.missed_days} back at most: after a long absence, older reminders would hide the
   * ones that still matter, and the views show what is overdue anyway.
   *
   * @param lastSeen the end of the last interval that was looked at; without it nothing was missed
   * @param now not included: the schedule goes on from there
   * @param zone tells the local times of both
   */
  public ReminderSchedule missed(
      List<FileOutline> files, Optional<Instant> lastSeen, Instant now, ZoneId zone) {
    if (lastSeen.isEmpty()) {
      return new ReminderSchedule(List.of(), problems);
    }
    LocalDateTime to = LocalDateTime.ofInstant(now, zone);
    LocalDateTime from = LocalDateTime.ofInstant(lastSeen.get(), zone);
    LocalDateTime earliest = to.minusDays(preferences.notifications().missedDays());
    ReminderSchedule found = between(files, from.isBefore(earliest) ? earliest : from, to);
    // The sort is stable: what fell due together stays in the order of the files.
    return new ReminderSchedule(
        found.reminders().stream().sorted(Comparator.comparing(Reminder::due).reversed()).toList(),
        problems);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ReminderPlanner[rules=" + rules.size() + ", problems=" + problems.size() + "]";
  }

  /**
   * A rule whose query is valid.
   *
   * @param index its place in the preferences
   */
  private record Rule(int index, Query query, ReminderPreferences preferences) {
    private boolean announces(ReminderId.Kind kind) {
      return preferences
          .dates()
          .contains(
              switch (kind) {
                case SCHEDULED -> DateKind.SCHEDULED;
                case DEADLINE -> DateKind.DEADLINE;
                case TIMESTAMP -> DateKind.TIMESTAMP;
              });
    }

    /**
     * Returns what is subtracted from a date with a time or without; nothing stands for the date
     * itself.
     */
    private List<Optional<LeadTime>> leads(boolean wholeDay) {
      List<LeadTime> before = preferences.before();
      if (!wholeDay) {
        return before.isEmpty()
            ? List.of(Optional.empty())
            : before.stream().map(Optional::of).toList();
      }
      return Stream.concat(
              Stream.of(Optional.<LeadTime>empty()),
              before.stream().filter(ReminderPlanner::isWholeDays).map(Optional::of))
          .toList();
    }
  }

  /**
   * A date of an entry, whatever the rules.
   *
   * @param at at midnight if {@code wholeDay}
   */
  private record Dated(EntryInfo entry, ReminderId.Kind kind, LocalDateTime at, boolean wholeDay) {}

  /** Two reminders with the same key would say the same thing at the same time. */
  private record Key(Dated date, LocalDateTime due) {}

  private record Cause(int rule, Optional<LeadTime> lead) {}

  /** The computation of one interval. */
  private final class Search {
    private final List<FileOutline> files;
    private final LocalDateTime from;
    private final LocalDateTime to;
    private final TagGroups tags;
    private final Map<Days, List<Dated>> dates = new HashMap<>();
    private final Map<Key, Cause> found = new LinkedHashMap<>();

    private Search(List<FileOutline> files, LocalDateTime from, LocalDateTime to) {
      this.files = files;
      this.from = from;
      this.to = to;
      this.tags = TagGroups.of(files, preferences);
    }

    private List<Reminder> reminders() {
      for (Rule rule : rules) {
        Map<LocalDate, QueryMatcher> matchers = new HashMap<>();
        for (boolean wholeDay : new boolean[] {true, false}) {
          if (wholeDay && !rule.preferences().wholeDays()) {
            continue;
          }
          for (Optional<LeadTime> lead : rule.leads(wholeDay)) {
            long minutes = lead.map(ReminderPlanner::minutes).orElse(0L);
            for (Dated date : datesFrom(from.plusMinutes(minutes), to.plusMinutes(minutes))) {
              if (date.wholeDay() == wholeDay && rule.announces(date.kind())) {
                LocalDateTime at =
                    wholeDay ? date.at().with(rule.preferences().allDayAt()) : date.at();
                add(rule, matchers, date, at.minusMinutes(minutes), lead);
              }
            }
          }
        }
      }
      return sorted();
    }

    private void add(
        Rule rule,
        Map<LocalDate, QueryMatcher> matchers,
        Dated date,
        LocalDateTime due,
        Optional<LeadTime> lead) {
      if (due.isBefore(from) || !due.isBefore(to)) {
        return;
      }
      QueryMatcher matcher =
          matchers.computeIfAbsent(
              due.toLocalDate(), today -> new QueryMatcher(rule.query(), preferences, tags, today));
      if (matcher.test(date.entry())) {
        found.putIfAbsent(new Key(date, due), new Cause(rule.index(), lead));
      }
    }

    /** Returns every date that is in an interval, and some around it. */
    private List<Dated> datesFrom(LocalDateTime start, LocalDateTime end) {
      Days days = new Days(start.toLocalDate().minusDays(LATEST_DAY), end.toLocalDate());
      // Today is before the first day, as the agenda has no repeat of a planned date until today.
      return dates.computeIfAbsent(
          days,
          _ ->
              agenda.items(files, days.first(), days.last(), days.first().minusDays(1)).stream()
                  .flatMap(item -> dated(item).stream())
                  .toList());
    }

    private List<Reminder> sorted() {
      if (found.isEmpty()) {
        return List.of();
      }
      Map<OrgFile, Integer> ranks = new IdentityHashMap<>();
      files.forEach(file -> ranks.put(file.file(), ranks.size()));
      EntryIdentities names = new EntryIdentities(files, List.of());
      Stream<Reminder> reminders =
          found.entrySet().stream()
              .map(entry -> {
                Dated date = entry.getKey().date();
                Cause cause = entry.getValue();
                ReminderId id =
                    new ReminderId(
                        names.of(date.entry()),
                        date.kind(),
                        date.at(),
                        date.wholeDay(),
                        cause.rule(),
                        cause.lead());
                return new Reminder(date.entry(), id, entry.getKey().due());
              });
      return reminders
          .sorted(
              Comparator.comparing(Reminder::due)
                  .thenComparing(reminder -> ranks.get(reminder.entry().file()))
                  .thenComparing(reminder -> reminder.entry().entry().span().start())
                  .thenComparing(reminder -> reminder.id().kind())
                  .thenComparing(reminder -> reminder.id().occurrence())
                  .thenComparing(reminder -> reminder.id().wholeDay()))
          .toList();
    }
  }

  private static Optional<Dated> dated(AgendaItem item) {
    Optional<ReminderId.Kind> kind =
        switch (item.kind()) {
          case SCHEDULED -> Optional.of(ReminderId.Kind.SCHEDULED);
          case DEADLINE -> Optional.of(ReminderId.Kind.DEADLINE);
          case TIMESTAMP -> Optional.of(ReminderId.Kind.TIMESTAMP);
          case RANGE ->
              item.part().filter(part -> part.day() > 1).isPresent()
                  ? Optional.empty()
                  : Optional.of(ReminderId.Kind.TIMESTAMP);
          case SCHEDULED_REMINDER,
              DEADLINE_WARNING,
              DEADLINE_OVERDUE,
              INACTIVE,
              CLOSED,
              CLOCK,
              STATE,
              SEXP,
              NOTE,
              DIARY ->
              Optional.empty();
        };
    return kind.map(found -> {
      LocalDateTime midnight = item.day().orElseThrow().atStartOfDay();
      return new Dated(
          item.entry(),
          found,
          item.time().map(time -> midnight.plusMinutes(time.start().toMinutes())).orElse(midnight),
          item.time().isEmpty());
    });
  }

  private static boolean isWholeDays(LeadTime lead) {
    return switch (lead.unit()) {
      case DAY, WEEK -> true;
      case MINUTE, HOUR -> false;
    };
  }

  private static long minutes(LeadTime lead) {
    return switch (lead.unit()) {
      case MINUTE -> lead.amount();
      case HOUR -> lead.amount() * 60L;
      case DAY -> lead.amount() * 24 * 60L;
      case WEEK -> lead.amount() * 7 * 24 * 60L;
    };
  }
}
