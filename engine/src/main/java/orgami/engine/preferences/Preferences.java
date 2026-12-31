package orgami.engine.preferences;

import java.util.List;
import java.util.Map;

/**
 * Everything the preferences file can say (plan/CONFIG.md). Immutable data, without behaviour.
 *
 * <p>Invariant: an instance made by {@link PreferencesReader} satisfies the constraints stated on
 * the records; their constructors do not check them.
 *
 * @param shortcuts key combination of an action, for the ones that differ from the application's
 *     own; neither side is checked here
 */
public record Preferences(
    WorkspacePreferences workspace,
    TodoPreferences todo,
    CheckboxPreferences checkboxes,
    TagPreferences tags,
    PriorityPreferences priorities,
    LogPreferences log,
    ClockPreferences clock,
    FormatPreferences format,
    DurationPreferences durations,
    IdPreferences ids,
    StartupPreferences startup,
    DatePreferences dates,
    List<TypedProperty> properties,
    AgendaPreferences agenda,
    List<ViewPreferences> views,
    ListPreferences lists,
    SearchPreferences search,
    CommandPalettePreferences commandPalette,
    EditPreferences edit,
    ProjectPreferences projects,
    CapturePreferences capture,
    RefilePreferences refile,
    ArchivePreferences archive,
    AttachPreferences attach,
    NotePreferences notes,
    LinkPreferences links,
    List<ReminderPreferences> reminders,
    NotificationPreferences notifications,
    MenuBarPreferences menuBar,
    GitPreferences git,
    HistoryPreferences history,
    IcalPreferences ical,
    ReportPreferences report,
    CalendarPreferences calendar,
    SafetyPreferences safety,
    EmacsPreferences emacs,
    InterfacePreferences ui,
    EditorPreferences editor,
    DiagnosticPreferences diagnostics,
    Map<String, String> shortcuts) {
  /** What applies without a preferences file: the defaults of Org wherever Org has one. */
  public static final Preferences DEFAULTS =
      new Preferences(
          WorkspacePreferences.DEFAULTS,
          TodoPreferences.DEFAULTS,
          CheckboxPreferences.DEFAULTS,
          TagPreferences.DEFAULTS,
          PriorityPreferences.DEFAULTS,
          LogPreferences.DEFAULTS,
          ClockPreferences.DEFAULTS,
          FormatPreferences.DEFAULTS,
          DurationPreferences.DEFAULTS,
          IdPreferences.DEFAULTS,
          StartupPreferences.DEFAULTS,
          DatePreferences.DEFAULTS,
          List.of(),
          AgendaPreferences.DEFAULTS,
          List.of(),
          ListPreferences.DEFAULTS,
          SearchPreferences.DEFAULTS,
          CommandPalettePreferences.DEFAULTS,
          EditPreferences.DEFAULTS,
          ProjectPreferences.DEFAULTS,
          CapturePreferences.DEFAULTS,
          RefilePreferences.DEFAULTS,
          ArchivePreferences.DEFAULTS,
          AttachPreferences.DEFAULTS,
          NotePreferences.DEFAULTS,
          LinkPreferences.DEFAULTS,
          List.of(),
          NotificationPreferences.DEFAULTS,
          MenuBarPreferences.DEFAULTS,
          GitPreferences.DEFAULTS,
          HistoryPreferences.DEFAULTS,
          IcalPreferences.DEFAULTS,
          ReportPreferences.DEFAULTS,
          CalendarPreferences.DEFAULTS,
          SafetyPreferences.DEFAULTS,
          EmacsPreferences.DEFAULTS,
          InterfacePreferences.DEFAULTS,
          EditorPreferences.DEFAULTS,
          DiagnosticPreferences.DEFAULTS,
          Map.of());

  public Preferences {
    properties = List.copyOf(properties);
    views = List.copyOf(views);
    reminders = List.copyOf(reminders);
    shortcuts = Copies.ordered(shortcuts);
  }

  /** Returns the same preferences with another section {@code ui}. */
  public Preferences with(InterfacePreferences other) {
    return new Preferences(
        workspace,
        todo,
        checkboxes,
        tags,
        priorities,
        log,
        clock,
        format,
        durations,
        ids,
        startup,
        dates,
        properties,
        agenda,
        views,
        lists,
        search,
        commandPalette,
        edit,
        projects,
        capture,
        refile,
        archive,
        attach,
        notes,
        links,
        reminders,
        notifications,
        menuBar,
        git,
        history,
        ical,
        report,
        calendar,
        safety,
        emacs,
        other,
        editor,
        diagnostics,
        shortcuts);
  }
}
