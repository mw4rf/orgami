package orgami.engine.preferences;

import java.nio.file.FileSystems;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IllformedLocaleException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.calendars.Address;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.preferences.AgendaPreferences.DimBlocked;
import orgami.engine.preferences.AgendaPreferences.FutureRepeats;
import orgami.engine.preferences.AgendaPreferences.LastDays;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.AgendaPreferences.NamedWarning;
import orgami.engine.preferences.AgendaPreferences.ScheduledBesideDeadline;
import orgami.engine.preferences.AgendaPreferences.WarningIfScheduled;
import orgami.engine.preferences.CapturePreferences.DateChoice;
import orgami.engine.preferences.CapturePreferences.Position;
import orgami.engine.preferences.CapturePreferences.Target;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.LogPreferences.ClockDrawer;
import orgami.engine.preferences.PriorityPreferences.Priority;
import orgami.engine.preferences.ReminderPreferences.LeadTime;
import orgami.engine.preferences.StartupPreferences.Folding;
import orgami.engine.preferences.TodoPreferences.Keyword;
import orgami.engine.preferences.TodoPreferences.RepeatToState;
import orgami.engine.preferences.TodoPreferences.Sequence;
import orgami.engine.preferences.TodoPreferences.SequenceType;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.QueryParser;
import orgami.engine.toml.TomlNode;

/**
 * Builds {@link Preferences} from the tables of the file, one method per section, in the order of
 * plan/CONFIG.md.
 *
 * <p>An error is a value that cannot be represented, or that would make orgami write something else
 * than what it says. Everything that can be applied as it stands is at most a warning, since an
 * error sets the whole file aside.
 */
final class PreferencesDecoder {
  private static final TextRule DAY_NAME = dayName();

  private static TextRule dayName() {
    List<String> names =
        Stream.of(DayOfWeek.values()).map(day -> day.name().toLowerCase(Locale.ROOT)).toList();
    return new TextRule(TableReader.oneOf(names), names::contains);
  }

  /** Of a key that is read so that a file with it is right, and that nothing follows yet. */
  private final Problems problems;

  PreferencesDecoder(Problems problems) {
    this.problems = problems;
  }

  Preferences decode(TomlNode.Table table) {
    TableReader root = new TableReader(PreferencePath.ROOT, table, problems);
    TodoPreferences todo = todo(section(root, "todo"));
    List<TypedProperty> properties = properties(root);
    List<ViewPreferences> views = views(root, properties);
    Preferences preferences =
        new Preferences(
            workspace(section(root, "workspace")),
            todo,
            checkboxes(section(root, "checkboxes")),
            tags(section(root, "tags")),
            priorities(section(root, "priorities")),
            log(section(root, "log")),
            clock(section(root, "clock"), todo),
            format(section(root, "format")),
            durations(section(root, "durations")),
            ids(section(root, "ids")),
            startup(section(root, "startup")),
            dates(section(root, "dates")),
            properties,
            agenda(section(root, "agenda")),
            views,
            lists(section(root, "lists")),
            search(section(root, "search"), properties),
            commandPalette(section(root, "command_palette")),
            edit(section(root, "edit")),
            projects(section(root, "projects")),
            capture(section(root, "capture"), todo),
            refile(section(root, "refile")),
            archive(section(root, "archive")),
            attach(section(root, "attach")),
            notes(section(root, "notes"), properties),
            links(section(root, "links")),
            root.tables("reminder", List.of(), this::reminder),
            notifications(section(root, "notifications")),
            menuBar(section(root, "menu_bar"), views),
            git(section(root, "git")),
            history(section(root, "history")),
            ical(section(root, "ical")),
            report(section(root, "report")),
            calendar(section(root, "calendar")),
            safety(section(root, "safety")),
            emacs(section(root, "emacs")),
            userInterface(section(root, "ui"), properties),
            editor(section(root, "editor")),
            diagnostics(section(root, "diagnostics")),
            root.textByKey("shortcuts", TextRule.NOT_BLANK, TextRule.ANY));
    sections.forEach(TableReader::reportUnknownKeys);
    root.reportUnknownKeys();
    return preferences;
  }

  private final List<TableReader> sections = new ArrayList<>();

  private TableReader section(TableReader parent, String key) {
    TableReader section = parent.table(key);
    sections.add(section);
    return section;
  }

  private static WorkspacePreferences workspace(TableReader in) {
    WorkspacePreferences defaults = WorkspacePreferences.DEFAULTS;
    in.checkNotEmpty("roots");
    in.errorItems("roots", PreferencesDecoder::rootProblem);
    for (String key : List.of("include", "exclude", "archives")) {
      in.errorItems(key, PreferencesDecoder::globProblem);
    }
    return new WorkspacePreferences(
        in.texts("roots", defaults.roots(), TextRule.NOT_BLANK),
        in.texts("include", defaults.include(), TextRule.NOT_BLANK),
        in.texts("exclude", defaults.exclude(), TextRule.NOT_BLANK),
        in.texts("archives", defaults.archives(), TextRule.NOT_BLANK),
        in.whole("max_file_size_kb", defaults.maxFileSizeKb(), 1, Integer.MAX_VALUE),
        in.flag("watch", defaults.watch()),
        in.whole("poll_seconds", defaults.pollSeconds(), 1, 60),
        in.whole("verify_minutes", defaults.verifyMinutes(), 1, 60),
        in.tables(
            "area",
            defaults.areas(),
            area -> {
              area.errorItems("paths", PreferencesDecoder::globProblem);
              return new WorkspacePreferences.Area(
                  area.required("name", TextRule.NOT_BLANK),
                  area.requiredTexts("paths", TextRule.NOT_BLANK),
                  area.flag("agenda", true));
            }));
  }

  /** A relative root would depend on the directory in which the application starts. */
  private static Optional<Phrase> rootProblem(String root) {
    boolean absolute;
    try {
      absolute = root.equals("~") || root.startsWith("~/") || Path.of(root).isAbsolute();
    } catch (InvalidPathException e) {
      absolute = false;
    }
    return absolute
        ? Optional.empty()
        : Optional.of(
            Phrase.of(
                Kind.EXPECTED_FOUND,
                Phrase.of(Kind.ABSOLUTE_PATH),
                Phrase.of(Kind.FOUND_TEXT, Phrase.quoted(root))));
  }

  /** The store reads patterns the same way, but refuses the workspace without saying where. */
  private static Optional<Phrase> globProblem(String pattern) {
    try {
      FileSystems.getDefault().getPathMatcher("glob:" + pattern);
      return Optional.empty();
    } catch (IllegalArgumentException e) {
      return Optional.of(Phrase.of(Kind.NO_GLOB, Phrase.quoted(pattern)));
    }
  }

  private static DiagnosticPreferences diagnostics(TableReader in) {
    DiagnosticPreferences defaults = DiagnosticPreferences.DEFAULTS;
    List<String> kinds = Stream.of(Diagnostic.Kind.values()).map(Diagnostic.Kind::word).toList();
    in.warnItems(
        "off",
        word ->
            kinds.contains(word)
                ? Optional.empty()
                : Optional.of(Phrase.of(Kind.NO_SUCH_DIAGNOSTIC, Phrase.quoted(word))));
    return new DiagnosticPreferences(
        in.texts("not_keywords", defaults.notKeywords(), TextRule.KEYWORD),
        in.texts("off", defaults.off(), TextRule.ANY));
  }

  private TodoPreferences todo(TableReader in) {
    in.checkNotEmpty("sequence");
    Set<String> declared = new HashSet<>();
    List<Sequence> sequences =
        in.tables(
            "sequence", TodoPreferences.DEFAULTS.sequences(), item -> sequence(item, declared));

    Map<String, Keyword> keywords = new LinkedHashMap<>();
    Map<String, String> selectionKeys = new LinkedHashMap<>();
    TableReader tables = in.table("keyword");
    Set<String> words = words(sequences);
    for (String word : tables.keys(TextRule.KEYWORD)) {
      TableReader table = section(tables, word);
      Keyword keyword = keyword(table);
      keywords.put(word, keyword);
      if (TextRule.KEYWORD.accepts().test(word) && !words.contains(word)) {
        tables.warning(word, Phrase.of(Kind.NO_SEQUENCE_HAS_KEYWORD));
      }
      warnReusedKey(table, "key", keyword.key(), word, selectionKeys);
    }
    return new TodoPreferences(
        sequences,
        keywords,
        in.flag("enforce_dependencies", false),
        in.flag("enforce_checkbox_dependencies", false),
        repeatToState(in, words));
  }

  /** A word that no sequence has may be one of a file with keywords of its own. */
  private static RepeatToState repeatToState(TableReader in, Set<String> words) {
    String key = "repeat_to_state";
    return in.textOrNone(key, Optional.empty(), TextRule.KEYWORD)
        .<RepeatToState>map(word -> {
          if (word.equals(RepeatToState.Previous.WORD)) {
            return new RepeatToState.Previous();
          }
          if (!words.contains(word)) {
            in.warning(key, Phrase.of(Kind.NO_SEQUENCE_HAS_KEYWORD));
          }
          return new RepeatToState.Named(word);
        })
        .orElseGet(RepeatToState.First::new);
  }

  private static Set<String> words(List<Sequence> sequences) {
    return sequences.stream()
        .flatMap(sequence -> Stream.concat(sequence.active().stream(), sequence.done().stream()))
        .collect(Collectors.toSet());
  }

  /**
   * @param declared the keywords read so far, completed here
   */
  private static Sequence sequence(TableReader in, Set<String> declared) {
    SequenceType type = in.word("type", SequenceType.SEQUENCE, SequenceType.values());
    List<String> active = in.texts("active", List.of(), TextRule.KEYWORD);
    List<String> done = in.requiredTexts("done", TextRule.KEYWORD);
    for (String key : List.of("active", "done")) {
      for (String word : key.equals("active") ? active : done) {
        if (!declared.add(word)) {
          in.error(key, Phrase.of(Kind.KEYWORD_TWICE, Phrase.quoted(word)));
        }
      }
    }
    return new Sequence(type, active, done);
  }

  private static Keyword keyword(TableReader in) {
    Keyword defaults = Keyword.DEFAULTS;
    return new Keyword(
        in.text("key", TextRule.SELECTION_KEY),
        in.text("color", TextRule.NOT_BLANK),
        in.word("log_enter", defaults.logEnter(), LogMode.values()),
        in.word("log_leave", defaults.logLeave(), LogMode.values()),
        in.texts("requires", defaults.requires(), TextRule.PROPERTY));
  }

  /**
   * @param owners who has each selection key so far, completed here
   */
  private static void warnReusedKey(
      TableReader in,
      String field,
      Optional<String> key,
      String owner,
      Map<String, String> owners) {
    key.map(text -> owners.putIfAbsent(text, owner))
        .ifPresent(
            first -> in.warning(field, Phrase.of(Kind.SELECTION_KEY_TAKEN, Phrase.quoted(first))));
  }

  private static CheckboxPreferences checkboxes(TableReader in) {
    return new CheckboxPreferences(
        in.flag("hierarchical", CheckboxPreferences.DEFAULTS.hierarchical()));
  }

  private static TagPreferences tags(TableReader in) {
    TagPreferences defaults = TagPreferences.DEFAULTS;
    Map<String, String> keys = in.textByKey("key", TextRule.TAG, TextRule.SELECTION_KEY);
    Map<String, String> owners = new LinkedHashMap<>();
    TableReader keyTable = in.table("key");
    keys.forEach((tag, key) -> warnReusedKey(keyTable, tag, Optional.of(key), tag, owners));
    List<TagPreferences.Group> groups =
        in.tables(
            "group",
            defaults.groups(),
            group ->
                new TagPreferences.Group(
                    group.flag("exclusive", true),
                    group.text("parent", TextRule.TAG),
                    group.requiredTexts("tags", TextRule.TAG)));
    Map<String, Set<String>> families = new LinkedHashMap<>();
    for (TagPreferences.Group group : groups) {
      group
          .parent()
          .ifPresent(parent ->
              families.computeIfAbsent(parent, _ -> new LinkedHashSet<>()).addAll(group.tags()));
    }
    for (String parent : TagFamilies.endless(families)) {
      in.warning("group", Phrase.of(Kind.GROUP_CONTAINS_ITSELF, Phrase.quoted(parent)));
    }
    return new TagPreferences(
        in.texts("persistent", defaults.persistent(), TextRule.TAG),
        in.flag("inherit", defaults.inherit()),
        in.texts("exclude_from_inheritance", defaults.excludeFromInheritance(), TextRule.TAG),
        in.whole("column", defaults.column(), Integer.MIN_VALUE, Integer.MAX_VALUE),
        groups,
        in.flag("group_search", defaults.groupSearch()),
        keys,
        in.textByKey("color", TextRule.TAG, TextRule.NOT_BLANK));
  }

  private static PriorityPreferences priorities(TableReader in) {
    PriorityPreferences defaults = PriorityPreferences.DEFAULTS;
    PriorityPreferences read =
        new PriorityPreferences(
            priority(in, "highest", defaults.highest()),
            priority(in, "lowest", defaults.lowest()),
            priority(in, "default", defaults.standard()));
    int highest = read.highest().value();
    int lowest = read.lowest().value();
    int standard = read.standard().value();
    if (read.highest().isLetter() != read.lowest().isLetter()
        || read.highest().isLetter() != read.standard().isLetter()) {
      in.error(Phrase.of(Kind.PRIORITIES_MIXED));
    } else if (highest >= lowest) {
      in.error("highest", Phrase.of(Kind.PRIORITY_NOT_BEFORE, read.highest(), read.lowest()));
    } else if (standard < highest || standard > lowest) {
      in.error(
          "default",
          Phrase.of(Kind.PRIORITY_NOT_BETWEEN, read.standard(), read.highest(), read.lowest()));
    }
    return read;
  }

  private static Priority priority(TableReader in, String key, Priority fallback) {
    return in.text(key, TextRule.PRIORITY)
        .map(text ->
            new Priority(
                Character.isDigit(text.charAt(0)) ? Integer.parseInt(text) : text.charAt(0)))
        .orElse(fallback);
  }

  private static LogPreferences log(TableReader in) {
    LogPreferences defaults = LogPreferences.DEFAULTS;
    return new LogPreferences(
        in.word("done", defaults.done(), LogMode.values()),
        in.textOrNone("into_drawer", defaults.intoDrawer(), TextRule.DRAWER),
        in.word("reschedule", defaults.reschedule(), LogMode.values()),
        in.word("redeadline", defaults.redeadline(), LogMode.values()),
        in.word("repeat", defaults.repeat(), LogMode.values()),
        in.flag("states_order_reversed", defaults.statesOrderReversed()),
        clockDrawer(in),
        in.word("refile", defaults.refile(), LogMode.values()),
        in.flag("clock_out_note", defaults.clockOutNote()),
        in.flag("done_with_time", defaults.doneWithTime()),
        in.flag("keep_closed", defaults.keepClosed()));
  }

  private static ClockDrawer clockDrawer(TableReader in) {
    String key = "clock_into_drawer";
    if (!in.has(key)) {
      return LogPreferences.DEFAULTS.clockIntoDrawer();
    }
    if (in.isFlag(key)) {
      return in.flag(key, true) ? new ClockDrawer.SameAsLog() : new ClockDrawer.Body();
    }
    if (in.isNumber(key)) {
      return new ClockDrawer.FromLine(in.whole(key, 1, 1, Integer.MAX_VALUE));
    }
    TextRule rule =
        new TextRule(
            Phrase.of(Kind.TRUE_FALSE_NUMBER_OR, TextRule.DRAWER.expected()),
            TextRule.DRAWER.accepts());
    return in.textOrNone(key, Optional.empty(), rule)
        .<ClockDrawer>map(ClockDrawer.Named::new)
        .orElse(new ClockDrawer.Body());
  }

  private static ClockPreferences clock(TableReader in, TodoPreferences todo) {
    ClockPreferences defaults = ClockPreferences.DEFAULTS;
    return new ClockPreferences(
        in.word(
            "when_another_runs",
            defaults.whenAnotherRuns(),
            ClockPreferences.WhenAnotherRuns.values()),
        in.flag("remove_zero", defaults.removeZero()),
        in.whole("rounding_minutes", defaults.roundingMinutes(), 0, 60),
        in.flag("out_when_done", defaults.outWhenDone()),
        stateOf(in, "in_state", defaults.inState(), todo),
        stateOf(in, "out_state", defaults.outState(), todo),
        in.word("at_quit", defaults.atQuit(), ClockPreferences.AtQuit.values()));
  }

  /** Reads the state that something gives an entry. A file may have keywords of its own. */
  private static Optional<String> stateOf(
      TableReader in, String key, Optional<String> fallback, TodoPreferences todo) {
    Optional<String> state = in.textOrNone(key, fallback, TextRule.KEYWORD);
    state
        .filter(word -> !words(todo.sequences()).contains(word))
        .ifPresent(word -> in.warning(key, Phrase.of(Kind.NO_SEQUENCE_HAS_KEYWORD)));
    return state;
  }

  private static FormatPreferences format(TableReader in) {
    FormatPreferences defaults = FormatPreferences.DEFAULTS;
    TextRule language = new TextRule(Kind.LANGUAGE, text -> parseLanguage(text).isPresent());
    Locale dayNames =
        in.text("day_names", language)
            .flatMap(PreferencesDecoder::parseLanguage)
            .orElse(defaults.dayNames());
    if (!FormatPreferences.hasDayNames(dayNames)) {
      in.warning("day_names", Phrase.of(Kind.DAY_NAMES_UNKNOWN));
    }
    return new FormatPreferences(
        dayNames,
        in.text("property_format", defaults.propertyFormat(), TextRule.PROPERTY_FORMAT),
        in.word(
            "blank_before_new_entry",
            defaults.blankBeforeNewEntry(),
            FormatPreferences.BlankBeforeEntry.values()),
        in.flag("adapt_indentation", defaults.adaptIndentation()),
        in.whole("list_indent_offset", defaults.listIndentOffset(), 0, Integer.MAX_VALUE),
        in.word(
            "duration_display",
            defaults.durationDisplay(),
            FormatPreferences.DurationDisplay.values()));
  }

  /** Returns nothing for a text that is not a language tag. */
  private static Optional<Locale> parseLanguage(String tag) {
    try {
      Locale locale = new Locale.Builder().setLanguageTag(tag).build();
      return locale.getLanguage().isEmpty() ? Optional.empty() : Optional.of(locale);
    } catch (IllformedLocaleException e) {
      return Optional.empty();
    }
  }

  private static DurationPreferences durations(TableReader in) {
    DurationPreferences defaults = DurationPreferences.DEFAULTS;
    return new DurationPreferences(
        in.whole("hours_per_day", defaults.hoursPerDay(), 1, 24),
        in.whole("days_per_week", defaults.daysPerWeek(), 1, 7));
  }

  private static IdPreferences ids(TableReader in) {
    IdPreferences defaults = IdPreferences.DEFAULTS;
    return new IdPreferences(
        in.word("ensure", defaults.ensure(), IdPreferences.Ensure.values()),
        in.word("case", defaults.letterCase(), IdPreferences.LetterCase.values()),
        in.flag("link_with_id", defaults.linkWithId()));
  }

  private static StartupPreferences startup(TableReader in) {
    return new StartupPreferences(
        in.word(
            "folded",
            StartupPreferences.DEFAULTS.folded(),
            Folding.values(),
            Map.of("fold", Folding.FOLD, "nofold", Folding.NO_FOLD)));
  }

  private static DatePreferences dates(TableReader in) {
    DatePreferences defaults = DatePreferences.DEFAULTS;
    return new DatePreferences(
        in.word("format", defaults.format(), DatePreferences.Format.values()),
        in.word("clock", defaults.clock(), DatePreferences.Clock.values()),
        in.flag("relative", defaults.relative()),
        in.whole("past_days_counted", defaults.pastDaysCounted(), 0, 365),
        in.flag("prefer_future", defaults.preferFuture()),
        in.word("start_on", defaults.startOn(), DatePreferences.StartOn.values()),
        in.someOf("shortcuts", defaults.shortcuts(), DatePreferences.Shortcut.values()));
  }

  private static List<TypedProperty> properties(TableReader root) {
    Set<String> declared = new HashSet<>();
    return root.tables(
        "property",
        List.of(),
        in -> {
          String key = in.required("key", TextRule.PROPERTY);
          // Org compares property names without regard to case.
          if (!key.isEmpty() && !declared.add(key.toUpperCase(Locale.ROOT))) {
            in.error("key", Phrase.of(Kind.PROPERTY_TWICE, Phrase.quoted(key)));
          }
          TypedProperty.Type type =
              in.word("type", TypedProperty.Type.TEXT, TypedProperty.Type.values());
          List<String> values = List.of();
          if (type == TypedProperty.Type.ENUM) {
            values = in.requiredTexts("values", TextRule.NOT_BLANK);
          } else if (in.has("values")) {
            in.error("values", Phrase.of(Kind.VALUES_OF_ENUM_ONLY));
          }
          return new TypedProperty(
              key,
              in.text("label", key, TextRule.NOT_BLANK),
              type,
              values,
              in.flag("inherit", false),
              in.flag("read_only", false));
        });
  }

  private AgendaPreferences agenda(TableReader in) {
    AgendaPreferences defaults = AgendaPreferences.DEFAULTS;
    AgendaPreferences read =
        new AgendaPreferences(
            in.whole(
                "deadline_warning_days",
                defaults.deadlineWarningDays(),
                Integer.MIN_VALUE,
                Integer.MAX_VALUE),
            in.flag("skip_scheduled_if_done", defaults.skipScheduledIfDone()),
            in.flag("skip_deadline_if_done", defaults.skipDeadlineIfDone()),
            in.flag("skip_timestamp_if_done", defaults.skipTimestampIfDone()),
            in.whole(
                "scheduled_past_days",
                defaults.scheduledPastDays(),
                0,
                AgendaPreferences.MOST_PAST_DAYS),
            in.whole(
                "deadline_past_days",
                defaults.deadlinePastDays(),
                0,
                AgendaPreferences.MOST_PAST_DAYS),
            flagOr(
                in,
                "future_repeats",
                FutureRepeats.ALL,
                FutureRepeats.NONE,
                FutureRepeats.NEXT_WORD,
                FutureRepeats.NEXT,
                defaults.futureRepeats()),
            flagOr(
                in,
                "skip_scheduled_if_deadline_is_shown",
                ScheduledBesideDeadline.HIDDEN,
                ScheduledBesideDeadline.SHOWN,
                ScheduledBesideDeadline.HIDDEN_IF_PAST_WORD,
                ScheduledBesideDeadline.HIDDEN_IF_PAST,
                defaults.scheduledBesideDeadline()),
            warningIfScheduled(in),
            in.flag("untimed_last", defaults.untimedLast()),
            in.flag("time_in_headline", defaults.timeInHeadline()),
            in.flag("inactive_timestamps", defaults.inactiveTimestamps()),
            weekStart(in),
            span(in, "default_span").orElse(defaults.defaultSpan()),
            in.whole("day_start_hour", defaults.dayStartHour(), 0, 23),
            in.whole("day_end_hour", defaults.dayEndHour(), 1, 24),
            in.whole("default_event_minutes", defaults.defaultEventMinutes(), 1, 1440),
            in.whole("under_way_minutes", defaults.underWayMinutes(), 1, 1440),
            Set.copyOf(in.words("log_mode", LogRecordKind.values())),
            in.word("color_by", defaults.colorBy(), AgendaPreferences.ColorBy.values()),
            in.textByKey("category_color", TextRule.NOT_BLANK, TextRule.NOT_BLANK),
            flagOr(
                in,
                "dim_blocked",
                DimBlocked.DIM,
                DimBlocked.NO,
                DimBlocked.HIDE_WORD,
                DimBlocked.HIDE,
                defaults.dimBlocked()),
            in.word(
                "diary_date_style",
                defaults.diaryDateStyle(),
                AgendaPreferences.DiaryDateStyle.values()),
            habit(section(in, "habit")),
            in.tables("holiday", defaults.holidays(), PreferencesDecoder::holiday));
    if (read.dayStartHour() >= read.dayEndHour()) {
      in.error(
          in.has("day_end_hour") ? "day_end_hour" : "day_start_hour",
          Phrase.of(Kind.DAY_ENDS_TOO_EARLY, read.dayEndHour(), read.dayStartHour()));
    }
    return read;
  }

  /** Reads a key that takes true, false or one word. */
  private static <T> T flagOr(
      TableReader in, String key, T ifTrue, T ifFalse, String word, T ifWord, T fallback) {
    if (!in.has(key)) {
      return fallback;
    }
    if (in.isFlag(key)) {
      return in.flag(key, true) ? ifTrue : ifFalse;
    }
    TextRule rule = new TextRule(Phrase.of(Kind.TRUE_FALSE_OR, '"' + word + '"'), word::equals);
    return in.text(key, rule).map(_ -> ifWord).orElse(fallback);
  }

  private static WarningIfScheduled warningIfScheduled(TableReader in) {
    String key = "skip_deadline_warning_if_scheduled";
    WarningIfScheduled fallback = AgendaPreferences.DEFAULTS.warningIfScheduled();
    if (!in.has(key)) {
      return fallback;
    }
    if (in.isFlag(key)) {
      return in.flag(key, true) ? NamedWarning.NONE : NamedWarning.FULL;
    }
    if (in.isNumber(key)) {
      return new LastDays(in.whole(key, 0, 0, AgendaPreferences.MOST_PAST_DAYS));
    }
    String word = NamedWarning.FROM_SCHEDULED_WORD;
    TextRule rule =
        new TextRule(Phrase.of(Kind.TRUE_FALSE_WORD_OR_DAYS, '"' + word + '"'), word::equals);
    return in.text(key, rule)
        .<WarningIfScheduled>map(_ -> NamedWarning.FROM_SCHEDULED)
        .orElse(fallback);
  }

  /** The value given for a key with an error is never used: an error sets the file aside. */
  private static Holiday holiday(TableReader in) {
    String name = in.required("name", TextRule.NOT_BLANK);
    List<String> kinds = Stream.of("date", "float", "easter").filter(in::has).toList();
    Holiday.Rule rule = new Holiday.FromEaster(0);
    if (kinds.size() != 1) {
      in.error(Phrase.of(Kind.EXPECTED, Phrase.of(Kind.HOLIDAY_DAY)));
      return new Holiday(name, rule);
    }
    switch (kinds.getFirst()) {
      case "date" -> {
        Optional<String> date = in.text("date", TextRule.MONTH_AND_DAY);
        if (date.isPresent()) {
          rule = new Holiday.OnDate(MonthDay.parse("--" + date.get()));
        }
      }
      case "float" -> {
        Optional<TableReader> table = in.requiredTable("float", Phrase.of(Kind.HOLIDAY_DAY));
        if (table.isEmpty()) {
          break;
        }
        TableReader day = table.get();
        int month = day.requiredWhole("month", 1, 12);
        String weekday = day.required("weekday", DAY_NAME);
        int rank = day.requiredWhole("rank", -5, 5);
        if (rank == 0 && day.isNumber("rank")) {
          day.error("rank", Phrase.of(Kind.EXPECTED, Phrase.of(Kind.RANK)));
        }
        day.reportUnknownKeys();
        rule =
            new Holiday.OnWeekday(month, weekday.isEmpty() ? DayOfWeek.MONDAY : day(weekday), rank);
      }
      default -> rule = new Holiday.FromEaster(in.whole("easter", 0, -366, 366));
    }
    return new Holiday(name, rule);
  }

  private static HabitPreferences habit(TableReader in) {
    HabitPreferences defaults = HabitPreferences.DEFAULTS;
    return new HabitPreferences(
        in.whole("preceding_days", defaults.precedingDays(), 0, HabitPreferences.MOST_DAYS),
        in.whole("following_days", defaults.followingDays(), 0, HabitPreferences.MOST_DAYS),
        in.flag("only_for_today", defaults.onlyForToday()),
        in.flag("show_all_today", defaults.showAllToday()),
        in.has("past_days")
            ? OptionalInt.of(in.whole("past_days", 0, 0, AgendaPreferences.MOST_PAST_DAYS))
            : defaults.pastDays());
  }

  private static DayOfWeek weekStart(TableReader in) {
    return in.text("week_start", DAY_NAME)
        .map(PreferencesDecoder::day)
        .orElse(AgendaPreferences.DEFAULTS.weekStart());
  }

  private static DayOfWeek day(String name) {
    return DayOfWeek.valueOf(name.toUpperCase(Locale.ROOT));
  }

  private static Optional<AgendaPreferences.Span> span(TableReader in, String key) {
    return in.isNumber(key)
        ? Optional.of(new AgendaPreferences.Days(in.whole(key, 1, 1, Integer.MAX_VALUE)))
        : in.<NamedSpan>word(key, NamedSpan.values()).map(span -> span);
  }

  private static List<ViewPreferences> views(TableReader root, List<TypedProperty> properties) {
    Map<String, String> owners = new LinkedHashMap<>();
    return root.tables(
        "view",
        List.of(),
        in -> {
          String name = in.required("name", TextRule.NOT_BLANK);
          Optional<String> key = in.text("key", TextRule.SELECTION_KEYS);
          warnReusedKey(in, "key", key, name, owners);
          in.checkNotEmpty("block");
          if (!in.has("block")) {
            in.error("block", Phrase.of(Kind.MISSING, Phrase.of(Kind.ONE_BLOCK)));
          }
          return new ViewPreferences(
              name, key, in.tables("block", List.of(), block -> block(block, properties)));
        });
  }

  private static ViewPreferences.Block block(TableReader in, List<TypedProperty> properties) {
    ViewPreferences.Block block =
        new ViewPreferences.Block(
            in.text("title", "", TextRule.ANY),
            in.has("agenda")
                ? in.text("query", "", TextRule.NOT_BLANK)
                : in.required("query", TextRule.NOT_BLANK),
            span(in, "agenda"),
            groupBy(in, properties),
            in.texts("sort", List.of(), TextRule.NOT_BLANK),
            in.texts("columns", List.of(), TextRule.PROPERTY),
            in.text("sum", TextRule.PROPERTY),
            in.text("period", TextRule.NOT_BLANK));
    in.warnItems(
        "columns",
        column ->
            find(properties, column).isPresent()
                ? Optional.empty()
                : Optional.of(Phrase.of(Kind.PROPERTY_NOT_DECLARED)));
    block
        .sum()
        .filter(_ -> !block.sumsClockedTime())
        .filter(sum -> find(properties, sum).filter(p -> p.type().isSummable()).isEmpty())
        .ifPresent(sum -> in.warning("sum", Phrase.of(Kind.NO_SUM)));
    return block;
  }

  private static ViewPreferences.GroupBy groupBy(TableReader in, List<TypedProperty> properties) {
    String key = "group_by";
    List<String> words =
        Stream.of(ViewPreferences.NamedGroup.values()).map(PreferenceWord::word).toList();
    List<String> forms = new ArrayList<>(words);
    forms.add(ViewPreferences.PropertyGroup.PREFIX + "KEY");
    TextRule rule =
        new TextRule(
            TableReader.oneOf(forms),
            text -> words.contains(text) || groupProperty(text).isPresent());
    Optional<String> text = in.text(key, rule);
    Optional<String> property = text.flatMap(PreferencesDecoder::groupProperty);
    if (property.isPresent()) {
      if (find(properties, property.get()).isEmpty()) {
        in.warning(key, Phrase.of(Kind.PROPERTY_NOT_DECLARED));
      }
      return new ViewPreferences.PropertyGroup(property.get());
    }
    return text.<ViewPreferences.GroupBy>map(
            word -> ViewPreferences.NamedGroup.values()[words.indexOf(word)])
        .orElse(ViewPreferences.NamedGroup.NONE);
  }

  /** Returns the key in {@code property:KEY}. */
  private static Optional<String> groupProperty(String text) {
    String prefix = ViewPreferences.PropertyGroup.PREFIX;
    return Optional.of(text)
        .filter(found -> found.startsWith(prefix))
        .map(found -> found.substring(prefix.length()))
        .filter(TextRule.PROPERTY.accepts());
  }

  private static Optional<TypedProperty> find(List<TypedProperty> properties, String key) {
    return properties.stream().filter(p -> p.key().equalsIgnoreCase(key)).findFirst();
  }

  private static ListPreferences lists(TableReader in) {
    ListPreferences defaults = ListPreferences.DEFAULTS;
    return new ListPreferences(
        in.word("tags", defaults.tags(), ListPreferences.Tags.values()),
        in.flag("show_category", defaults.showCategory()),
        in.flag("show_priority", defaults.showPriority()),
        in.has("dates") ? in.words("dates", ListPreferences.Date.values()) : defaults.dates(),
        in.word("done_style", defaults.doneStyle(), ListPreferences.DoneStyle.values()),
        in.word("keyword_click", defaults.keywordClick(), ListPreferences.KeywordClick.values()),
        in.word("open_in", defaults.openIn(), ListPreferences.OpenIn.values()),
        in.word("open_with", defaults.openWith(), ListPreferences.OpenWith.values()),
        in.texts("default_sort", defaults.defaultSort(), TextRule.NOT_BLANK),
        in.has("soon_days")
            ? OptionalInt.of(in.whole("soon_days", 0, 0, 365))
            : defaults.soonDays(),
        in.flag("habit_graph", defaults.habitGraph()),
        in.flag("sticky_titles", defaults.stickyTitles()));
  }

  private static SearchPreferences search(TableReader in, List<TypedProperty> properties) {
    SearchPreferences defaults = SearchPreferences.DEFAULTS;
    return new SearchPreferences(
        groupBy(in, properties),
        in.word("kind", defaults.kind(), SearchPreferences.Kind.values()),
        in.flag("preview", defaults.preview()),
        in.word("case", defaults.letterCase(), SearchPreferences.LetterCase.values()),
        in.flag("ignore_accents", defaults.ignoreAccents()));
  }

  private static CommandPalettePreferences commandPalette(TableReader in) {
    CommandPalettePreferences defaults = CommandPalettePreferences.DEFAULTS;
    in.checkNotEmpty("show");
    Set<String> seen = new HashSet<>();
    in.errorItems(
        "show",
        word ->
            seen.add(word)
                ? Optional.empty()
                : Optional.of(Phrase.of(Kind.GROUP_TWICE, Phrase.quoted(word))));
    return new CommandPalettePreferences(
        in.whole("rows", defaults.rows(), 4, 30),
        in.has("show")
            ? in.words("show", CommandPalettePreferences.Group.values())
            : defaults.show());
  }

  private static EditPreferences edit(TableReader in) {
    EditPreferences defaults = EditPreferences.DEFAULTS;
    return new EditPreferences(
        in.whole("undo_levels", defaults.undoLevels(), 20, 10_000),
        in.word(
            "confirm_delete", defaults.confirmDelete(), EditPreferences.ConfirmDelete.values()));
  }

  private static ProjectPreferences projects(TableReader in) {
    ProjectPreferences defaults = ProjectPreferences.DEFAULTS;
    return new ProjectPreferences(
        in.text("match", defaults.match(), TextRule.NOT_BLANK),
        in.texts("next_keywords", defaults.nextKeywords(), TextRule.KEYWORD),
        in.texts("next_tags", defaults.nextTags(), TextRule.TAG_OR_ANY),
        in.text("next_text", defaults.nextText(), TextRule.ANY));
  }

  private static CapturePreferences capture(TableReader in, TodoPreferences todo) {
    CapturePreferences defaults = CapturePreferences.DEFAULTS;
    Set<String> words = words(todo.sequences());
    Map<String, String> owners = new LinkedHashMap<>();
    List<CapturePreferences.Template> templates =
        in.tables(
            "template",
            defaults.templates(),
            item -> {
              CapturePreferences.Template template = template(item);
              warnReusedKey(item, "key", template.key(), template.name(), owners);
              template
                  .keyword()
                  .filter(word -> !words.contains(word))
                  .ifPresent(
                      word -> item.warning("keyword", Phrase.of(Kind.NO_SEQUENCE_HAS_KEYWORD)));
              return template;
            });
    Optional<String> name =
        in.textOrNone("default_template", defaults.defaultTemplate(), TextRule.NOT_BLANK);
    name.filter(wanted -> templates.stream().noneMatch(one -> one.name().equals(wanted)))
        .ifPresent(wanted ->
            in.warning(
                "default_template", Phrase.of(Kind.NO_TEMPLATE_HAS_NAME, Phrase.quoted(wanted))));
    Optional<String> keyword =
        in.textOrNone("default_keyword", defaults.defaultKeyword(), TextRule.KEYWORD);
    keyword
        .filter(word -> !words.contains(word))
        .ifPresent(word -> in.warning("default_keyword", Phrase.of(Kind.NO_SEQUENCE_HAS_KEYWORD)));
    return new CapturePreferences(
        in.word("position", defaults.position(), Position.values()),
        in.word(
            "asked_position",
            defaults.askedPosition(),
            Stream.of(Position.values())
                .filter(position -> position != Position.ASK)
                .toArray(Position[]::new)),
        name,
        keyword,
        in.texts("default_tags", defaults.defaultTags(), TextRule.TAG),
        in.word("suggest", defaults.suggest(), CapturePreferences.Suggestion.values()),
        in.whole("recent_count", defaults.recentCount(), 0, CapturePreferences.MOST_RECENT),
        in.word("after", defaults.after(), CapturePreferences.After.values()),
        in.flag("keep_draft", defaults.keepDraft()),
        in.flag("show_preview", defaults.showPreview()),
        templates);
  }

  private static CapturePreferences.Template template(TableReader in) {
    return new CapturePreferences.Template(
        in.required("name", TextRule.NOT_BLANK),
        in.text("key", TextRule.SELECTION_KEYS),
        in.requiredTable("target", Phrase.of(Kind.TABLE_OF_TARGET))
            .map(PreferencesDecoder::target)
            .orElse(new Target.Asked()),
        in.textOrNone("keyword", Optional.empty(), TextRule.KEYWORD),
        in.texts("tags", List.of(), TextRule.TAG),
        in.word("scheduled", DateChoice.NONE, DateChoice.values()),
        in.word("deadline", DateChoice.NONE, DateChoice.values()),
        in.textByKey("properties", TextRule.PROPERTY, TextRule.ANY),
        in.text("body", "", TextRule.ANY),
        in.word("position", Position.values()));
  }

  private static Target target(TableReader in) {
    List<String> kinds = Stream.of("file", "datetree", "selected", "ask").filter(in::has).toList();
    boolean outline = in.has("outline");
    Target target = new Target.Asked();
    if (kinds.size() != 1) {
      in.error(Phrase.of(Kind.EXPECTED, Phrase.of(Kind.TARGET)));
    } else {
      String kind = kinds.getFirst();
      switch (kind) {
        case "file" ->
            target =
                new Target.InFile(
                    file(in, "file"), in.texts("outline", List.of(), TextRule.NOT_BLANK));
        case "datetree" ->
            target =
                new Target.InDateTree(
                    file(in, "datetree"), in.texts("outline", List.of(), TextRule.NOT_BLANK));
        default -> {
          if (!in.flag(kind, true)) {
            in.error(kind, Phrase.of(Kind.TRUE_ONLY));
          }
          target = kind.equals("selected") ? new Target.UnderSelected() : new Target.Asked();
        }
      }
      if (outline && !List.of("file", "datetree").contains(kind)) {
        in.error("outline", Phrase.of(Kind.NO_OUTLINE));
      }
    }
    in.reportUnknownKeys();
    return target;
  }

  /** The file may be there, whatever its name; a new one is refused when it is to be made. */
  private static String file(TableReader in, String key) {
    in.warnText(key, TextRule.NOT_BLANK, WrittenNames::ofFile);
    return in.required(key, TextRule.NOT_BLANK);
  }

  private static RefilePreferences refile(TableReader in) {
    RefilePreferences defaults = RefilePreferences.DEFAULTS;
    return new RefilePreferences(
        in.tables(
            "targets",
            defaults.targets(),
            target -> {
              if (!target.has("max_level")) {
                target.error(
                    "max_level", Phrase.of(Kind.MISSING, Phrase.of(Kind.WHOLE_NUMBER_FROM, 1)));
              }
              return new RefilePreferences.Target(
                  target.requiredWord(
                      "scope", RefilePreferences.Scope.WORKSPACE, RefilePreferences.Scope.values()),
                  target.whole("max_level", 1, 1, Integer.MAX_VALUE));
            }),
        in.word("position", defaults.position(), RefilePreferences.Position.values()),
        in.word("show_path", defaults.showPath(), RefilePreferences.ShownPath.values()),
        in.whole("recent_count", defaults.recentCount(), 0, RefilePreferences.MOST_RECENT),
        in.flag("done_headings", defaults.doneHeadings()),
        in.flag("remember_recent", defaults.rememberRecent()));
  }

  private static ArchivePreferences archive(TableReader in) {
    in.warnText("location", TextRule.ARCHIVE_LOCATION, WrittenNames::ofArchive);
    ArchivePreferences defaults = ArchivePreferences.DEFAULTS;
    return new ArchivePreferences(
        in.text("location", defaults.location(), TextRule.ARCHIVE_LOCATION),
        in.has("context")
            ? in.words("context", ArchivePreferences.Context.values())
            : defaults.context(),
        in.flag("mark_done", defaults.markDone()),
        in.word(
            "inherited_tags", defaults.inheritedTags(), ArchivePreferences.InheritedTags.values()),
        in.flag("newest_first", defaults.newestFirst()),
        in.flag("file_header", defaults.fileHeader()));
  }

  private NotePreferences notes(TableReader in, List<TypedProperty> properties) {
    NotePreferences defaults = NotePreferences.DEFAULTS;
    TableReader daily = section(in, "daily");
    NotePreferences.Daily day = defaults.daily();
    in.warnText("file_name", TextRule.NOTE_FILE, WrittenNames::ofPattern);
    daily.warnText("file_name", TextRule.DAY_FILE, WrittenNames::ofPattern);
    daily.warnText("datetree_file", TextRule.NOT_BLANK, WrittenNames::ofFile);
    List<String> template =
        in.texts("new_note_template", defaults.newNoteTemplate(), TextRule.NOTE_LINE);
    boolean fileId = in.flag("file_id", defaults.fileId());
    String fileName = in.text("file_name", defaults.fileName(), TextRule.NOTE_FILE);
    Set<String> names = new HashSet<>();
    return new NotePreferences(
        in.texts("roots", defaults.roots(), TextRule.NOT_BLANK),
        template,
        fileId,
        fileName,
        in.word("slug_separator", defaults.slugSeparator(), NotePreferences.SlugSeparator.values()),
        in.tables("kind", List.of(), kind -> noteKind(kind, fileName, template, fileId, names)),
        new NotePreferences.Daily(
            daily.word("mode", day.mode(), NotePreferences.DailyMode.values()),
            daily.text("directory", day.directory(), TextRule.ANY),
            daily.text("file_name", day.fileName(), TextRule.DAY_FILE),
            daily.texts("template", day.template(), TextRule.DAY_LINE),
            daily.text("datetree_file", day.datetreeFile(), TextRule.NOT_BLANK),
            daily.texts("also_named", day.alsoNamed(), TextRule.DAY_FILE),
            daily.text("entry", day.entry(), TextRule.NOTE_ENTRY),
            daily.word("entry_under", day.entryUnder(), NotePreferences.EntryUnder.values()),
            daily.word("tasks", day.tasks(), NotePreferences.DayTasks.values()),
            daily.whole("preview_lines", day.previewLines(), 1, 20),
            daily.word("carry_over", day.carryOver(), NotePreferences.CarryOver.values()),
            daily.whole("carry_over_days", day.carryOverDays(), 1, 3660),
            shownProperties(daily, properties)),
        periodic(in, NotePeriod.WEEK, TextRule.WEEK_FILE),
        periodic(in, NotePeriod.MONTH, TextRule.DAY_FILE),
        periodic(in, NotePeriod.YEAR, TextRule.DAY_FILE));
  }

  private static List<String> shownProperties(TableReader daily, List<TypedProperty> properties) {
    String key = "properties";
    daily.errorItems(
        key,
        name ->
            find(properties, name).isPresent()
                ? Optional.empty()
                : Optional.of(Phrase.of(Kind.PROPERTY_NOT_DECLARED)));
    Set<String> seen = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    daily.warnItems(
        key,
        name ->
            seen.add(name)
                ? Optional.empty()
                : Optional.of(Phrase.of(Kind.WORD_TWICE, Phrase.quoted(name))));
    List<String> names =
        daily.texts(key, NotePreferences.DEFAULTS.daily().properties(), TextRule.PROPERTY);
    Set<String> kept = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    return names.stream().filter(kept::add).toList();
  }

  /**
   * @param names those of the kinds read so far, completed here
   */
  private static NotePreferences.Kind noteKind(
      TableReader in, String fileName, List<String> template, boolean fileId, Set<String> names) {
    String name = in.required("name", TextRule.NOT_BLANK).strip();
    if (!name.isEmpty() && !names.add(name)) {
      in.error("name", Phrase.of(Kind.NOTE_KIND_TWICE, Phrase.quoted(name)));
    }
    in.warnText("file_name", TextRule.NOTE_FILE, WrittenNames::ofPattern);
    List<String> lines = in.texts("template", template, TextRule.NOTE_LINE);
    // The other template is not refused here either, but when a note is made.
    if (fileId && in.has("template") && !hasPlaceForId(lines)) {
      in.error("template", Phrase.of(Kind.NO_PLACE_FOR_FILE_ID));
    }
    return new NotePreferences.Kind(
        name,
        in.text("directory", "", TextRule.FOLDER_BELOW),
        in.text("file_name", fileName, TextRule.NOTE_FILE),
        lines);
  }

  /** Whether there is text before the first heading, or an identifier that the user wrote. */
  private static boolean hasPlaceForId(List<String> template) {
    List<String> lines = template.stream().flatMap(text -> (text + "\n").lines()).toList();
    return !lines.isEmpty() && !lines.getFirst().matches("\\*+ .*")
        || lines.stream().anyMatch(line -> line.matches("(?i)\\s*:ID:\\s+\\S.*"));
  }

  private NotePreferences.Periodic periodic(TableReader notes, NotePeriod period, TextRule name) {
    TableReader in = section(notes, period.word());
    NotePreferences.Periodic defaults = NotePreferences.DEFAULTS.of(period);
    in.warnText("file_name", name, WrittenNames::ofPattern);
    in.warnText("datetree_file", TextRule.NOT_BLANK, WrittenNames::ofFile);
    return new NotePreferences.Periodic(
        in.word("mode", defaults.mode(), NotePreferences.PeriodMode.values()),
        in.text("directory", defaults.directory(), TextRule.ANY),
        in.text("file_name", defaults.fileName(), name),
        in.texts("template", defaults.template(), TextRule.DAY_LINE),
        in.text("datetree_file", defaults.datetreeFile(), TextRule.NOT_BLANK),
        in.texts("also_named", defaults.alsoNamed(), name));
  }

  private static LinkPreferences links(TableReader in) {
    LinkPreferences defaults = LinkPreferences.DEFAULTS;
    return new LinkPreferences(
        in.word("file_paths", defaults.filePaths(), LinkPreferences.FilePaths.values()),
        in.flag("mentions", defaults.mentions()),
        in.whole("mentions_shown", defaults.mentionsShown(), 1, 200),
        in.whole("shown", defaults.shown(), 1, 500));
  }

  private ReminderPreferences reminder(TableReader in) {
    return new ReminderPreferences(
        in.required("query", TextRule.NOT_BLANK),
        in.texts("before", List.of(), TextRule.LEAD_TIME).stream()
            .map(PreferencesDecoder::leadTime)
            .toList(),
        in.text("all_day_at", TextRule.TIME_OF_DAY)
            .map(LocalTime::parse)
            .orElse(LocalTime.of(9, 0)),
        in.flag("whole_days", true),
        words(in, "dates", ReminderPreferences.DateKind.values()));
  }

  /** Reads a list of words that has all of them if the key is absent. */
  private static <W extends PreferenceWord> List<W> words(TableReader in, String key, W[] words) {
    return in.has(key) ? in.words(key, words) : List.of(words);
  }

  /** Parses a text that {@link TextRule#LEAD_TIME} accepts. */
  private static LeadTime leadTime(String text) {
    int digits = 0;
    while (Character.isDigit(text.charAt(digits))) {
      digits++;
    }
    String word = text.substring(digits);
    ReminderPreferences.Unit unit =
        Stream.of(ReminderPreferences.Unit.values())
            .filter(candidate -> candidate.word().equals(word))
            .findFirst()
            .orElseThrow();
    return new LeadTime(Integer.parseInt(text.substring(0, digits)), unit);
  }

  private static NotificationPreferences notifications(TableReader in) {
    NotificationPreferences defaults = NotificationPreferences.DEFAULTS;
    return new NotificationPreferences(
        in.flag("show_title", defaults.showTitle()),
        in.flag("sound", defaults.sound()),
        in.flag("banner", defaults.banner()),
        in.whole("missed_days", defaults.missedDays(), 0, 30),
        in.whole("most_at_once", defaults.mostAtOnce(), 1, 10),
        quietHours(in),
        in.texts("snooze", List.of(), TextRule.LEAD_TIME).stream()
            .map(PreferencesDecoder::leadTime)
            .distinct()
            .toList());
  }

  /** Without hours that can be read, there are none: better a reminder too many. */
  private static Optional<QuietHours> quietHours(TableReader in) {
    String text = in.text("quiet_hours", "", TextRule.ANY);
    if (text.isEmpty()) {
      return Optional.empty();
    }
    if (!TextRule.HOURS.accepts().test(text)) {
      in.warning(
          "quiet_hours",
          Phrase.of(
              Kind.EXPECTED_FOUND_IGNORED,
              TextRule.HOURS.expected(),
              Phrase.of(Kind.FOUND_TEXT, Phrase.quoted(text))));
      return Optional.empty();
    }
    return Optional.of(QuietHours.parse(text));
  }

  private static MenuBarPreferences menuBar(TableReader in, List<ViewPreferences> views) {
    MenuBarPreferences defaults = MenuBarPreferences.DEFAULTS;
    MenuBarPreferences read =
        new MenuBarPreferences(
            words(in, "show", MenuBarPreferences.Line.values()),
            in.whole("items", defaults.items(), 1, 40),
            in.whole("title_length", defaults.titleLength(), 20, 200),
            in.text("view", defaults.view(), TextRule.ANY));
    if (!read.view().isEmpty() && views.stream().noneMatch(v -> v.name().equals(read.view()))) {
      in.warning("view", Phrase.of(Kind.NO_SUCH_VIEW));
    }
    return read;
  }

  private static AttachPreferences attach(TableReader in) {
    AttachPreferences defaults = AttachPreferences.DEFAULTS;
    in.errorItems(
        "open_extensions",
        word ->
            AttachPreferences.PROGRAMS.contains(word)
                ? Optional.of(Phrase.of(Kind.PROGRAM_EXTENSION, Phrase.quoted(word)))
                : Optional.empty());
    return new AttachPreferences(
        in.text("directory", defaults.directory(), TextRule.NOT_BLANK),
        in.texts("open_extensions", defaults.openExtensions(), TextRule.EXTENSION).stream()
            .filter(word -> !AttachPreferences.PROGRAMS.contains(word))
            .toList());
  }

  private static GitPreferences git(TableReader in) {
    GitPreferences defaults = GitPreferences.DEFAULTS;
    return new GitPreferences(
        in.flag("enabled", defaults.enabled()),
        in.text("repository", defaults.repository(), TextRule.NOT_BLANK),
        in.text("executable", defaults.executable(), TextRule.EXECUTABLE),
        in.word("environment", defaults.environment(), GitPreferences.Environment.values()),
        in.word("commit", defaults.commit(), GitPreferences.Rhythm.values()),
        in.whole("commit_idle_minutes", defaults.commitIdleMinutes(), 1, 120),
        in.word("sync", defaults.sync(), GitPreferences.Rhythm.values()),
        in.zeroOrWhole("fetch_minutes", defaults.fetchMinutes(), 5, 1440),
        in.whole("quit_seconds", defaults.quitSeconds(), 0, 60),
        in.flag("pull", defaults.pull()),
        in.flag("push", defaults.push()),
        in.text("commit_message", defaults.commitMessage(), TextRule.COMMIT_MESSAGE));
  }

  private static HistoryPreferences history(TableReader in) {
    HistoryPreferences defaults = HistoryPreferences.DEFAULTS;
    return new HistoryPreferences(
        in.flag("backups", defaults.backups()),
        in.word("compare", defaults.compare(), HistoryPreferences.Compare.values()),
        in.whole("entry_versions", defaults.entryVersions(), 50, 5000),
        in.whole("search_results", defaults.searchResults(), 20, 2000));
  }

  private static IcalPreferences ical(TableReader in) {
    IcalPreferences defaults = IcalPreferences.DEFAULTS;
    in.warnText("output", TextRule.EXPORT_FILE, WrittenNames::ofFile);
    return new IcalPreferences(
        in.flag("enabled", defaults.enabled()),
        in.text("output", defaults.output(), TextRule.EXPORT_FILE),
        in.text("include", defaults.include(), TextRule.NOT_BLANK),
        in.flag("include_holidays", defaults.includeHolidays()),
        words(in, "dates", IcalPreferences.DateKind.values()),
        in.text("scheduled_prefix", defaults.scheduledPrefix(), TextRule.ANY),
        in.text("deadline_prefix", defaults.deadlinePrefix(), TextRule.ANY),
        in.has("categories")
            ? in.words("categories", IcalPreferences.Category.values())
            : defaults.categories(),
        in.whole("horizon_days", defaults.horizonDays(), 1, 3660),
        in.whole("alarm_minutes", defaults.alarmMinutes(), 0, IcalPreferences.LONGEST_ALARM),
        in.flag("description", defaults.description()));
  }

  private static ReportPreferences report(TableReader in) {
    ReportPreferences defaults = ReportPreferences.DEFAULTS;
    return new ReportPreferences(
        in.word("csv_separator", defaults.csvSeparator(), ReportPreferences.Separator.values()),
        in.flag("csv_byte_order_mark", defaults.csvByteOrderMark()));
  }

  private CalendarPreferences calendar(TableReader in) {
    CalendarPreferences defaults = CalendarPreferences.DEFAULTS;
    return new CalendarPreferences(
        in.flag("system_events", defaults.systemEvents()),
        in.flag("system_reminders", defaults.systemReminders()),
        in.texts("system_calendars", defaults.systemCalendars(), TextRule.NOT_BLANK),
        in.texts("ics", defaults.ics(), TextRule.LOCAL_PATH),
        in.texts("hidden_calendars", defaults.hiddenCalendars(), TextRule.NOT_BLANK),
        in.flag("merge_duplicates", defaults.mergeDuplicates()),
        in.flag("all_day_events", defaults.allDayEvents()),
        in.flag("events_in_lists", defaults.eventsInLists()),
        in.word("default_view", defaults.defaultView(), CalendarPreferences.View.values()),
        in.word("reopen_at", defaults.reopenAt(), CalendarPreferences.ReopenAt.values()),
        in.whole("days_count", defaults.daysCount(), 2, 6),
        in.text("plan_query", defaults.planQuery(), TextRule.NOT_BLANK),
        in.flag("note_line", defaults.noteLine()),
        weekendDays(in, defaults.weekendDays()),
        in.flag("shade_weekends", defaults.shadeWeekends()),
        calendarHours(section(in, "hours")),
        calendarWeek(section(in, "week")),
        calendarMonth(section(in, "month")),
        calendarList(section(in, "list")),
        calendarYear(section(in, "year")),
        calendarEntries(section(in, "entries")),
        calendarGestures(section(in, "gestures")),
        calendarReminders(section(in, "reminders")),
        subscriptions(in, defaults.subscriptions()));
  }

  private static CalendarReminders calendarReminders(TableReader in) {
    CalendarReminders defaults = CalendarReminders.DEFAULTS;
    return new CalendarReminders(
        in.flag("show_done", defaults.showDone()),
        in.whole("late_days", defaults.lateDays(), 0, CalendarReminders.MOST_LATE_DAYS));
  }

  private static List<CalendarSubscription> subscriptions(
      TableReader in, List<CalendarSubscription> fallback) {
    Set<Address> addresses = new HashSet<>();
    return in.tables("subscription", fallback, item -> subscription(item, addresses));
  }

  /**
   * No problem repeats the address, which is a secret.
   *
   * @param addresses those of the items read so far, completed here
   */
  private static CalendarSubscription subscription(TableReader in, Set<Address> addresses) {
    boolean allowHttp = in.flag("allow_http", false);
    String url = in.required("url", TextRule.ADDRESS);
    if (in.isText("url")) {
      switch (Address.read(url, allowHttp)) {
        case Address.Reading.Accepted(Address address) -> {
          if (!addresses.add(address)) {
            in.error("url", Phrase.of(Kind.ADDRESS_TWICE));
          }
        }
        case Address.Reading.Refused(Address.Refusal reason) ->
            in.error("url", SubscriptionAddress.problem(reason));
      }
    }
    return new CalendarSubscription(
        url,
        in.text("name", TextRule.NOT_BLANK),
        in.text("color", TextRule.COLOR),
        in.whole(
            "refresh_minutes",
            CalendarSubscription.REFRESH_MINUTES,
            CalendarSubscription.LEAST_REFRESH_MINUTES,
            CalendarSubscription.MOST_REFRESH_MINUTES),
        allowHttp);
  }

  /** The name of a day of the week. */
  private record DayWord(DayOfWeek day) implements PreferenceWord {
    @Override
    public String word() {
      return day.name().toLowerCase(Locale.ROOT);
    }
  }

  private static List<DayOfWeek> weekendDays(TableReader in, List<DayOfWeek> fallback) {
    return in
        .someOf(
            "weekend_days",
            fallback.stream().map(DayWord::new).toList(),
            Stream.of(DayOfWeek.values()).map(DayWord::new).toArray(DayWord[]::new))
        .stream()
        .map(DayWord::day)
        .toList();
  }

  private static CalendarHours calendarHours(TableReader in) {
    CalendarHours defaults = CalendarHours.DEFAULTS;
    return new CalendarHours(
        in.word("open_at", defaults.openAt(), CalendarHours.OpenAt.values()),
        in.flag("shade_outside", defaults.shadeOutside()),
        in.flag("show_now", defaults.showNow()),
        in.whole("lane_lines", defaults.laneLines(), 1, CalendarHours.MOST_LANE_LINES),
        in.word("deadlines", defaults.deadlines(), CalendarHours.Deadlines.values()),
        in.whole("max_columns", defaults.maxColumns(), 1, CalendarHours.MOST_COLUMNS),
        in.flag("only_working_day", defaults.onlyWorkingDay()));
  }

  private static CalendarWeek calendarWeek(TableReader in) {
    CalendarWeek defaults = CalendarWeek.DEFAULTS;
    return new CalendarWeek(
        in.word("style", defaults.style(), CalendarWeek.Style.values()),
        in.word("starts_on", defaults.startsOn(), CalendarWeek.StartsOn.values()),
        in.flag("show_weekends", defaults.showWeekends()));
  }

  private static CalendarMonth calendarMonth(TableReader in) {
    CalendarMonth defaults = CalendarMonth.DEFAULTS;
    return new CalendarMonth(
        in.flag("week_numbers", defaults.weekNumbers()),
        in.word("weeks", defaults.weeks(), CalendarMonth.Weeks.values()),
        in.flag("show_end_time", defaults.showEndTime()),
        in.word("other_months", defaults.otherMonths(), CalendarMonth.OtherMonths.values()),
        in.flag("click_opens_day", defaults.clickOpensDay()),
        in.flag("show_weekends", defaults.showWeekends()));
  }

  private static CalendarList calendarList(TableReader in) {
    CalendarList defaults = CalendarList.DEFAULTS;
    return new CalendarList(
        in.flag("empty_days", defaults.emptyDays()), in.whole("days", defaults.days(), 7, 365));
  }

  private static CalendarYear calendarYear(TableReader in) {
    CalendarYear defaults = CalendarYear.DEFAULTS;
    return new CalendarYear(
        in.wholes(
            "steps",
            defaults.steps(),
            CalendarYear::areSteps,
            Phrase.of(Kind.RISING_NUMBERS, CalendarYear.STEPS)),
        in.word("click_opens", defaults.clickOpens(), CalendarYear.Opens.values()));
  }

  private static CalendarEntries calendarEntries(TableReader in) {
    CalendarEntries defaults = CalendarEntries.DEFAULTS;
    return new CalendarEntries(
        in.word("done_look", defaults.doneLook(), CalendarEntries.DoneLook.values()),
        in.has("show") ? in.words("show", CalendarEntries.Detail.values()) : defaults.show());
  }

  private static CalendarGestures calendarGestures(TableReader in) {
    CalendarGestures defaults = CalendarGestures.DEFAULTS;
    return new CalendarGestures(
        in.oneOf("drag_step_minutes", defaults.dragStepMinutes(), CalendarGestures.DRAG_STEPS),
        in.oneOf("fine_step_minutes", defaults.fineStepMinutes(), CalendarGestures.FINE_STEPS),
        in.flag("drag_entries", defaults.dragEntries()),
        in.word("open_with", defaults.openWith(), CalendarGestures.OpenWith.values()),
        in.flag("double_click_creates", defaults.doubleClickCreates()),
        in.flag("new_entry_with_end", defaults.newEntryWithEnd()),
        in.flag("drop_adds_end", defaults.dropAddsEnd()));
  }

  private static SafetyPreferences safety(TableReader in) {
    SafetyPreferences defaults = SafetyPreferences.DEFAULTS;
    return new SafetyPreferences(
        in.whole("backup_keep_days", defaults.backupKeepDays(), 1, Integer.MAX_VALUE),
        in.whole("backup_keep_count", defaults.backupKeepCount(), 1, Integer.MAX_VALUE),
        in.flag("dry_run", defaults.dryRun()));
  }

  private static EmacsPreferences emacs(TableReader in) {
    return new EmacsPreferences(
        in.word(
            "lock_files",
            EmacsPreferences.DEFAULTS.lockFiles(),
            EmacsPreferences.LockFiles.values()));
  }

  private InterfacePreferences userInterface(TableReader in, List<TypedProperty> properties) {
    InterfacePreferences defaults = InterfacePreferences.DEFAULTS;
    in.checkNotEmpty("tabs");
    List<InterfacePreferences.Tab> tabs =
        in.someOf("tabs", defaults.tabs(), InterfacePreferences.Tab.values());
    return new InterfacePreferences(
        in.word("theme", defaults.theme(), InterfacePreferences.Theme.values()),
        in.textOrNone("user_stylesheet", defaults.userStylesheet(), TextRule.NOT_BLANK),
        in.word("language", defaults.language(), InterfacePreferences.Language.values()),
        in.word("density", defaults.density(), InterfacePreferences.Density.values()),
        in.text("palette", defaults.palette(), TextRule.ANY),
        in.word("layout", defaults.layout(), InterfacePreferences.Layout.values()),
        in.positive("font_scale", defaults.fontScale()),
        fonts(section(in, "fonts")),
        in.flag("menu_bar_item", defaults.menuBarItem()),
        in.flag("notifications", defaults.notifications()),
        in.textOrNone(
            "global_capture_shortcut", defaults.globalCaptureShortcut(), TextRule.NOT_BLANK),
        in.word("start_page", defaults.startPage(), InterfacePreferences.StartPage.values()),
        // None of the words is a tab: that is reported.
        tabs.isEmpty() ? defaults.tabs() : tabs,
        in.someOf("header_views", defaults.headerViews(), InterfacePreferences.HeaderView.values()),
        in.someOf("status_items", defaults.statusItems(), InterfacePreferences.StatusItem.values()),
        in.whole("focus_width", defaults.focusWidth(), 400, 2000),
        in.whole("notices_seconds", defaults.noticesSeconds(), 0, 120),
        sidebar(section(in, "sidebar")),
        inspector(section(in, "inspector")),
        outline(section(in, "outline")),
        strip(section(in, "strip")),
        page(section(in, "page")),
        journal(section(in, "journal"), properties),
        menu(section(in, "menu")));
  }

  private static FontPreferences fonts(TableReader in) {
    FontPreferences defaults = FontPreferences.DEFAULTS;
    return new FontPreferences(
        in.text("interface", defaults.text(), TextRule.ANY),
        in.text("monospace", defaults.monospace(), TextRule.ANY),
        in.text("editor", defaults.editor(), TextRule.ANY),
        in.decimal("editor_scale", defaults.editorScale(), 0.5, 3),
        in.decimal("editor_line_spacing", defaults.editorLineSpacing(), 0, 2),
        in.decimal("page_line_spacing", defaults.pageLineSpacing(), 0, 2));
  }

  private static SidebarPreferences sidebar(TableReader in) {
    SidebarPreferences defaults = SidebarPreferences.DEFAULTS;
    Set<String> seen = new HashSet<>();
    in.errorItems(
        "groups",
        word ->
            seen.add(word)
                ? Optional.empty()
                : Optional.of(Phrase.of(Kind.GROUP_TWICE, Phrase.quoted(word))));
    return new SidebarPreferences(
        in.has("groups")
            ? in.words("groups", SidebarPreferences.Group.values())
            : defaults.groups(),
        in.word("notes", defaults.notes(), SidebarPreferences.NotesLayout.values()),
        in.flag("show_counts", defaults.showCounts()),
        in.whole("recent_count", defaults.recentCount(), 0, SidebarPreferences.MOST_RECENT),
        in.word(
            "categories_order",
            defaults.categoriesOrder(),
            SidebarPreferences.CategoriesOrder.values()),
        in.word("side", defaults.side(), SidebarPreferences.Side.values()),
        in.someOf("month_marks", defaults.monthMarks(), SidebarPreferences.MonthMark.values()));
  }

  private static InspectorPreferences inspector(TableReader in) {
    InspectorPreferences defaults = InspectorPreferences.DEFAULTS;
    return new InspectorPreferences(
        in.someOf("sections", defaults.sections(), InspectorPreferences.Section.values()),
        in.flag("show_source", defaults.showSource()));
  }

  private static OutlinePreferences outline(TableReader in) {
    OutlinePreferences defaults = OutlinePreferences.DEFAULTS;
    return new OutlinePreferences(
        in.flag("show_text", defaults.showText()),
        in.whole("body_lines", defaults.bodyLines(), 1, 20));
  }

  private static StripPreferences strip(TableReader in) {
    StripPreferences defaults = StripPreferences.DEFAULTS;
    return new StripPreferences(
        in.word("side", defaults.side(), StripPreferences.Side.values()),
        in.flag("on_top", defaults.onTop()));
  }

  private static PagePreferences page(TableReader in) {
    PagePreferences defaults = PagePreferences.DEFAULTS;
    return new PagePreferences(
        in.flag("links_here", defaults.linksHere()),
        in.word("sections", defaults.sections(), PagePreferences.Sections.values()),
        in.has("facts") ? in.words("facts", PagePreferences.Fact.values()) : defaults.facts(),
        in.flag("keep_line_breaks", defaults.keepLineBreaks()),
        in.whole("text_width", defaults.textWidth(), 0, 200));
  }

  private static JournalPreferences journal(TableReader in, List<TypedProperty> properties) {
    JournalPreferences defaults = JournalPreferences.DEFAULTS;
    Set<String> names = new HashSet<>();
    List<JournalPreferences.Section> sections =
        in.tables("section", defaults.sections(), item -> journalSection(item, properties, names));
    return new JournalPreferences(
        journalParts(in, sections),
        in.word("line_detail", defaults.lineDetail(), JournalPreferences.LineDetail.values()),
        in.textOrNone("under_way", defaults.underWay(), query(properties)),
        in.word(
            "scheduled_before_deadline",
            defaults.scheduledBeforeDeadline(),
            JournalPreferences.ScheduledBeforeDeadline.values()),
        in.someOf("done", defaults.done(), JournalPreferences.Done.values()),
        in.someOf("linked", defaults.linked(), JournalPreferences.Linked.values()),
        in.flag("on_this_day", defaults.onThisDay()),
        in.word("stream_order", defaults.streamOrder(), JournalPreferences.StreamOrder.values()));
  }

  /** What is wrong with a query is told here, and not first when a day is shown. */
  private static TextRule query(List<TypedProperty> properties) {
    return new TextRule(
        Kind.QUERY, text -> QueryParser.parse(text, properties) instanceof ParsedQuery.Valid);
  }

  /**
   * @param names those of the sections read so far, completed here
   */
  private static JournalPreferences.Section journalSection(
      TableReader in, List<TypedProperty> properties, Set<String> names) {
    String name = in.required("name", TextRule.NOT_BLANK);
    if (Stream.of(NamedPart.values()).anyMatch(part -> part.word().equals(name))) {
      in.error("name", Phrase.of(Kind.PART_NAME_TAKEN, Phrase.quoted(name)));
    } else if (!name.isEmpty() && !names.add(name)) {
      in.error("name", Phrase.of(Kind.PART_NAME_TWICE, Phrase.quoted(name)));
    }
    return new JournalPreferences.Section(
        name,
        in.required("query", query(properties)),
        in.word("on", JournalPreferences.On.TODAY, JournalPreferences.On.values()));
  }

  /** Returns the parts that the file names, then the sections that it does not. */
  private static List<JournalPreferences.Part> journalParts(
      TableReader in, List<JournalPreferences.Section> sections) {
    Map<String, JournalPreferences.Part> known = new LinkedHashMap<>();
    Stream.concat(Stream.of(NamedPart.values()), sections.stream())
        .forEach(part -> known.putIfAbsent(part.word(), part));
    Set<String> seen = new HashSet<>();
    in.checkNotEmpty("parts");
    in.errorItems(
        "parts",
        word ->
            seen.add(word)
                ? Optional.empty()
                : Optional.of(Phrase.of(Kind.PART_TWICE, Phrase.quoted(word))));
    List<String> defaults =
        JournalPreferences.DEFAULTS.parts().stream().map(PreferenceWord::word).toList();
    TextRule rule =
        new TextRule(TableReader.oneOf(List.copyOf(known.keySet())), known::containsKey);
    return Stream.concat(
            in.texts("parts", defaults, rule).stream().map(known::get), sections.stream())
        .distinct()
        .toList();
  }

  private static MenuPreferences menu(TableReader in) {
    MenuPreferences defaults = MenuPreferences.DEFAULTS;
    return new MenuPreferences(
        in.flag("in_window", defaults.inWindow()),
        in.word("form", defaults.form(), MenuPreferences.Form.values()));
  }

  private static EditorPreferences editor(TableReader in) {
    EditorPreferences defaults = EditorPreferences.DEFAULTS;
    return new EditorPreferences(
        in.word("keymap", defaults.keymap(), EditorPreferences.Keymap.values()),
        in.word("inline_images", defaults.inlineImages(), EditorPreferences.InlineImages.values()),
        in.flag("wrap", defaults.wrap()),
        in.flag("save_on_focus_loss", defaults.saveOnFocusLoss()),
        in.whole("image_width", defaults.imageWidth(), 0, 4000),
        in.flag("fold_drawers", defaults.foldDrawers()),
        in.flag("fold_blocks", defaults.foldBlocks()),
        in.flag("continue_lists", defaults.continueLists()),
        in.flag("tab_indents_lists", defaults.tabIndentsLists()),
        in.flag("return_follows_link", defaults.returnFollowsLink()),
        in.flag("click_follows_link", defaults.clickFollowsLink()),
        in.flag("click_checks_boxes", defaults.clickChecksBoxes()),
        in.flag("paste_address_as_link", defaults.pasteAddressAsLink()),
        in.word("tab_writes", defaults.tabWrites(), EditorPreferences.TabWrites.values()),
        in.flag("caret_blink", defaults.caretBlink()),
        in.word("caret", defaults.caret(), EditorPreferences.Caret.values()),
        in.flag("highlight_code", defaults.highlightCode()),
        in.flag("fade_done_headlines", defaults.fadeDoneHeadlines()),
        in.flag("level_colors", defaults.levelColors()),
        in.word("search_case", defaults.searchCase(), EditorPreferences.SearchCase.values()),
        in.flag("kills_to_clipboard", defaults.killsToClipboard()),
        in.whole("text_width", defaults.textWidth(), 0, 400),
        in.flag("highlight_current_line", defaults.highlightCurrentLine()),
        in.word("line_numbers", defaults.lineNumbers(), EditorPreferences.LineNumbers.values()),
        in.flag("auto_pair", defaults.autoPair()),
        in.flag("hide_leading_stars", defaults.hideLeadingStars()),
        in.word(
            "enter_on_empty_item",
            defaults.enterOnEmptyItem(),
            EditorPreferences.EmptyItem.values()),
        in.whole("autosave_seconds", defaults.autosaveSeconds(), 0, 600));
  }
}
