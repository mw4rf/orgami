package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.preferences.CapturePreferences.DateChoice;
import orgami.engine.preferences.CapturePreferences.Position;
import orgami.engine.preferences.CapturePreferences.Target;
import orgami.engine.preferences.CapturePreferences.Template;
import orgami.engine.preferences.LogPreferences.ClockDrawer;
import orgami.engine.preferences.PriorityPreferences.Priority;
import orgami.engine.preferences.ReminderPreferences.LeadTime;
import orgami.engine.preferences.ReminderPreferences.Unit;
import orgami.engine.preferences.TodoPreferences.Keyword;
import orgami.engine.preferences.TodoPreferences.RepeatToState;
import orgami.engine.preferences.TodoPreferences.Sequence;
import orgami.engine.preferences.TodoPreferences.SequenceType;
import orgami.engine.preferences.ViewPreferences.Block;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

class PreferencesReaderTest {
  private final PreferencesReader reader = new PreferencesReader();

  @ParameterizedTest
  @ValueSource(strings = {Texts.SAMPLE, Texts.CONFIG_DOCUMENT, Texts.EVERY_KEY})
  void completeFileHasNoErrorAndNoUnknownKey(String resource) {
    assertEquals(List.of(), Files.problems(reader.read(Texts.bytes(resource))));
  }

  @Test
  void sampleIsRead() {
    PreferencesResult read = reader.read(Texts.bytes(Texts.SAMPLE));
    Preferences sample = read.preferences();

    assertEquals(List.of(), read.problems());
    assertEquals(7, sample.todo().sequences().getFirst().active().size());
    assertEquals(4, sample.todo().sequences().getFirst().done().size());
    assertEquals(9, sample.todo().keywords().size());
    assertEquals(20, sample.tags().persistent().size());
    assertEquals(6, sample.properties().size());
    assertEquals(
        List.of(1, 1, 1, 2), sample.views().stream().map(view -> view.blocks().size()).toList());
    assertEquals(4, sample.capture().templates().size());
    assertEquals(2, sample.reminders().size());
    assertEquals(new ClockDrawer.Named("LOGBOOK"), sample.log().clockIntoDrawer());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "\n", "# nothing\n", "[log]\n[ui]\n[todo.keyword]\n", "\ufeff"})
  void textWithoutValueGivesTheDefaults(String text) {
    assertEquals(new PreferencesResult(Preferences.DEFAULTS, List.of()), reader.read(text));
  }

  /** CONFIG.md shows the built-in values, except in the sections that are examples. */
  @Test
  void configDocumentShowsTheDefaults() {
    Preferences shown = reader.read(Texts.bytes(Texts.CONFIG_DOCUMENT)).preferences();
    Preferences defaults = Preferences.DEFAULTS;

    assertEquals(defaults.diagnostics(), shown.diagnostics());
    assertEquals(defaults.workspace().roots(), shown.workspace().roots());
    assertEquals(defaults.workspace().include(), shown.workspace().include());
    assertEquals(defaults.workspace().exclude(), shown.workspace().exclude());
    assertEquals(defaults.workspace().archives(), shown.workspace().archives());
    assertEquals(defaults.workspace().maxFileSizeKb(), shown.workspace().maxFileSizeKb());
    assertEquals(defaults.workspace().watch(), shown.workspace().watch());
    assertEquals(defaults.todo().sequences(), shown.todo().sequences());
    assertEquals(defaults.tags().column(), shown.tags().column());
    assertEquals(defaults.priorities(), shown.priorities());
    assertEquals(defaults.log(), shown.log());
    assertEquals(defaults.format(), shown.format());
    assertEquals(defaults.ids(), shown.ids());
    assertEquals(defaults.startup(), shown.startup());
    assertEquals(defaults.agenda(), shown.agenda());
    assertEquals(defaults.capture().position(), shown.capture().position());
    assertEquals(defaults.archive(), shown.archive());
    assertEquals(defaults.attach(), shown.attach());
    assertEquals(defaults.notes(), shown.notes());
    assertEquals(defaults.git(), shown.git());
    assertEquals(defaults.history(), shown.history());
    assertEquals(defaults.ical(), shown.ical());
    assertEquals(defaults.calendar(), shown.calendar());
    assertEquals(defaults.safety(), shown.safety());
    assertEquals(defaults.emacs(), shown.emacs());
    assertEquals(defaults.ui(), shown.ui());
    assertEquals(defaults.editor(), shown.editor());
    assertEquals(defaults.checkboxes(), shown.checkboxes());
    assertEquals(defaults.clock(), shown.clock());
    assertEquals(defaults.durations(), shown.durations());
    assertEquals(defaults.dates(), shown.dates());
    assertEquals(defaults.lists(), shown.lists());
    assertEquals(defaults.search(), shown.search());
    assertEquals(defaults.commandPalette(), shown.commandPalette());
    assertEquals(defaults.edit(), shown.edit());
    assertEquals(defaults.links(), shown.links());
    assertEquals(defaults.notifications(), shown.notifications());
    assertEquals(defaults.menuBar(), shown.menuBar());
    assertEquals(defaults.report(), shown.report());
  }

  @Test
  void everyKeyIsRead() {
    Preferences expected =
        new Preferences(
            new WorkspacePreferences(
                List.of("~/a", "~/b"),
                List.of("*.txt"),
                List.of("old/**"),
                List.of("*.old"),
                1,
                false,
                7,
                11,
                List.of(
                    new WorkspacePreferences.Area(
                        "Garden", List.of("garden/**", "plants.txt"), false))),
            new TodoPreferences(
                List.of(
                    new Sequence(SequenceType.TYPE, List.of("SEED", "GROW"), List.of("EATEN")),
                    new Sequence(SequenceType.SEQUENCE, List.of(), List.of("LOST"))),
                Map.of(
                    "SEED",
                    new Keyword(
                        Optional.of("s"),
                        Optional.of("#00Ff7f"),
                        LogMode.TIME,
                        LogMode.NOTE,
                        List.of("Area", "Depth"))),
                true,
                true,
                new RepeatToState.Named("GROW")),
            new CheckboxPreferences(false),
            new TagPreferences(
                List.of("été", "@home"),
                false,
                List.of("été"),
                0,
                List.of(
                    new TagPreferences.Group(
                        false, Optional.of("weather"), List.of("sun", "shade"))),
                false,
                Map.of("@home", "h"),
                Map.of("été", "gold")),
            new PriorityPreferences(new Priority(1), new Priority(64), new Priority(10)),
            new LogPreferences(
                LogMode.NOTE,
                Optional.of("NOTES"),
                LogMode.TIME,
                LogMode.NOTE,
                LogMode.NONE,
                false,
                new ClockDrawer.Named("CLOCK"),
                LogMode.TIME,
                true,
                false,
                true),
            new ClockPreferences(
                ClockPreferences.WhenAnotherRuns.STOP,
                true,
                5,
                false,
                Optional.of("GROW"),
                Optional.of("SEED"),
                ClockPreferences.AtQuit.ASK),
            new FormatPreferences(
                Locale.FRENCH,
                "%s = %s",
                FormatPreferences.BlankBeforeEntry.ALWAYS,
                true,
                2,
                FormatPreferences.DurationDisplay.DAYS),
            new DurationPreferences(8, 5),
            new IdPreferences(IdPreferences.Ensure.TOUCHED, IdPreferences.LetterCase.UPPER, true),
            new StartupPreferences(StartupPreferences.Folding.CONTENT),
            new DatePreferences(
                DatePreferences.Format.ISO,
                DatePreferences.Clock.HOURS_12,
                false,
                0,
                false,
                DatePreferences.StartOn.TOMORROW,
                List.of(DatePreferences.Shortcut.WEEKEND, DatePreferences.Shortcut.TODAY)),
            List.of(
                new TypedProperty(
                    "Area", "Surface", TypedProperty.Type.DECIMAL, List.of(), true, true),
                new TypedProperty(
                    "Depth",
                    "Depth",
                    TypedProperty.Type.ENUM,
                    List.of("low", "high"),
                    false,
                    false)),
            new AgendaPreferences(
                -3,
                true,
                true,
                true,
                90,
                0,
                AgendaPreferences.FutureRepeats.NEXT,
                AgendaPreferences.ScheduledBesideDeadline.HIDDEN_IF_PAST,
                AgendaPreferences.NamedWarning.FROM_SCHEDULED,
                false,
                false,
                true,
                DayOfWeek.SUNDAY,
                new AgendaPreferences.Days(10),
                0,
                24,
                5,
                45,
                EnumSet.of(LogRecordKind.CLOSED, LogRecordKind.STATE),
                AgendaPreferences.ColorBy.TAG,
                Map.of("garden", "green", "at home", "#2f7f5f"),
                AgendaPreferences.DimBlocked.HIDE,
                AgendaPreferences.DiaryDateStyle.ISO,
                new HabitPreferences(30, 0, false, true, OptionalInt.of(12)),
                List.of(
                    new Holiday("Midsummer", new Holiday.OnDate(MonthDay.of(6, 24))),
                    new Holiday("Harvest", new Holiday.OnWeekday(9, DayOfWeek.SUNDAY, -1)),
                    new Holiday("Eve of Easter", new Holiday.FromEaster(-1)))),
            List.of(
                new ViewPreferences(
                    "Plants",
                    Optional.of("gp"),
                    List.of(
                        new Block(
                            "By area",
                            "todo:GROW",
                            Optional.empty(),
                            new ViewPreferences.PropertyGroup("Depth"),
                            List.of("scheduled"),
                            List.of("Depth"),
                            Optional.of("Area"),
                            Optional.of("closed:last-month")),
                        new Block(
                            "",
                            "",
                            Optional.of(new AgendaPreferences.Days(3)),
                            NamedGroup.MONTH,
                            List.of(),
                            List.of(),
                            Optional.empty())))),
            new ListPreferences(
                ListPreferences.Tags.ALL,
                false,
                false,
                List.of(ListPreferences.Date.DEADLINE, ListPreferences.Date.CLOSED),
                ListPreferences.DoneStyle.STRIKE,
                ListPreferences.KeywordClick.NEXT,
                ListPreferences.OpenIn.INSPECTOR,
                ListPreferences.OpenWith.CLICK,
                List.of("-priority", "Area"),
                OptionalInt.of(5),
                false,
                false),
            new SearchPreferences(
                NamedGroup.CATEGORY,
                SearchPreferences.Kind.TASKS,
                false,
                SearchPreferences.LetterCase.SMART,
                true),
            new CommandPalettePreferences(
                14,
                List.of(
                    CommandPalettePreferences.Group.ENTRIES,
                    CommandPalettePreferences.Group.ACTIONS)),
            new EditPreferences(50, EditPreferences.ConfirmDelete.WITH_CHILDREN),
            new ProjectPreferences("tag:project", List.of("GROW", "*"), List.of("*"), "now"),
            new CapturePreferences(
                Position.ASK,
                Position.LAST_CHILD,
                Optional.of("Diary"),
                Optional.of("SEED"),
                List.of("sun"),
                CapturePreferences.Suggestion.FIRST_FILE,
                3,
                CapturePreferences.After.SHOW,
                false,
                false,
                List.of(
                    new Template(
                        "Under a heading",
                        Optional.of("u"),
                        new Target.InFile("garden.txt", List.of("North", "Wall")),
                        Optional.of("SEED"),
                        List.of("sun"),
                        DateChoice.TODAY,
                        DateChoice.ASK,
                        Map.of("Depth", "low"),
                        "Line one\n",
                        Optional.of(Position.LAST_CHILD)),
                    plainTemplate("Diary", new Target.InDateTree("diary.txt", List.of("Log"))),
                    plainTemplate("Here", new Target.UnderSelected()),
                    plainTemplate("Anywhere", new Target.Asked()))),
            new RefilePreferences(
                List.of(new RefilePreferences.Target(RefilePreferences.Scope.WORKSPACE, 2)),
                RefilePreferences.Position.FIRST_CHILD,
                RefilePreferences.ShownPath.PATH,
                0,
                false,
                true),
            new ArchivePreferences(
                "::* Old",
                List.of(ArchivePreferences.Context.LTAGS, ArchivePreferences.Context.TIME),
                true,
                ArchivePreferences.InheritedTags.ALWAYS,
                true,
                false),
            new AttachPreferences("files", List.of("html", "7z")),
            new NotePreferences(
                List.of("n"),
                List.of(),
                false,
                "{yyyy}{slug}.org",
                NotePreferences.SlugSeparator.UNDERSCORE,
                List.of(
                    new NotePreferences.Kind(
                        "Walk", "walks/long", "{slug}-{dd}.org", List.of("* {title}"))),
                new NotePreferences.Daily(
                    NotePreferences.DailyMode.DATETREE,
                    "d",
                    "{dd}.txt",
                    List.of("x"),
                    "days.txt",
                    List.of("{MM}{dd}.org"),
                    "** {text}",
                    NotePreferences.EntryUnder.FIRST_HEADING,
                    NotePreferences.DayTasks.SHOW,
                    9,
                    NotePreferences.CarryOver.OFF,
                    7,
                    List.of("Depth", "Area")),
                new NotePreferences.Periodic(
                    NotePreferences.PeriodMode.FILE,
                    "w",
                    "{xxxx}{ww}.org",
                    List.of("week {ww}"),
                    "weeks.org",
                    List.of("{yyyy}{MM}{dd}.org")),
                new NotePreferences.Periodic(
                    NotePreferences.PeriodMode.DATETREE,
                    "m",
                    "{MM}.org",
                    List.of("{now}"),
                    "months.org",
                    List.of("m{MM}.org")),
                new NotePreferences.Periodic(
                    NotePreferences.PeriodMode.FILE,
                    "y",
                    "y{yyyy}.org",
                    List.of("{id}"),
                    "years.org",
                    List.of("{yyyy}.txt"))),
            new LinkPreferences(LinkPreferences.FilePaths.ABSOLUTE, false, 5, 8),
            List.of(
                new ReminderPreferences(
                    "tag:sun",
                    List.of(
                        new LeadTime(90, Unit.MINUTE),
                        new LeadTime(2, Unit.HOUR),
                        new LeadTime(1, Unit.DAY),
                        new LeadTime(3, Unit.WEEK)),
                    LocalTime.of(23, 59),
                    false,
                    List.of(
                        ReminderPreferences.DateKind.DEADLINE,
                        ReminderPreferences.DateKind.TIMESTAMP))),
            new NotificationPreferences(
                false,
                false,
                false,
                2,
                5,
                Optional.of(new QuietHours(LocalTime.of(22, 0), LocalTime.of(7, 30))),
                List.of(new LeadTime(10, Unit.MINUTE), new LeadTime(1, Unit.DAY))),
            new MenuBarPreferences(
                List.of(
                    MenuBarPreferences.Line.SCHEDULED,
                    MenuBarPreferences.Line.LATE,
                    MenuBarPreferences.Line.DIARY),
                9,
                45,
                "Plants"),
            new GitPreferences(
                true,
                "~/garden",
                "~/tools/git",
                GitPreferences.Environment.INHERIT,
                GitPreferences.Rhythm.MANUAL,
                12,
                GitPreferences.Rhythm.MANUAL,
                0,
                3,
                false,
                false,
                "{summary}: watered {count} on {yyyy}-{MM}-{dd} {HH}:{mm} at {host}"),
            new HistoryPreferences(false, HistoryPreferences.Compare.NOW, 60, 25),
            new IcalPreferences(
                true,
                "~/garden.ics",
                "tag:shade",
                true,
                List.of(IcalPreferences.DateKind.SCHEDULED, IcalPreferences.DateKind.DIARY),
                "To do: ",
                "Due: ",
                List.of(IcalPreferences.Category.CATEGORY, IcalPreferences.Category.OWN_TAGS),
                90,
                15,
                true),
            new ReportPreferences(ReportPreferences.Separator.SEMICOLON, true),
            new CalendarPreferences(
                true,
                true,
                List.of("Garden club", "Été"),
                List.of("~/calendars", "work.ics"),
                List.of("Birthdays"),
                false,
                false,
                false,
                CalendarPreferences.View.MONTH,
                CalendarPreferences.ReopenAt.LAST,
                4,
                "todo:NEXT and sched:none",
                false,
                List.of(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY),
                true,
                new CalendarHours(
                    CalendarHours.OpenAt.NOW,
                    false,
                    false,
                    6,
                    CalendarHours.Deadlines.WITH_ALL_DAY,
                    3,
                    true),
                new CalendarWeek(CalendarWeek.Style.LINES, CalendarWeek.StartsOn.TODAY, false),
                new CalendarMonth(
                    false,
                    CalendarMonth.Weeks.NEEDED,
                    true,
                    CalendarMonth.OtherMonths.HIDDEN,
                    false,
                    false),
                new CalendarList(true, 30),
                new CalendarYear(List.of(1, 3, 6, 10), CalendarYear.Opens.WEEK),
                new CalendarEntries(
                    CalendarEntries.DoneLook.STRIKE, List.of(CalendarEntries.Detail.KEYWORD)),
                new CalendarGestures(
                    30, 10, false, CalendarGestures.OpenWith.CLICK, false, true, false),
                new CalendarReminders(true, 0),
                List.of(
                    new CalendarSubscription(
                        "webcal://example.org/garden.ics?key=Zqx",
                        Optional.of("Garden"),
                        Optional.of("#3366CC"),
                        5,
                        false),
                    new CalendarSubscription(
                        "http://localhost:8080/", Optional.empty(), Optional.empty(), 60, true))),
            new SafetyPreferences(1, 2, true),
            new EmacsPreferences(EmacsPreferences.LockFiles.REFUSE),
            new InterfacePreferences(
                InterfacePreferences.Theme.DARK,
                Optional.of("~/my.css"),
                InterfacePreferences.Language.FRENCH,
                InterfacePreferences.Density.COMPACT,
                "moss",
                InterfacePreferences.Layout.PLANNER,
                2.0,
                new FontPreferences("Serif", "SansSerif", "Monospaced", 1.5, 0.5, 2),
                false,
                false,
                Optional.of("Cmd-Shift-N"),
                InterfacePreferences.StartPage.CALENDAR,
                List.of(InterfacePreferences.Tab.WIKI, InterfacePreferences.Tab.JOURNAL),
                List.of(
                    InterfacePreferences.HeaderView.WEEK, InterfacePreferences.HeaderView.MONTH),
                List.of(InterfacePreferences.StatusItem.FILE, InterfacePreferences.StatusItem.ZOOM),
                900,
                20,
                new SidebarPreferences(
                    List.of(
                        SidebarPreferences.Group.NOTES,
                        SidebarPreferences.Group.VIEWS,
                        SidebarPreferences.Group.RECENT,
                        SidebarPreferences.Group.CALENDARS),
                    SidebarPreferences.NotesLayout.FLAT,
                    false,
                    20,
                    SidebarPreferences.CategoriesOrder.COUNT,
                    SidebarPreferences.Side.RIGHT,
                    List.of(SidebarPreferences.MonthMark.NOTES)),
                new InspectorPreferences(
                    List.of(
                        InspectorPreferences.Section.TAGS,
                        InspectorPreferences.Section.STATE,
                        InspectorPreferences.Section.LOG),
                    true),
                new OutlinePreferences(true, 5),
                new StripPreferences(StripPreferences.Side.LEFT, true),
                new PagePreferences(
                    false,
                    PagePreferences.Sections.STARTUP,
                    List.of(PagePreferences.Fact.STATE, PagePreferences.Fact.DATES),
                    true,
                    45),
                new JournalPreferences(
                    List.of(
                        JournalPreferences.NamedPart.TO_DO,
                        JournalPreferences.NamedPart.SYSTEM_REMINDERS,
                        JournalPreferences.NamedPart.SCHEDULE,
                        new JournalPreferences.Section(
                            "Phone", "tag:phone", JournalPreferences.On.EVERY_DAY)),
                    JournalPreferences.LineDetail.CATEGORY,
                    Optional.of("todo:GROW"),
                    JournalPreferences.ScheduledBeforeDeadline.LATE,
                    List.of(JournalPreferences.Done.CLOSED, JournalPreferences.Done.NOTE),
                    List.of(JournalPreferences.Linked.DATES),
                    false,
                    JournalPreferences.StreamOrder.OLDEST_FIRST),
                new MenuPreferences(true, MenuPreferences.Form.BUTTON)),
            new EditorPreferences(
                EditorPreferences.Keymap.VIM,
                EditorPreferences.InlineImages.ALWAYS,
                false,
                false,
                320,
                false,
                true,
                false,
                false,
                true,
                true,
                false,
                false,
                EditorPreferences.TabWrites.SPACES,
                false,
                EditorPreferences.Caret.BLOCK,
                false,
                false,
                false,
                EditorPreferences.SearchCase.EXACT,
                false,
                80,
                true,
                EditorPreferences.LineNumbers.RELATIVE,
                true,
                true,
                EditorPreferences.EmptyItem.END_LIST,
                30),
            new DiagnosticPreferences(
                List.of("GARDEN", "ÉTÉ"), List.of("unknown-tag", "diary-expression")),
            Map.of("capture", "Cmd-J", "go to today", "Cmd-0"));

    assertEquals(expected, reader.read(Texts.bytes(Texts.EVERY_KEY)).preferences());
  }

  private static Template plainTemplate(String name, Target target) {
    return new Template(
        name,
        Optional.empty(),
        target,
        Optional.empty(),
        List.of(),
        DateChoice.NONE,
        DateChoice.NONE,
        Map.of(),
        "",
        Optional.empty());
  }

  @Test
  void clockDrawerAcceptsFourForms() {
    assertEquals(new ClockDrawer.SameAsLog(), clockDrawer("true"));
    assertEquals(new ClockDrawer.Body(), clockDrawer("false"));
    assertEquals(new ClockDrawer.Body(), clockDrawer("\"\""));
    assertEquals(new ClockDrawer.Named("C"), clockDrawer("\"C\""));
    assertEquals(new ClockDrawer.FromLine(2), clockDrawer("2"));
  }

  @Test
  void stateAfterACompletion() {
    assertEquals(new RepeatToState.First(), repeatToState(""));
    assertEquals(new RepeatToState.Previous(), repeatToState("previous"));
    assertEquals(new RepeatToState.Named("DONE"), repeatToState("DONE"));
  }

  private RepeatToState repeatToState(String value) {
    return reader
        .read("todo.repeat_to_state = \"" + value + "\"")
        .preferences()
        .todo()
        .repeatToState();
  }

  @Test
  void anEmptyListOfWhatAnArchivedEntryKeepsIsNoDefault() {
    assertEquals(List.of(), reader.read("archive.context = []").preferences().archive().context());
  }

  private ClockDrawer clockDrawer(String value) {
    PreferencesResult result = reader.read("[log]\nclock_into_drawer = " + value);
    assertEquals(List.of(), result.problems());
    return result.preferences().log().clockIntoDrawer();
  }

  @Test
  void foldingAcceptsTheSynonymsOfOrg() {
    assertEquals(
        reader.read("startup.folded = 'overview'"), reader.read("startup.folded = 'fold'"));
    assertEquals(
        reader.read("startup.folded = 'showall'"), reader.read("startup.folded = 'nofold'"));
  }

  @ParameterizedTest
  @EnumSource
  void eachLayoutHasItsWord(InterfacePreferences.Layout layout) {
    PreferencesResult result = reader.read("[ui]\nlayout = \"" + layout.word() + "\"\n");

    assertEquals(List.of(), result.problems());
    assertEquals(layout, result.preferences().ui().layout());
  }

  @ParameterizedTest
  @EnumSource
  void eachSideOfTheStripHasItsWord(StripPreferences.Side side) {
    PreferencesResult result = reader.read("[ui.strip]\nside = \"" + side.word() + "\"\n");

    assertEquals(List.of(), result.problems());
    assertEquals(new StripPreferences(side, false), result.preferences().ui().strip());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "/usr/bin/git",
        "~/bin/git",
        "/a folder/git",
        "C:/Program Files/Git/cmd/git.exe",
        "c:\\\\git\\\\git.exe"
      })
  void theProgramOfGitIsAWholePathOrNothing(String path) {
    PreferencesResult result = reader.read("git.executable = \"" + path + "\"\n");

    assertEquals(List.of(), result.problems());
    assertEquals(path.replace("\\\\", "\\"), result.preferences().git().executable());
  }

  @ParameterizedTest
  @ValueSource(strings = {"bin/git", "./git", "../git", "/usr/bin/", "/", "C:/", "/a\\u0000b"})
  void anotherTextIsNoProgramOfGit(String path) {
    PreferencesResult result = reader.read("\ngit.executable = \"" + path + "\"\n");

    assertEquals(1, result.errors().size());
    assertEquals("git.executable", result.errors().getFirst().path());
    assertEquals(2, result.errors().getFirst().line());
    assertEquals(18, result.errors().getFirst().column());
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 5, 1440})
  void theRemoteIsLookedAtAtTheLimitsToo(int minutes) {
    PreferencesResult result = reader.read("git.fetch_minutes = " + minutes);

    assertEquals(List.of(), result.problems());
    assertEquals(minutes, result.preferences().git().fetchMinutes());
  }

  @Test
  void theWindowIsTheJournalUnlessTheFileSaysOtherwise() {
    InterfacePreferences ui = reader.read("[ui]\ntheme = \"dark\"\n").preferences().ui();

    assertEquals(InterfacePreferences.Layout.JOURNAL, ui.layout());
    assertEquals("", ui.palette());
    assertEquals(new StripPreferences(StripPreferences.Side.RIGHT, false), ui.strip());
    assertEquals(new MenuPreferences(false, MenuPreferences.Form.BAR), ui.menu());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "dates",
        "lists",
        "search",
        "command_palette",
        "edit",
        "links",
        "clock",
        "notifications",
        "menu_bar",
        "report",
        "history",
        "durations",
        "checkboxes",
        "ui.fonts",
        "ui.inspector",
        "ui.outline",
        "ui.page",
        "ui.journal",
        "ui.menu",
        "calendar.hours",
        "calendar.week",
        "calendar.month",
        "calendar.list",
        "calendar.year",
        "calendar.entries",
        "calendar.gestures",
        "calendar.reminders"
      })
  void aTableWithoutKeyIsKnownAndItsKeysAreNot(String table) {
    assertEquals(
        new PreferencesResult(Preferences.DEFAULTS, List.of()), reader.read("[" + table + "]\n"));

    PreferencesResult result = reader.read("[" + table + "]\n\n  zz = 1\n");
    assertFalse(result.hasErrors());
    assertEquals(
        List.of("line 3, column 3: " + table + ".zz: unknown key, ignored"),
        result.problems().stream().map(PreferenceProblem::toString).toList());
  }

  @Test
  void anErrorSetsTheWholeFileAside() {
    PreferencesResult result = reader.read("[ui]\ntheme = \"dark\"\ndensity = \"loose\"\n");

    assertTrue(result.hasErrors());
    assertSame(Preferences.DEFAULTS, result.preferences());
  }

  @Test
  void aWarningDoesNot() {
    PreferencesResult result = reader.read("[ui]\ntheme = \"dark\"\ncolour = 1\n");

    assertTrue(!result.hasErrors());
    assertEquals(1, result.problems().size());
    assertEquals(InterfacePreferences.Theme.DARK, result.preferences().ui().theme());
  }

  @Test
  void problemsFollowTheText() {
    List<Integer> lines =
        reader
            .read("[ui]\ntheme = 1\n[log]\ndone = 1\n[zz]\n[[view]]\nname = 1\n")
            .problems()
            .stream()
            .map(PreferenceProblem::line)
            .distinct()
            .toList();

    assertEquals(List.of(2, 4, 5, 6, 7), lines);
  }

  @Test
  void invalidUtf8IsPositioned() {
    byte[] content = "# é😀\n# é😀 x\n".getBytes(StandardCharsets.UTF_8);
    content[content.length - 2] = (byte) 0xff;

    assertEquals(
        List.of("line 2, column 6: not valid UTF-8"),
        reader.read(content).errors().stream().map(PreferenceProblem::toString).toList());
  }

  @Test
  void truncatedUtf8IsAnError() {
    assertTrue(reader.read(new byte[] {'#', (byte) 0xc3}).hasErrors());
  }

  @Test
  void defaultsAreImmutable() {
    PreferencesResult result = reader.read(Texts.bytes(Texts.EVERY_KEY));

    assertThrows(
        UnsupportedOperationException.class, () -> result.preferences().shortcuts().clear());
  }

  @Test
  void aValueWrittenIsToldFromADefault() {
    PreferencePath roots = PreferencePath.of("workspace", "roots");

    assertTrue(reader.isSet("[workspace]\nroots = [\"/a\"]\n", roots));
    assertTrue(reader.isSet("\uFEFFworkspace.roots = []\n", roots));
    assertFalse(reader.isSet("", roots));
    assertFalse(reader.isSet("[workspace]\ninclude = [\"*.org\"]\n", roots));
    assertFalse(reader.isSet("[workspace\nroots = [\"/a\"]\n", roots));
  }

  @Test
  void aValueCanBeSetInAnEmptyText() {
    PreferencePath roots = PreferencePath.of("workspace", "roots");
    String root = Path.of("/a b").toAbsolutePath().toString();
    PreferencesEdit edit = new PreferencesEditor().set("", roots, List.of(root));

    String text = assertInstanceOf(PreferencesEdit.Done.class, edit).text();
    assertTrue(reader.isSet(text, roots));
    assertEquals(List.of(root), reader.read(text).preferences().workspace().roots());
  }

  private static JournalPreferences journal(String text) {
    PreferencesResult read = new PreferencesReader().read(text);
    assertEquals(List.of(), read.problems());
    return read.preferences().ui().journal();
  }

  /** Every part of the user is in the day, where it is named or else after the others. */
  @Test
  void thePartsOfADayHoldThoseOfTheUser() {
    String two =
        """
        [[ui.journal.section]]
        name = "Waiting"
        query = "todo:DONE"
        [[ui.journal.section]]
        name = "Phone"
        query = "tag:phone"
        on = "every-day"
        """;
    var waiting =
        new JournalPreferences.Section("Waiting", "todo:DONE", JournalPreferences.On.TODAY);
    var phone =
        new JournalPreferences.Section("Phone", "tag:phone", JournalPreferences.On.EVERY_DAY);
    assertEquals(
        List.of(
            JournalPreferences.NamedPart.LATE, phone, JournalPreferences.NamedPart.TO_DO, waiting),
        journal("ui.journal.parts = [\"late\", \"Phone\", \"to-do\"]\n" + two).parts());
    JournalPreferences all = journal(two);
    assertEquals(List.of(waiting, phone), all.sections());
    assertEquals(
        List.of(waiting, phone), all.parts().subList(all.parts().size() - 2, all.parts().size()));
    assertEquals(
        JournalPreferences.DEFAULTS.parts(), all.parts().subList(0, all.parts().size() - 2));
  }

  /** The part of orgami has another word, so that a user's own of this name is what it was. */
  @Test
  void aPartOfTheUserMayBeCalledReminders() {
    var own = new JournalPreferences.Section("reminders", "tag:phone", JournalPreferences.On.TODAY);
    assertEquals(
        List.of(own, JournalPreferences.NamedPart.SYSTEM_REMINDERS),
        journal(
                """
                ui.journal.parts = ["reminders", "system_reminders"]
                [[ui.journal.section]]
                name = "reminders"
                query = "tag:phone"
                """)
            .parts());
    // Without such a part the word says nothing any more, and the new one is taken.
    for (String wrong :
        List.of(
            "ui.journal.parts = [\"reminders\"]",
            "[[ui.journal.section]]\nname = \"system_reminders\"\nquery = \"tag:phone\"")) {
      assertEquals(1, new PreferencesReader().read(wrong + "\n").problems().size(), wrong);
    }
  }

  @Test
  void anEmptyListLeavesAPartOfTheJournalOut() {
    JournalPreferences none = journal("ui.journal = { done = [], linked = [], under_way = \"\" }");
    assertEquals(List.of(), none.done());
    assertEquals(List.of(), none.linked());
    assertEquals(Optional.empty(), none.underWay());
  }

  @Test
  void theChangesOfADayAreListedOnlyWhereTheUserSaysSo() {
    assertEquals(
        List.of(
            JournalPreferences.Linked.LINKS,
            JournalPreferences.Linked.DATES,
            JournalPreferences.Linked.MENTIONS),
        journal("").linked());
    assertEquals(
        List.of(JournalPreferences.Linked.CHANGES, JournalPreferences.Linked.DATES),
        journal("ui.journal.linked = [\"changes\", \"dates\"]\n").linked());
  }
}
