package orgami.engine.view;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import orgami.engine.clock.ClockedTime;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.query.ComputedDays;
import orgami.engine.query.DateField;
import orgami.engine.query.DateTest;
import orgami.engine.query.Days;
import orgami.engine.query.GroupKey;
import orgami.engine.query.Grouping;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Projects;
import orgami.engine.query.Query;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.query.TagGroups;
import orgami.engine.report.Total;
import orgami.engine.view.BlockedTasks.Look;
import orgami.engine.view.ViewResult.Cell;
import orgami.engine.view.ViewResult.Column;
import orgami.engine.view.ViewResult.Group;
import orgami.engine.view.ViewResult.Row;

/**
 * Evaluates the views of the preferences (plan/CONFIG.md §7). Immutable, and a pure function of its
 * arguments: it may be used by several threads.
 *
 * <p>Archived and commented entries are in no view. A query block without {@code sort} is in the
 * order of {@code lists.default_sort}, else of the files, then of the text; an agenda block in the
 * order of the agenda.
 */
public final class ViewEvaluator {
  private final Preferences preferences;
  private final Projects projects;
  private final BlockedTasks blocked;
  private final AgendaPreferences agenda;
  private final List<TypedProperty> properties;
  private final AgendaSource source;

  /**
   * @param source gives the items of the blocks that have {@code agenda}
   */
  public ViewEvaluator(Preferences preferences, AgendaSource source) {
    this.preferences = preferences;
    this.projects = new Projects(preferences);
    this.blocked = new BlockedTasks(preferences);
    this.agenda = preferences.agenda();
    this.properties = preferences.properties();
    this.source = source;
  }

  /**
   * Evaluates a view.
   *
   * @param files those that contribute to lists, in the order of the workspace, which decides
   *     between rows that are equal otherwise; the caller leaves the others out
   */
  public ViewResult evaluate(ViewPreferences view, List<FileOutline> files, LocalDate today) {
    List<FileOutline> all = List.copyOf(files);
    TagGroups groups = TagGroups.of(all, preferences);
    return new ViewResult(
        view.name(),
        view.blocks().stream().map(block -> evaluate(block, all, groups, today)).toList());
  }

  private ViewResult.Block evaluate(
      ViewPreferences.Block block, List<FileOutline> files, TagGroups tags, LocalDate today) {
    List<ViewProblem> problems = new ArrayList<>();
    List<Column> columns = block.columns().stream().map(this::column).toList();
    Optional<Query> query = Optional.empty();
    if (!block.query().isEmpty() || block.agenda().isEmpty()) {
      switch (QueryParser.parse(block.query(), properties)) {
        case ParsedQuery.Valid(Query valid) -> query = Optional.of(valid);
        case ParsedQuery.Invalid(QueryError error) -> {
          problems.add(new ViewProblem.BadQuery(error));
          return empty(block, columns, problems);
        }
      }
    }
    if (query.filter(Projects::isAskedBy).isPresent()) {
      projects.error().ifPresent(error -> problems.add(new ViewProblem.BadProjects(error)));
      if (problems.isEmpty() && !projects.saysWhatIsNext()) {
        problems.add(new ViewProblem.NoNextAction());
      }
      if (!problems.isEmpty()) {
        return empty(block, columns, problems);
      }
    }
    Optional<ViewPeriod> period = block.period().flatMap(ViewPeriod::parse);
    if (block.period().isPresent() && period.isEmpty()) {
      // The totals of every entry would be taken for those of some days.
      problems.add(new ViewProblem.BadPeriod(block.period().get()));
      return empty(block, columns, problems);
    }
    Predicate<EntryInfo> matcher =
        query
            .<Predicate<EntryInfo>>map(valid -> new QueryMatcher(valid, preferences, tags, today))
            .orElse(entry -> true);
    if (period.isPresent()) {
      matcher = matcher.and(period.get().matcher(preferences, today));
    }
    Predicate<EntryInfo> listed = matcher;
    List<Row> rows =
        block
            .agenda()
            .map(span ->
                agendaRows(days(span, today, agenda.weekStart()), files, today, listed, columns))
            .orElseGet(() -> entryRows(files, listed, columns));
    ComputedDays computed = ComputedDays.of(preferences, today);
    for (String criterion : preferences.lists().sortOf(block).reversed()) {
      Optional<SortOrder> order = SortOrder.parse(criterion, properties, computed);
      if (order.isPresent()) {
        rows = order.get().sort(rows);
      } else {
        problems.addFirst(new ViewProblem.UnknownSort(criterion));
      }
    }
    Optional<Column> added =
        block.sumsClockedTime()
            ? block.sum().map(key -> new Column(key, key, TypedProperty.Type.DURATION))
            : block.sum().map(this::column);
    Optional<Column> sum = added.filter(column -> column.type().isSummable());
    if (sum.isEmpty()) {
      added.ifPresent(column -> problems.add(new ViewProblem.NotSummable(column.key())));
    }
    Optional<ClockedTime.Period> clocked =
        period.flatMap(some -> some.clocked(today, agenda.weekStart()));
    BiFunction<Column, List<Row>, Total> total =
        (column, some) -> {
          List<EntryInfo> entries = some.stream().map(Row::entry).toList();
          return block.sumsClockedTime()
              ? Total.ofMinutes(entry -> ClockedTime.of(entry, clocked), entries)
              : Total.of(column.key(), column.type(), entries);
        };
    List<Group> groups = new ArrayList<>();
    Grouping.group(rows, grouping(block.groupBy(), period, query, computed))
        .forEach((key, members) ->
            groups.add(new Group(key, members, sum.map(column -> total.apply(column, members)))));
    List<Row> all = rows;
    return new ViewResult.Block(
        block.title(),
        columns,
        groups,
        sum.map(column -> new ViewResult.Sum(column, total.apply(column, all))),
        period,
        problems);
  }

  private static ViewResult.Block empty(
      ViewPreferences.Block block, List<Column> columns, List<ViewProblem> problems) {
    return new ViewResult.Block(
        block.title(), columns, List.of(), Optional.empty(), Optional.empty(), problems);
  }

  private List<Row> entryRows(
      List<FileOutline> files, Predicate<EntryInfo> matcher, List<Column> columns) {
    List<Row> rows = new ArrayList<>();
    for (FileOutline file : files) {
      for (EntryInfo entry : file.entries()) {
        if (!entry.hidden() && matcher.test(entry)) {
          row(entry, Optional.empty(), columns).ifPresent(rows::add);
        }
      }
    }
    return rows;
  }

  private List<Row> agendaRows(
      Days days,
      List<FileOutline> files,
      LocalDate today,
      Predicate<EntryInfo> matcher,
      List<Column> columns) {
    return source.items(files, days.first(), days.last(), today).stream()
        .filter(item -> matcher.test(item.entry()))
        .flatMap(item -> row(item.entry(), Optional.of(item), columns).stream())
        .toList();
  }

  /** Returns nothing for a task that has to wait if the preferences leave those out. */
  private Optional<Row> row(EntryInfo entry, Optional<AgendaItem> item, List<Column> columns) {
    Look look = item.map(blocked::look).orElseGet(() -> blocked.look(entry));
    return look == Look.HIDDEN
        ? Optional.empty()
        : Optional.of(new Row(entry, item, cells(entry, columns), look == Look.DIMMED));
  }

  /** Returns the days that a block with {@code agenda} is about. */
  public static Days days(AgendaPreferences.Span span, LocalDate today, DayOfWeek weekStart) {
    return switch (span) {
      case AgendaPreferences.Days(int count) -> new Days(today, today.plusDays(count - 1L));
      case AgendaPreferences.NamedSpan named -> {
        LocalDate week = today.with(TemporalAdjusters.previousOrSame(weekStart));
        yield switch (named) {
          case DAY -> new Days(today, today);
          case WEEK -> new Days(week, week.plusDays(6));
          case FORTNIGHT -> new Days(week, week.plusDays(13));
          case MONTH ->
              new Days(YearMonth.from(today).atDay(1), YearMonth.from(today).atEndOfMonth());
          case YEAR -> new Days(today.withDayOfYear(1), today.withDayOfYear(today.lengthOfYear()));
        };
      }
    };
  }

  private Column column(String key) {
    String label =
        properties.stream()
            .filter(property -> property.key().equalsIgnoreCase(key))
            .findFirst()
            .map(TypedProperty::label)
            .orElse(key);
    return new Column(key, label, PropertyDefinition.declaredType(properties, key));
  }

  private static List<Cell> cells(EntryInfo entry, List<Column> columns) {
    return columns.stream().map(column -> cell(entry, column.key())).toList();
  }

  private static Cell cell(EntryInfo entry, String key) {
    Optional<String> text = entry.property(key).map(PropertyValue::text);
    return new Cell(
        text,
        text.filter(written -> !written.isEmpty())
            .flatMap(written -> PropertyDefinition.of(entry, key).parse(written)));
  }

  private static Function<Row, List<GroupKey>> grouping(
      ViewPreferences.GroupBy groupBy,
      Optional<ViewPeriod> period,
      Optional<Query> query,
      ComputedDays computed) {
    Grouping grouping =
        switch (groupBy) {
          case ViewPreferences.PropertyGroup(String key) -> Grouping.value(key);
          case ViewPreferences.NamedGroup named ->
              switch (named) {
                case DAY -> Grouping.day(dates(period, query), computed);
                case MONTH -> Grouping.month(dates(period, query), computed);
                case CATEGORY -> Grouping.CATEGORY;
                case KEYWORD -> Grouping.KEYWORD;
                case TAG -> Grouping.TAG;
                case PARENT -> Grouping.PARENT;
                case FILE -> Grouping.FILE;
                case NONE -> Grouping.NONE;
              };
        };
    return row -> {
      if (row.item().isPresent()) {
        GroupKey day =
            row.item()
                .get()
                .day()
                .<GroupKey>map(GroupKey.Day::new)
                .orElseGet(GroupKey.Missing::new);
        if (groupBy == ViewPreferences.NamedGroup.DAY) {
          return List.of(day);
        }
        if (groupBy == ViewPreferences.NamedGroup.MONTH) {
          return List.of(day.byMonth());
        }
      }
      return grouping.keys(row.entry());
    };
  }

  /**
   * Returns the dates that give the day of an entry, the first ones deciding: that of the period,
   * those that the query asks for, so that a list of deadlines is grouped by deadline, then the
   * scheduled date, the deadline and any other active timestamp.
   */
  private static List<DateField> dates(Optional<ViewPeriod> period, Optional<Query> query) {
    Set<DateField> fields = new LinkedHashSet<>();
    period.flatMap(ViewPeriod::field).ifPresent(fields::add);
    query.ifPresent(asked -> addDates(asked, fields));
    fields.addAll(List.of(DateField.SCHEDULED, DateField.DEADLINE, DateField.ACTIVE));
    return List.copyOf(fields);
  }

  private static void addDates(Query query, Set<DateField> fields) {
    switch (query) {
      case Query.And(List<Query> parts) -> parts.forEach(part -> addDates(part, fields));
      case Query.Or(List<Query> parts) -> parts.forEach(part -> addDates(part, fields));
      case Query.Dated(DateField field, DateTest test) -> {
        if (test != DateTest.Presence.NONE) {
          fields.add(field);
        }
      }
      default -> {}
    }
  }
}
