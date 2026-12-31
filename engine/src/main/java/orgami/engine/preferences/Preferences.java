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
    TagPreferences tags,
    PriorityPreferences priorities,
    LogPreferences log,
    FormatPreferences format,
    IdPreferences ids,
    StartupPreferences startup,
    List<TypedProperty> properties,
    AgendaPreferences agenda,
    List<ViewPreferences> views,
    ProjectPreferences projects,
    CapturePreferences capture,
    RefilePreferences refile,
    ArchivePreferences archive,
    AttachPreferences attach,
    NotePreferences notes,
    List<ReminderPreferences> reminders,
    GitPreferences git,
    IcalPreferences ical,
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
          TagPreferences.DEFAULTS,
          PriorityPreferences.DEFAULTS,
          LogPreferences.DEFAULTS,
          FormatPreferences.DEFAULTS,
          IdPreferences.DEFAULTS,
          StartupPreferences.DEFAULTS,
          List.of(),
          AgendaPreferences.DEFAULTS,
          List.of(),
          ProjectPreferences.DEFAULTS,
          CapturePreferences.DEFAULTS,
          RefilePreferences.DEFAULTS,
          ArchivePreferences.DEFAULTS,
          AttachPreferences.DEFAULTS,
          NotePreferences.DEFAULTS,
          List.of(),
          GitPreferences.DEFAULTS,
          IcalPreferences.DEFAULTS,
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
        tags,
        priorities,
        log,
        format,
        ids,
        startup,
        properties,
        agenda,
        views,
        projects,
        capture,
        refile,
        archive,
        attach,
        notes,
        reminders,
        git,
        ical,
        calendar,
        safety,
        emacs,
        other,
        editor,
        diagnostics,
        shortcuts);
  }
}
