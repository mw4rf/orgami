package orgami.app.views.preferences;

import java.time.DayOfWeek;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.platform.SystemWakeUps;
import orgami.app.theme.Theme;
import orgami.app.theme.Tint;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.EmacsPreferences;
import orgami.engine.preferences.FormatPreferences;
import orgami.engine.preferences.IdPreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.RefilePreferences;
import orgami.engine.preferences.SidebarPreferences;
import orgami.engine.preferences.StartupPreferences;
import orgami.engine.preferences.StripPreferences;
import orgami.engine.preferences.TodoPreferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.ViewPreferences;

/**
 * The panes of the window and every key of the preferences in them (plan/CONFIG.md). A key without
 * a line here can be edited in the file only.
 */
enum Panes {
  WORKSPACE(Panes::workspace),
  KEYWORDS(Panes::keywords),
  TAGS(Panes::tags),
  PRIORITIES(Panes::priorities),
  LOGGING(Panes::logging),
  FORMATTING(Panes::formatting),
  IDS(Panes::ids),
  PROPERTIES(Panes::properties),
  VIEWS(Panes::views),
  CAPTURE(Panes::capture),
  REFILE(Panes::refile),
  NOTES(Panes::notes),
  SYNC(Panes::sync),
  SAFETY(Panes::safety),
  INTERFACE(Panes::userInterface),
  SHORTCUTS(context -> List.of(new ShortcutsSection(context)));

  /** The value of a choice that stands for a missing key. */
  private static final String ABSENT = "";

  private static final String ENUM = TypedProperty.Type.ENUM.word();

  private static final Preferences NONE = Preferences.DEFAULTS;

  private final Function<Context, List<Section>> sections;

  Panes(Function<Context, List<Section>> sections) {
    this.sections = sections;
  }

  /** Builds the content of the pane. */
  List<Section> sections(Context context) {
    return sections.apply(context);
  }

  String messageKey() {
    return "preferences.pane." + name().toLowerCase(Locale.ROOT);
  }

  // --- Helpers ---------------------------------------------------------------

  private static String text(Map<?, ?> item, String key) {
    return item.get(key) instanceof String text ? text : "";
  }

  private static String joined(Map<?, ?> item, String key) {
    return item.get(key) instanceof List<?> list
        ? list.stream().map(Object::toString).collect(Collectors.joining(" "))
        : "";
  }

  private static List<String> texts(Object value) {
    return value instanceof List<?> list ? list.stream().map(Object::toString).toList() : List.of();
  }

  private static Map<String, Object> table(Object... keysAndValues) {
    Map<String, Object> table = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      table.put((String) keysAndValues[i], keysAndValues[i + 1]);
    }
    return table;
  }

  /** Returns a name that is not taken: the one given, or with a number after it. */
  private static String free(String name, Set<String> taken) {
    String free = name;
    for (int i = 2; taken.contains(free); i++) {
      free = name + i;
    }
    return free;
  }

  private static Field color(String id) {
    return Field.choice(
            id, "color", Stream.concat(Stream.of(ABSENT), Tint.hues().stream()).toList(), ABSENT)
        .orOther(Object::toString, text -> text);
  }

  private static Field palette(Context context) {
    List<String> known = Stream.concat(Stream.of(ABSENT), Theme.palettes().stream()).toList();
    // One that is written and not there any more is still what the file says.
    Stream<String> written =
        context.store().value(PreferencePath.of("ui", "palette")).stream()
            .filter(String.class::isInstance)
            .map(String.class::cast);
    List<String> own =
        Stream.concat(context.palettes().get().stream(), written)
            .filter(name -> !known.contains(name))
            .distinct()
            .toList();
    return Field.choice("ui.palette", "palette", known, ABSENT).orNamed(own).withHint();
  }

  private static Field span(String id, boolean optional, Object fallback) {
    List<String> words = Field.words(AgendaPreferences.NamedSpan.values());
    return Field.choice(
            id,
            "span",
            optional ? Stream.concat(Stream.of(ABSENT), words.stream()).toList() : words,
            fallback)
        .orOther(Object::toString, Panes::number);
  }

  private static Object number(String text) {
    try {
      return Long.valueOf(text.strip());
    } catch (NumberFormatException e) {
      return text;
    }
  }

  private static Field[] keywordFields() {
    return new Field[] {
      Field.text("keyword.key", ""),
      color("keyword.color"),
      Field.choice("keyword.log_enter", "log", LogMode.values(), LogMode.NONE),
      Field.choice("keyword.log_leave", "log", LogMode.values(), LogMode.NONE).withHint(),
      Field.words("keyword.requires", List.of()).withHint()
    };
  }

  /** Without effect where nothing is watched. */
  private static Field watch(OperatingSystem system) {
    Field watch = Field.flag("workspace.watch", NONE.workspace().watch());
    return SystemWakeUps.areOn(system)
        ? watch.withHint()
        : watch.withHint("hint-none").asUnavailable();
  }

  // --- The panes -------------------------------------------------------------

  private static List<Section> workspace(Context context) {
    var defaults = NONE.workspace();
    return List.of(
        Form.of(
            context,
            // The default folder is never opened, so none is shown.
            Field.of("workspace.roots", new Field.Lines(true), List.of()).withHint(),
            Field.lines("workspace.include", defaults.include()).withHint(),
            Field.lines("workspace.exclude", defaults.exclude()),
            Field.lines("workspace.archives", defaults.archives()),
            Field.whole("workspace.max_file_size_kb", defaults.maxFileSizeKb()).withHint(),
            watch(context.system())),
        new ItemList(
            context,
            new ItemList.Kind(
                "area",
                PreferencePath.of("workspace", "area"),
                item -> text(item, "name"),
                () ->
                    table(
                        "name",
                        context.messages().text("preferences.new.area"),
                        "paths",
                        List.of("**")),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.text("area.name", "").asRequired(),
                            Field.lines("area.paths", List.of()).withHint().asRequired(),
                            Field.flag("area.agenda", true))))));
  }

  private static List<Section> keywords(Context context) {
    PreferenceStore store = context.store();
    PreferencePath sequences = PreferencePath.of("todo", "sequence");
    PreferencePath keywords = PreferencePath.of("todo", "keyword");
    Function<PreferenceStore, Set<String>> words =
        from -> {
          Set<String> all = new LinkedHashSet<>();
          for (Map<?, ?> item : from.items(sequences)) {
            all.addAll(texts(item.get("active")));
            all.addAll(texts(item.get("done")));
          }
          return all;
        };
    return List.of(
        new ItemList(
            context,
            new ItemList.Kind(
                "sequence",
                sequences,
                item -> joined(item, "active") + " | " + joined(item, "done"),
                () -> {
                  Set<String> taken = words.apply(store);
                  return table(
                      "active",
                      List.of(free("NEW_STATE", taken)),
                      "done",
                      List.of(free("NEW_STATE_DONE", taken)));
                },
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.words("sequence.active", List.of()).withHint(),
                            Field.words("sequence.done", List.of()).asRequired(),
                            Field.choice(
                                    "sequence.type",
                                    "sequence",
                                    TodoPreferences.SequenceType.values(),
                                    TodoPreferences.SequenceType.SEQUENCE)
                                .withHint())))),
        new NameList(
            context.messages(),
            "keyword",
            () -> {
              Set<String> all = words.apply(store);
              if (store.value(keywords).orElse(null) instanceof Map<?, ?> table) {
                table.keySet().forEach(word -> all.add(word.toString()));
              }
              return List.copyOf(all);
            },
            false,
            word -> Form.of(context, keywords.key(word), keywordFields())),
        new CommandSection(context.renameKeyword(), context.leaveForKeyword()),
        Form.of(
            context,
            Field.flag("todo.enforce_dependencies", NONE.todo().enforceDependencies()).withHint(),
            Field.flag(
                    "todo.enforce_checkbox_dependencies", NONE.todo().enforceCheckboxDependencies())
                .withHint()),
        Form.of(context, Field.words("diagnostics.not_keywords", List.of()).withHint()));
  }

  private static List<Section> tags(Context context) {
    PreferenceStore store = context.store();
    PreferencePath tags = PreferencePath.of("tags");
    var defaults = NONE.tags();
    return List.of(
        Form.of(
            context,
            Field.words("tags.persistent", defaults.persistent()).withHint(),
            Field.flag("tags.inherit", defaults.inherit()),
            Field.words("tags.exclude_from_inheritance", defaults.excludeFromInheritance()),
            Field.whole("tags.column", defaults.column()).withHint(),
            Field.flag("tags.group_search", defaults.groupSearch()).withHint()),
        new ItemList(
            context,
            new ItemList.Kind(
                "group",
                tags.key("group"),
                item -> joined(item, "tags"),
                () -> table("tags", List.of("new_tag")),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.words("group.tags", List.of()).asRequired(),
                            Field.text("group.parent", "").withHint(),
                            Field.flag("group.exclusive", true))))),
        new NameList(
            context.messages(),
            "tag",
            () -> {
              Set<String> all = new LinkedHashSet<>();
              store.value(tags.key("persistent")).ifPresent(list -> all.addAll(texts(list)));
              for (Map<?, ?> item : store.items(tags.key("group"))) {
                if (item.get("parent") instanceof String parent) {
                  all.add(parent);
                }
                all.addAll(texts(item.get("tags")));
              }
              for (String key : List.of("key", "color")) {
                if (store.value(tags.key(key)).orElse(null) instanceof Map<?, ?> table) {
                  table.keySet().forEach(tag -> all.add(tag.toString()));
                }
              }
              return List.copyOf(all);
            },
            true,
            tag ->
                new Form(
                    context,
                    List.of(
                        new Form.Place(
                            Field.text("tag.key", "").withHint(), tags.key("key").key(tag)),
                        new Form.Place(color("tag.color"), tags.key("color").key(tag))))));
  }

  private static List<Section> priorities(Context context) {
    var defaults = NONE.priorities();
    return List.of(
        Form.of(
            context,
            Field.text("priorities.highest", defaults.highest().toString()).withHint(),
            Field.text("priorities.lowest", defaults.lowest().toString()),
            Field.text("priorities.default", defaults.standard().toString())));
  }

  private static List<Section> logging(Context context) {
    LogPreferences defaults = NONE.log();
    return List.of(
        Form.of(
            context,
            Field.choice("log.done", "log", LogMode.values(), defaults.done()),
            Field.choice("log.repeat", "log", LogMode.values(), defaults.repeat()),
            Field.choice("log.reschedule", "log", LogMode.values(), defaults.reschedule()),
            Field.choice("log.redeadline", "log", LogMode.values(), defaults.redeadline()),
            Field.text("log.into_drawer", "").withHint(),
            Field.choice("log.clock_into_drawer", "clock-drawer", List.of(true, false), true)
                .orOther(Object::toString, text -> text),
            Field.flag("log.states_order_reversed", defaults.statesOrderReversed())));
  }

  private static List<Section> formatting(Context context) {
    FormatPreferences defaults = NONE.format();
    return List.of(
        Form.of(
            context,
            Field.choice(
                    "format.day_names",
                    "day-names",
                    List.of("en"),
                    defaults.dayNames().toLanguageTag())
                .orOther(Object::toString, text -> text)
                .withHint(),
            Field.text("format.property_format", defaults.propertyFormat()).withHint(),
            Field.choice(
                "format.blank_before_new_entry",
                "blank",
                FormatPreferences.BlankBeforeEntry.values(),
                defaults.blankBeforeNewEntry()),
            Field.flag("format.adapt_indentation", defaults.adaptIndentation()),
            Field.whole("format.list_indent_offset", defaults.listIndentOffset()),
            Field.choice(
                    "startup.folded",
                    "folding",
                    StartupPreferences.Folding.values(),
                    NONE.startup().folded())
                .withHint()));
  }

  private static List<Section> ids(Context context) {
    IdPreferences defaults = NONE.ids();
    return List.of(
        Form.of(
            context,
            Field.choice("ids.ensure", "ensure", IdPreferences.Ensure.values(), defaults.ensure())
                .withHint(),
            Field.choice(
                "ids.case", "case", IdPreferences.LetterCase.values(), defaults.letterCase()),
            Field.flag("ids.link_with_id", defaults.linkWithId())));
  }

  private static List<Section> properties(Context context) {
    PreferencePath properties = PreferencePath.of("property");
    return List.of(
        new ItemList(
            context,
            new ItemList.Kind(
                "property",
                properties,
                item ->
                    item.get("label") instanceof String label
                        ? label + " (" + text(item, "key") + ")"
                        : text(item, "key"),
                () ->
                    table(
                        "key",
                        free(
                            "NEW_PROPERTY",
                            context.store().items(properties).stream()
                                .map(item -> text(item, "key").toUpperCase(Locale.ROOT))
                                .collect(Collectors.toSet()))),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.text("property.key", "").asRequired(),
                            Field.text("property.label", "").withHint(),
                            Field.choice(
                                    "property.type",
                                    "type",
                                    TypedProperty.Type.values(),
                                    TypedProperty.Type.TEXT)
                                .allowing("values", ENUM),
                            Field.lines("property.values", List.of()).withHint(),
                            Field.flag("property.inherit", false),
                            Field.flag("property.read_only", false))))));
  }

  private static Field oneOf(String id, Field.Kind kind, Object fallback, List<String> others) {
    return Field.of(id, new Field.Alternative(kind, others), fallback).withHint();
  }

  private static List<Section> views(Context context) {
    AgendaPreferences defaults = NONE.agenda();
    return List.of(
        Form.of(
            context,
            span(
                "agenda.default_span",
                false,
                ((AgendaPreferences.NamedSpan) defaults.defaultSpan()).word()),
            Field.choice(
                "agenda.week_start",
                "week-start",
                Stream.of(DayOfWeek.values())
                    .map(day -> day.name().toLowerCase(Locale.ROOT))
                    .toList(),
                defaults.weekStart().name().toLowerCase(Locale.ROOT)),
            Field.whole("agenda.day_start_hour", defaults.dayStartHour()),
            Field.whole("agenda.day_end_hour", defaults.dayEndHour()),
            Field.whole("agenda.default_event_minutes", defaults.defaultEventMinutes()),
            Field.whole("agenda.deadline_warning_days", defaults.deadlineWarningDays()).withHint(),
            Field.flag("agenda.skip_scheduled_if_done", defaults.skipScheduledIfDone()),
            Field.flag("agenda.skip_deadline_if_done", defaults.skipDeadlineIfDone()),
            Field.flag("agenda.skip_timestamp_if_done", defaults.skipTimestampIfDone()),
            Field.choice(
                "agenda.color_by",
                "color-by",
                AgendaPreferences.ColorBy.values(),
                defaults.colorBy()),
            Field.choice(
                    "agenda.dim_blocked",
                    "dim-blocked",
                    List.of(true, false, AgendaPreferences.DimBlocked.HIDE_WORD),
                    true)
                .withHint(),
            Field.of(
                "agenda.log_mode",
                new Field.Checks("log-mode", Field.words(LogRecordKind.values())),
                List.of()),
            Field.choice(
                    "agenda.diary_date_style",
                    "diary-date-style",
                    AgendaPreferences.DiaryDateStyle.values(),
                    defaults.diaryDateStyle())
                .withHint()),
        new ItemList(
            context,
            new ItemList.Kind(
                "holiday",
                PreferencePath.of("agenda", "holiday"),
                item -> text(item, "name"),
                () ->
                    table(
                        "name",
                        context.messages().text("preferences.new.holiday"),
                        "date",
                        "01-01"),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.text("holiday.name", "").asRequired(),
                            oneOf("holiday.date", new Field.Text(), "", List.of("float", "easter")),
                            oneOf(
                                "holiday.float",
                                new Field.Weekday(),
                                Map.of(),
                                List.of("date", "easter")),
                            oneOf(
                                "holiday.easter",
                                new Field.Whole(),
                                "",
                                List.of("date", "float")))))),
        Form.of(
            context,
            Field.whole("agenda.habit.preceding_days", defaults.habit().precedingDays()),
            Field.whole("agenda.habit.following_days", defaults.habit().followingDays()),
            Field.flag("agenda.habit.only_for_today", defaults.habit().onlyForToday()).withHint(),
            Field.flag("agenda.habit.show_all_today", defaults.habit().showAllToday()).withHint()),
        Form.of(
            context,
            Field.flag("calendar.system_events", NONE.calendar().systemEvents()).withHint(),
            Field.lines("calendar.system_calendars", NONE.calendar().systemCalendars()).withHint(),
            Field.lines("calendar.ics", NONE.calendar().ics()).withHint()),
        new StateLine(context.systemCalendar()),
        Form.of(
            context,
            Field.text("projects.match", NONE.projects().match()).withHint(),
            Field.words("projects.next_keywords", NONE.projects().nextKeywords()).withHint(),
            Field.words("projects.next_tags", NONE.projects().nextTags()).withHint(),
            Field.text("projects.next_text", NONE.projects().nextText()).withHint()),
        new ItemList(
            context,
            new ItemList.Kind(
                "view",
                PreferencePath.of("view"),
                item -> text(item, "name"),
                () ->
                    table(
                        "name",
                        context.messages().text("preferences.new.view"),
                        "block",
                        List.of(newBlock())),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.text("view.name", "").withHint().asRequired(),
                            Field.text("view.key", "").withHint()),
                        blocks(context, path.key("block"))))));
  }

  private static Map<String, Object> newBlock() {
    return table("query", "not done");
  }

  private static ItemList blocks(Context context, PreferencePath path) {
    String property = "property:";
    return new ItemList(
        context,
        new ItemList.Kind(
            "block",
            path,
            item ->
                Stream.of(text(item, "title"), text(item, "query"))
                    .filter(text -> !text.isBlank())
                    .findFirst()
                    .orElse(""),
            Panes::newBlock,
            block ->
                List.of(
                    Form.of(
                        context,
                        block,
                        Field.text("block.title", ""),
                        Field.text("block.query", "").withHint(),
                        span("block.agenda", true, ABSENT),
                        Field.choice(
                                "block.group_by",
                                "group",
                                ViewPreferences.NamedGroup.values(),
                                ViewPreferences.NamedGroup.NONE)
                            .orOther(
                                value -> value.toString().replaceFirst("^" + property, ""),
                                key -> property + key.strip()),
                        Field.words("block.sort", List.of()).withHint(),
                        Field.words("block.columns", List.of()).withHint(),
                        Field.text("block.sum", "").withHint(),
                        Field.text("block.period", "").withHint()))));
  }

  private static List<Section> capture(Context context) {
    List<String> positions = Field.words(CapturePreferences.Position.values());
    CapturePreferences.DateChoice[] dates = CapturePreferences.DateChoice.values();
    return List.of(
        Form.of(
            context,
            Field.choice(
                "capture.position",
                "position",
                CapturePreferences.Position.values(),
                NONE.capture().position())),
        new ItemList(
            context,
            new ItemList.Kind(
                "template",
                PreferencePath.of("capture", "template"),
                item -> text(item, "name"),
                () ->
                    table(
                        "name",
                        context.messages().text("preferences.new.template"),
                        "target",
                        table("ask", true)),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.text("template.name", "").asRequired(),
                            Field.text("template.key", "").withHint(),
                            Field.of("template.target", new Field.Target(), Map.of()).asRequired(),
                            Field.choice(
                                "template.position",
                                "position",
                                Stream.concat(Stream.of(ABSENT), positions.stream()).toList(),
                                ABSENT),
                            Field.text("template.keyword", "").withHint(),
                            Field.words("template.tags", List.of()),
                            Field.choice(
                                "template.scheduled",
                                "date",
                                dates,
                                CapturePreferences.DateChoice.NONE),
                            Field.choice(
                                "template.deadline",
                                "date",
                                dates,
                                CapturePreferences.DateChoice.NONE),
                            Field.of("template.properties", new Field.Pairs(), Map.of()).withHint(),
                            Field.of("template.body", new Field.Body(), ""))))));
  }

  private static List<Section> refile(Context context) {
    return List.of(
        Form.of(context, Field.text("archive.location", NONE.archive().location()).withHint()),
        new ItemList(
            context,
            new ItemList.Kind(
                "target",
                PreferencePath.of("refile", "targets"),
                item ->
                    context
                        .messages()
                        .text("preferences.target.summary", String.valueOf(item.get("max_level"))),
                () -> table("scope", RefilePreferences.Scope.WORKSPACE.word(), "max_level", 1L),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.choice(
                                    "target.scope",
                                    "scope",
                                    RefilePreferences.Scope.values(),
                                    RefilePreferences.Scope.WORKSPACE)
                                .asRequired(),
                            Field.whole("target.max_level", 1).asRequired())))));
  }

  private static List<Section> notes(Context context) {
    NotePreferences defaults = NONE.notes();
    NotePreferences.Daily daily = defaults.daily();
    return List.of(
        Form.of(
            context,
            Field.lines("notes.roots", defaults.roots()).withHint(),
            Field.lines("notes.new_note_template", defaults.newNoteTemplate()),
            Field.flag("notes.file_id", defaults.fileId()),
            Field.text("notes.file_name", defaults.fileName()),
            Field.choice(
                "notes.slug_separator",
                "slug_separator",
                NotePreferences.SlugSeparator.values(),
                defaults.slugSeparator()),
            Field.choice(
                "notes.daily.mode", "daily", NotePreferences.DailyMode.values(), daily.mode()),
            Field.text("notes.daily.directory", daily.directory()),
            Field.text("notes.daily.file_name", daily.fileName()),
            Field.lines("notes.daily.template", daily.template()),
            Field.text("notes.daily.datetree_file", daily.datetreeFile()),
            Field.lines("notes.daily.also_named", daily.alsoNamed()).withHint(),
            Field.text("notes.daily.entry", daily.entry()),
            Field.choice(
                "notes.daily.entry_under",
                "entry_under",
                NotePreferences.EntryUnder.values(),
                daily.entryUnder()),
            Field.choice(
                    "notes.daily.tasks",
                    "day_tasks",
                    NotePreferences.DayTasks.values(),
                    daily.tasks())
                .withHint()),
        noteKinds(context),
        periodic(context, NotePeriod.WEEK),
        periodic(context, NotePeriod.MONTH),
        periodic(context, NotePeriod.YEAR));
  }

  private static Section noteKinds(Context context) {
    PreferencePath kinds = PreferencePath.of("notes", "kind");
    return new ItemList(
        context,
        new ItemList.Kind(
            "note-kind",
            kinds,
            item -> text(item, "name"),
            () ->
                table(
                    "name",
                    free(
                        context.messages().text("preferences.new.note-kind"),
                        context.store().items(kinds).stream()
                            .map(item -> text(item, "name"))
                            .collect(Collectors.toSet()))),
            path ->
                List.of(
                    Form.of(
                        context,
                        path,
                        Field.text("notes.kind.name", "").asRequired(),
                        Field.text("notes.kind.directory", "").withHint(),
                        // Without them they are those of all new notes, whatever these are now.
                        Field.text("notes.kind.file_name", "").withHint(),
                        Field.lines("notes.kind.template", List.of()).withHint()))));
  }

  private static Section periodic(Context context, NotePeriod period) {
    NotePreferences.Periodic defaults = NONE.notes().of(period);
    String path = "notes." + period.word() + ".";
    return Form.of(
        context,
        Field.choice(path + "mode", "period", NotePreferences.PeriodMode.values(), defaults.mode()),
        Field.text(path + "directory", defaults.directory()),
        Field.text(path + "file_name", defaults.fileName()),
        Field.lines(path + "template", defaults.template()),
        Field.text(path + "datetree_file", defaults.datetreeFile()),
        Field.lines(path + "also_named", defaults.alsoNamed()));
  }

  private static List<Section> sync(Context context) {
    return List.of(
        new ItemList(
            context,
            new ItemList.Kind(
                "reminder",
                PreferencePath.of("reminder"),
                item -> text(item, "query"),
                () -> table("query", "sched:any or dead:any"),
                path ->
                    List.of(
                        Form.of(
                            context,
                            path,
                            Field.text("reminder.query", "").asRequired(),
                            Field.words("reminder.before", List.of()).withHint(),
                            Field.text("reminder.all_day_at", "09:00"))))),
        Form.of(
            context,
            Field.flag("ui.notifications", NONE.ui().notifications())
                .withHint(
                    switch (context.place().get()) {
                      case MENU_BAR -> "hint";
                      case TRAY -> "hint-tray";
                      case NONE -> "hint-none";
                    })),
        new StateLine(context.notifications()),
        Form.of(
            context,
            Field.flag("git.enabled", NONE.git().enabled()),
            Field.text("git.repository", NONE.git().repository()),
            Field.text("git.commit_message", NONE.git().commitMessage()),
            Field.flag("ical.enabled", NONE.ical().enabled()),
            Field.text("ical.output", NONE.ical().output()),
            Field.text("ical.include", NONE.ical().include()),
            Field.flag("ical.include_holidays", NONE.ical().includeHolidays())));
  }

  private static List<Section> safety(Context context) {
    return List.of(
        Form.of(
            context,
            Field.flag("safety.dry_run", NONE.safety().dryRun()).withHint(),
            Field.whole("safety.backup_keep_days", NONE.safety().backupKeepDays()).withHint(),
            Field.whole("safety.backup_keep_count", NONE.safety().backupKeepCount()),
            Field.choice(
                "emacs.lock_files",
                "lock",
                EmacsPreferences.LockFiles.values(),
                NONE.emacs().lockFiles())));
  }

  private static List<Section> userInterface(Context context) {
    InterfacePreferences defaults = NONE.ui();
    Place place = context.place().get();
    Field item = Field.flag("ui.menu_bar_item", defaults.menuBarItem());
    Field shortcut = Field.text("ui.global_capture_shortcut", "");
    return List.of(
        Form.of(
            context,
            Field.choice(
                "ui.theme", "theme", InterfacePreferences.Theme.values(), defaults.theme()),
            palette(context),
            Field.choice(
                    "ui.layout", "layout", InterfacePreferences.Layout.values(), defaults.layout())
                .withHint(),
            Field.choice(
                    "ui.language",
                    "language",
                    InterfacePreferences.Language.values(),
                    defaults.language())
                .withHint(),
            Field.choice(
                "ui.density", "density", InterfacePreferences.Density.values(), defaults.density()),
            Field.of("ui.font_scale", new Field.Decimal(), defaults.fontScale()),
            Field.text("ui.user_stylesheet", "").withHint(),
            switch (place) {
              case MENU_BAR -> item.withHint();
              case TRAY -> item.withName("tray").withHint("hint-tray");
              case NONE -> item.withHint("hint-none");
            },
            place.hasShortcut()
                ? shortcut.withHint()
                : shortcut.withHint("hint-none").asUnavailable(),
            Field.of(
                    "ui.sidebar.groups",
                    new Field.Order(
                        "sidebar-groups", Field.words(SidebarPreferences.Group.values())),
                    Field.words(SidebarPreferences.Group.values()))
                .withHint(),
            Field.choice(
                "ui.sidebar.notes",
                "notes-layout",
                SidebarPreferences.NotesLayout.values(),
                defaults.sidebar().notes()),
            Field.choice(
                "ui.strip.side",
                "strip-side",
                StripPreferences.Side.values(),
                defaults.strip().side()),
            Field.flag("ui.strip.on_top", defaults.strip().onTop()),
            Field.choice(
                "editor.keymap",
                "keymap",
                EditorPreferences.Keymap.values(),
                NONE.editor().keymap()),
            Field.choice(
                    "editor.inline_images",
                    "images",
                    EditorPreferences.InlineImages.values(),
                    NONE.editor().inlineImages())
                .withHint(),
            Field.text("attach.directory", NONE.attach().directory()).withHint(),
            Field.words("attach.open_extensions", List.of()).withHint()));
  }
}
