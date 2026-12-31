package orgami.app.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.Branch;
import orgami.app.model.ListItem.CellText;
import orgami.app.model.ListItem.Column;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.Notice;
import orgami.app.model.ListItem.PriorityLabel;
import orgami.app.model.ListItem.TagMark;
import orgami.app.model.ListItem.TotalRow;
import orgami.app.theme.Tint;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.ListPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.GroupKey;
import orgami.engine.report.DurationStyle;
import orgami.engine.report.Total;
import orgami.engine.settings.PriorityRange;
import orgami.engine.settings.TodoKeywords;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.ViewProblem;
import orgami.engine.view.ViewResult;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Turns the result of a view into the lines of a list: the texts, the colours of the preferences
 * and the words for dates. It adds no rule of its own to what the engine found. Immutable; for the
 * background only, as it reads the markup of every title.
 */
public final class ViewRows {
  private final Map<String, String> tagColors;
  private final ListPreferences lists;
  private final int soonDays;
  private final Messages messages;
  private final LocalDate today;
  private final DateWords words;
  private final DayOfWeek weekStart;
  private final PropertyWords properties;

  /** For a list, whose rows show what the preferences say. */
  public ViewRows(Preferences preferences, Messages messages, LocalDate today) {
    this(preferences, preferences.lists(), messages, today);
  }

  private ViewRows(
      Preferences preferences, ListPreferences lists, Messages messages, LocalDate today) {
    this.lists = lists;
    this.tagColors = preferences.tags().colors();
    this.soonDays = preferences.lists().soonDays(preferences.agenda());
    this.messages = messages;
    this.today = today;
    this.words = new DateWords(messages, today);
    this.weekStart = preferences.agenda().weekStart();
    this.properties = new PropertyWords(messages, words, DurationStyle.of(preferences));
  }

  /**
   * For the calendar and the pages of the journal, which have a look of their own: what a row of a
   * list leaves out is in these.
   */
  public static ViewRows whole(Preferences preferences, Messages messages, LocalDate today) {
    return new ViewRows(preferences, ListPreferences.DEFAULTS, messages, today);
  }

  /** Returns the lines of a result. Not on the JavaFX Application Thread. */
  public AgendaList of(ViewResult result) {
    Background.requireBackground();
    List<ListItem> items = new ArrayList<>();
    for (int i = 0; i < result.blocks().size(); i++) {
      add(i, result.blocks().get(i), result.blocks().size() > 1, items);
    }
    return new AgendaList(items);
  }

  private void add(int number, ViewResult.Block block, boolean oneOfSeveral, List<ListItem> items) {
    List<Column> columns = block.columns().stream().map(ViewRows::column).toList();
    Optional<PeriodMark> period =
        block.period().map(some -> PeriodMark.of(some, messages, today, weekStart));
    // Between two blocks there is always a title, if only an empty line.
    if (!block.title().isEmpty() || !columns.isEmpty() || oneOfSeveral || period.isPresent()) {
      items.add(new BlockTitle(number, block.title(), columns, period));
    }
    for (ViewProblem problem : block.problems()) {
      items.add(new Notice(number, Notice.Kind.PROBLEM, text(problem)));
    }
    // A view of one empty block is an empty list, which has its own message. With a period it is
    // not: another one can be chosen in the title.
    if (block.groups().isEmpty()
        && block.problems().isEmpty()
        && (oneOfSeveral || period.isPresent())) {
      items.add(new Notice(number, Notice.Kind.EMPTY, messages.text("list.block.empty")));
    }
    boolean byCategory = isByCategory(block);
    OptionalInt added = added(block);
    for (ViewResult.Group group : block.groups()) {
      if (!(group.key() instanceof GroupKey.Everything)) {
        items.add(
            new GroupTitle(
                number,
                name(group.key(), block),
                group.rows().size(),
                messages.count("count.entries", group.rows().size()),
                group.total().map(properties::text),
                added,
                group.key() instanceof GroupKey.Day(LocalDate day)
                    ? Optional.of(day)
                    : Optional.empty()));
      }
      for (ViewResult.Row row : group.rows()) {
        items.add(row(row, block.columns(), columns, group.key(), !byCategory));
      }
    }
    block
        .sum()
        .ifPresent(sum ->
            items.add(
                new TotalRow(
                    number,
                    messages.text("list.total", BlockReport.label(sum, messages)),
                    properties.text(sum.total()),
                    leftOut(sum.total()),
                    added)));
  }

  /** Returns the row of an entry in the hierarchy of its file, where Org makes none pale. */
  EntryRow outlined(EntryInfo entry, Branch branch) {
    return row(
        entry,
        Optional.empty(),
        dates(entry, Optional.empty(), Optional.empty()),
        Optional.empty(),
        List.of(),
        Optional.of(branch),
        Optional.empty(),
        false);
  }

  // --- Rows ------------------------------------------------------------------

  private EntryRow row(
      ViewResult.Row row,
      List<ViewResult.Column> shown,
      List<Column> columns,
      GroupKey group,
      boolean withCategory) {
    EntryInfo entry = row.entry();
    List<CellText> cells = new ArrayList<>();
    for (int i = 0; i < columns.size(); i++) {
      cells.add(properties.cell(shown.get(i), columns.get(i), row.cells().get(i)));
    }
    return row(
        entry,
        withCategory && lists.showCategory() ? Optional.of(entry.category()) : Optional.empty(),
        dates(
            entry,
            row.item(),
            group instanceof GroupKey.Day(LocalDate day) ? Optional.of(day) : Optional.empty()),
        row.item()
            .flatMap(AgendaItem::habit)
            .filter(_ -> lists.habitGraph())
            .map(graph -> HabitMark.of(graph, messages)),
        cells,
        Optional.empty(),
        row.item().flatMap(AgendaItem::text),
        row.blocked());
  }

  /**
   * @param text what the agenda shows instead of the title, for a line of the diary
   */
  private EntryRow row(
      EntryInfo entry,
      Optional<String> category,
      List<DateMark> dates,
      Optional<HabitMark> habit,
      List<CellText> cells,
      Optional<Branch> branch,
      Optional<String> text,
      boolean blocked) {
    List<TitleRun> title =
        text.map(TitleRuns::of)
            .filter(runs -> !runs.isEmpty())
            .orElseGet(() -> TitleRuns.of(entry));
    if (title.isEmpty()) {
      title =
          List.of(new TitleRun(messages.text("list.untitled"), Set.of(TitleRun.Style.ANNOTATION)));
    }
    return new EntryRow(
        entry,
        entry.keyword().map(word -> keyword(entry, word)),
        priority(entry).filter(_ -> lists.showPriority()),
        title,
        TitleRuns.plain(title),
        tags(entry).map(this::tag).toList(),
        category,
        dates,
        habit,
        cells,
        branch,
        blocked);
  }

  private Stream<String> tags(EntryInfo entry) {
    return switch (lists.tags()) {
      case NONE -> Stream.empty();
      case OWN -> entry.ownTags().stream();
      case ALL ->
          Stream.concat(entry.ownTags().stream(), entry.inheritedTags().stream()).distinct();
    };
  }

  public TagMark tag(String name) {
    return new TagMark(name, Tint.of(Optional.ofNullable(tagColors.get(name)), Tint.NEUTRAL));
  }

  /** The colour comes from the settings of the file, which may declare its own keywords. */
  public static KeywordMark keyword(EntryInfo entry, String word) {
    TodoKeywords keywords = entry.file().settings().keywords();
    boolean done = keywords.isDone(word);
    return new KeywordMark(
        word,
        Tint.of(keywords.settings(word).color(), done ? Tint.DONE : Tint.OPEN),
        done,
        keywords.settings(word).key());
  }

  public static Optional<PriorityLabel> priority(EntryInfo entry) {
    PriorityRange range = entry.file().settings().priorities();
    return entry
        .entry()
        .headline()
        .priority()
        .map(cookie -> new Span(cookie.start() + 2, cookie.end() - 1))
        .map(entry.file().document().source()::text)
        .map(text -> new PriorityLabel(text, PriorityRange.read(text) <= range.highest()));
  }

  private static boolean isDone(EntryInfo entry) {
    return entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
  }

  // --- Dates -----------------------------------------------------------------

  /** Returns a date of the planning line, if the entry has it. */
  public Optional<DateMark> date(EntryInfo entry, DateMark.Kind kind) {
    PlanningKeyword keyword =
        switch (kind) {
          case SCHEDULED -> PlanningKeyword.SCHEDULED;
          case DEADLINE -> PlanningKeyword.DEADLINE;
          case CLOSED -> PlanningKeyword.CLOSED;
          case OTHER -> throw new IllegalArgumentException("not of the planning line");
        };
    String key =
        switch (keyword) {
          case SCHEDULED -> "date.scheduled";
          case DEADLINE -> "date.deadline";
          case CLOSED -> "date.closed";
        };
    return planned(entry, keyword).map(stamp -> mark(kind, key, stamp, entry, Optional.empty()));
  }

  /**
   * @param reason what the agenda lists the entry for, if it is a line of the agenda
   * @param shown the day that the title of the group gives, not repeated in the rows
   */
  private List<DateMark> dates(
      EntryInfo entry, Optional<AgendaItem> reason, Optional<LocalDate> shown) {
    List<DateMark> marks = new ArrayList<>();
    if (lists.dates().contains(ListPreferences.Date.SCHEDULED)) {
      computed(reason, AgendaItem.Kind.SCHEDULED, "date.scheduled", shown)
          .or(() ->
              planned(entry, PlanningKeyword.SCHEDULED)
                  .map(stamp ->
                      mark(DateMark.Kind.SCHEDULED, "date.scheduled", stamp, entry, shown)))
          .ifPresent(marks::add);
    }
    if (lists.dates().contains(ListPreferences.Date.DEADLINE)) {
      computed(reason, AgendaItem.Kind.DEADLINE, "date.deadline", shown)
          .or(() ->
              planned(entry, PlanningKeyword.DEADLINE)
                  .map(stamp -> mark(DateMark.Kind.DEADLINE, "date.deadline", stamp, entry, shown)))
          .ifPresent(marks::add);
    }
    boolean closed = lists.dates().contains(ListPreferences.Date.CLOSED);
    Optional<DateMark> listed =
        reason
            .flatMap(item -> listed(item, shown))
            .filter(mark -> closed || mark.kind() != DateMark.Kind.CLOSED);
    if (listed.isPresent()) {
      marks.add(listed.get());
    } else if (marks.isEmpty() && closed) {
      planned(entry, PlanningKeyword.CLOSED)
          .map(stamp -> mark(DateMark.Kind.CLOSED, "date.closed", stamp, entry, shown))
          .ifPresent(marks::add);
    }
    return marks;
  }

  /** The planned date that a line of the agenda is there for, if an expression gives it. */
  private Optional<DateMark> computed(
      Optional<AgendaItem> reason, AgendaItem.Kind kind, String key, Optional<LocalDate> shown) {
    return reason
        .filter(item -> item.kind() == kind && item.isComputed())
        .map(item ->
            mark(
                kind == AgendaItem.Kind.DEADLINE ? DateMark.Kind.DEADLINE : DateMark.Kind.SCHEDULED,
                key,
                item.day().orElseThrow(),
                item.time().map(when -> words.time(when.start(), Optional.empty())),
                item.time().map(when -> words.time(when.start(), when.end())),
                DateMark.Tone.NORMAL,
                shown));
  }

  /** What the agenda lists for another reason than a planned date. */
  private Optional<DateMark> listed(AgendaItem item, Optional<LocalDate> shown) {
    if (item.kind() == AgendaItem.Kind.DIARY) {
      // Only Emacs knows its days.
      String text = messages.text("date.expression");
      return Optional.of(
          new DateMark(
              DateMark.Kind.OTHER,
              DateMark.Tone.NORMAL,
              text,
              messages.text("date.timestamp", text)));
    }
    String key =
        switch (item.kind()) {
          case TIMESTAMP, SEXP -> "date.timestamp";
          case RANGE -> "date.range";
          case INACTIVE -> item.date().isPresent() ? "date.timestamp" : "date.range";
          case CLOSED -> "date.closed";
          case CLOCK -> "date.clock";
          case STATE -> "date.state";
          case NOTE -> "date.note";
          // The planned dates are shown from the entry.
          case SCHEDULED, SCHEDULED_REMINDER, DEADLINE, DEADLINE_WARNING, DEADLINE_OVERDUE, DIARY ->
              null;
        };
    if (key == null || item.day().isEmpty()) {
      return Optional.empty();
    }
    Optional<String> time = item.time().map(when -> words.time(when.start(), when.end()));
    DateMark mark =
        mark(
            item.kind() == AgendaItem.Kind.CLOSED ? DateMark.Kind.CLOSED : DateMark.Kind.OTHER,
            key,
            item.day().get(),
            item.time().map(when -> words.time(when.start(), Optional.empty())),
            time,
            DateMark.Tone.NORMAL,
            shown);
    if (item.kind() == AgendaItem.Kind.NOTE && !shown.equals(item.day())) {
      // Nothing else says to the eye that the entry has no date.
      return Optional.of(
          new DateMark(
              mark.kind(),
              mark.tone(),
              messages.text("date.note.on", mark.text()),
              mark.description()));
    }
    boolean movable =
        !item.isComputed()
            && (item.kind() == AgendaItem.Kind.TIMESTAMP || item.kind() == AgendaItem.Kind.RANGE);
    int start = item.entry().entry().span().start();
    return Optional.of(
        movable
            ? new DateMark(
                mark.kind(),
                mark.tone(),
                mark.text(),
                mark.description(),
                Optional.of(new Span(item.span().start() - start, item.span().end() - start)))
            : mark);
  }

  private static Optional<OrgTimestamp> planned(EntryInfo entry, PlanningKeyword keyword) {
    // As the agenda reads the line: what it does not see would be shown and never listed.
    return entry
        .entry()
        .planning()
        .flatMap(line -> line.agendaPair(keyword))
        .flatMap(pair -> pair.timestamp())
        .map(node -> node.value());
  }

  private DateMark mark(
      DateMark.Kind kind,
      String key,
      OrgTimestamp timestamp,
      EntryInfo entry,
      Optional<LocalDate> shown) {
    DateStamp stamp;
    switch (timestamp) {
      case DateStamp single -> stamp = single;
      case DateRange range -> stamp = range.start();
      case DiarySexp _ -> {
        // Only Emacs knows its days.
        String text = messages.text("date.expression");
        return new DateMark(kind, DateMark.Tone.NORMAL, text, messages.text(key, text));
      }
    }
    Optional<LocalDate> date = stamp.date().toLocalDate();
    if (date.isEmpty()) {
      return new DateMark(
          kind, DateMark.Tone.NORMAL, stamp.format(), messages.text(key, stamp.format()));
    }
    Optional<String> start = stamp.start().map(time -> words.time(time, Optional.empty()));
    Optional<String> whole = stamp.start().map(time -> words.time(time, stamp.end()));
    return mark(kind, key, date.get(), start, whole, tone(kind, date.get(), entry), shown);
  }

  private DateMark mark(
      DateMark.Kind kind,
      String key,
      LocalDate day,
      Optional<String> start,
      Optional<String> whole,
      DateMark.Tone tone,
      Optional<LocalDate> shown) {
    String relative = words.relative(day);
    String text;
    if (shown.filter(day::equals).isPresent()) {
      text = whole.orElseGet(() -> messages.text(key + ".short"));
    } else {
      // A year and a time together are longer than the column, and a time that far says little.
      text =
          day.getYear() == today.getYear() || Math.abs(day.toEpochDay() - today.toEpochDay()) < 7
              ? start.map(time -> messages.text("date.with-time", relative, time)).orElse(relative)
              : relative;
    }
    String full = words.full(day);
    String description =
        messages.text(
            key, whole.map(time -> messages.text("date.with-time", full, time)).orElse(full));
    return new DateMark(
        kind,
        tone,
        text,
        // Its colour says it to the eye.
        tone == DateMark.Tone.OVERDUE ? messages.text("date.overdue", description) : description);
  }

  private DateMark.Tone tone(DateMark.Kind kind, LocalDate day, EntryInfo entry) {
    if (kind == DateMark.Kind.CLOSED || isDone(entry)) {
      return DateMark.Tone.NORMAL;
    }
    if (day.isBefore(today)) {
      return kind == DateMark.Kind.DEADLINE ? DateMark.Tone.OVERDUE : DateMark.Tone.LATE;
    }
    return kind == DateMark.Kind.DEADLINE && !day.isAfter(today.plusDays(soonDays))
        ? DateMark.Tone.SOON
        : DateMark.Tone.NORMAL;
  }

  // --- Groups and values -----------------------------------------------------

  private String name(GroupKey key, ViewResult.Block block) {
    return switch (key) {
      case GroupKey.Everything _ -> "";
      case GroupKey.Day(LocalDate day) -> words.title(day);
      case GroupKey.Month(var month) -> words.month(month);
      case GroupKey.Value(TypedValue value) -> properties.text(value);
      case GroupKey.Named(String name) -> name;
      case GroupKey.InFile(var path) -> path.getFileName().toString();
      case GroupKey.Under(EntryInfo parent) -> TitleRuns.plain(TitleRuns.of(parent));
      case GroupKey.Missing _ -> messages.text(missing(block));
    };
  }

  /** The key does not say what is missing; the other groups of the block do. */
  static String missing(ViewResult.Block block) {
    if (block.groups().isEmpty()) {
      return "group.missing.other";
    }
    return switch (block.groups().getFirst().key()) {
      case GroupKey.Day _, GroupKey.Month _ -> "group.missing.date";
      case GroupKey.Under _ -> "group.missing.parent";
      default -> "group.missing.other";
    };
  }

  /** Whether the title of every group is the category of its rows. */
  private static boolean isByCategory(ViewResult.Block block) {
    return block.groups().stream()
        .allMatch(group ->
            group.key() instanceof GroupKey.Named(String name)
                && group.rows().stream().allMatch(row -> row.entry().category().equals(name)));
  }

  private static Column column(ViewResult.Column column) {
    return new Column(column.key(), column.label(), column.type().isSummable());
  }

  /** Returns the column whose values the block adds up, if it shows them. */
  private static OptionalInt added(ViewResult.Block block) {
    return IntStream.range(0, block.columns().size())
        .filter(i ->
            block
                .sum()
                .filter(sum -> sum.property().key().equalsIgnoreCase(block.columns().get(i).key()))
                .isPresent())
        .findFirst();
  }

  private String leftOut(Total total) {
    List<String> parts = new ArrayList<>();
    if (total.missing() > 0) {
      parts.add(messages.count("list.total.missing", total.missing()));
    }
    if (!total.invalid().isEmpty()) {
      parts.add(messages.count("list.total.invalid", total.invalid().size()));
    }
    return String.join(", ", parts);
  }

  private String text(ViewProblem problem) {
    return switch (problem) {
      case ViewProblem.BadQuery(var error) ->
          messages.text(
              "view.problem.query", messages.text(error.kind().key()), error.offset() + 1);
      case ViewProblem.BadProjects(var error) ->
          messages.text(
              "view.problem.projects", messages.text(error.kind().key()), error.offset() + 1);
      case ViewProblem.NoNextAction _ -> messages.text("view.problem.next-action");
      case ViewProblem.BadPeriod(String period) -> messages.text("view.problem.period", period);
      case ViewProblem.UnknownSort(String criterion) ->
          messages.text("view.problem.sort", criterion);
      case ViewProblem.NotSummable(String property) -> messages.text("view.problem.sum", property);
    };
  }
}
