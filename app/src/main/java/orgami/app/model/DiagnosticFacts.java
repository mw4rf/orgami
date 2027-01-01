package orgami.app.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.platform.FileCalendar;
import orgami.app.platform.SystemVersions;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.app.session.WorkspaceContent;
import orgami.app.write.Incident;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.PreferenceProblem;
import orgami.store.Guarantee;
import orgami.store.LogValue;
import orgami.store.OrgText;
import orgami.store.ReadOnlyReason;
import orgami.store.ScanProblem;

/**
 * What a report for a bug says. What comes from the files and the preferences is there as {@link
 * LogValue}s, which cannot be made from their text.
 *
 * @param language the one in use, which the preferences may leave to the system
 * @param theme that of the preferences
 * @param dark whether the window has dark colours
 * @param incidents the oldest first
 * @param syncs the latest first; only their codes, counts and durations are shown
 * @param log the last lines of the log, the latest last
 */
public record DiagnosticFacts(
    Instant time,
    SystemVersions versions,
    Messages.Language language,
    InterfacePreferences.Theme theme,
    boolean dark,
    List<SettingsSummary.Section> settings,
    List<Fact> counts,
    List<Incident> incidents,
    List<SyncRecord> syncs,
    List<String> log) {
  /**
   * One value.
   *
   * @param name a fixed word
   */
  public record Fact(String name, LogValue value) {
    static Fact of(String name, long number) {
      return new Fact(name, LogValue.number(number));
    }
  }

  public DiagnosticFacts {
    settings = List.copyOf(settings);
    counts = List.copyOf(counts);
    incidents = List.copyOf(incidents);
    syncs = List.copyOf(syncs);
    log = List.copyOf(log);
  }

  /** Counts what a session has open. Goes through all of it: not for the JavaFX thread. */
  public static List<Fact> counts(SessionState state, SyncState sync) {
    WorkspaceContent content = state.content();
    List<Fact> facts = new ArrayList<>();
    facts.add(new Fact("phase", LogValue.type(state.phase().getClass())));
    facts.add(Fact.of("folders", content.roots().size()));
    facts.add(Fact.of("files", content.files().size()));
    facts.add(Fact.of("entries", content.entryCount()));
    facts.add(
        Fact.of(
            "files.unreadable",
            content.files().values().stream()
                .filter(file -> !(file.content() instanceof OrgText))
                .count()));
    facts.add(
        Fact.of(
            "files.read-only",
            content.files().values().stream()
                .filter(file -> !file.readOnlyReasons().isEmpty())
                .count()));
    facts.addAll(
        by(
            "files.read-only.",
            content.files().values().stream().flatMap(file -> file.readOnlyReasons().stream()),
            DiagnosticFacts::name));
    facts.add(
        Fact.of(
            "files.in-conflict",
            sync.records().stream()
                // One that only looked since then has found none.
                .limit(sync.lastLook().isPresent() ? 0 : 1)
                .mapToInt(record ->
                    record.end() instanceof SyncRecord.Ran(var result)
                        ? result.conflictedFiles().size()
                        : 0)
                .sum()));
    facts.addAll(by("findings.", content.diagnostics().stream().map(Diagnostic::kind), Enum::name));
    facts.addAll(by("folders.", content.problems().stream().map(ScanProblem::kind), Enum::name));
    facts.addAll(
        by(
            "preferences.",
            state.preferenceProblems().stream().map(PreferenceProblem::severity),
            Enum::name));
    facts.addAll(notGuaranteed(Guarantee.missing(content.roots())));
    facts.addAll(by("problems.", state.problems().stream().map(SessionProblem::kind), Enum::name));
    return facts;
  }

  /** What a write does not promise on this system: a report from Windows says it once. */
  static List<Fact> notGuaranteed(Set<Guarantee> missing) {
    return by("not-guaranteed.", missing.stream(), Enum::name);
  }

  /** Counts what the calendar files have, and says nothing else of them. */
  public static List<Fact> calendarFiles(FileCalendar.Report report) {
    return List.of(
        Fact.of("calendar.files", report.files()),
        Fact.of("calendar.files.unreadable", report.faults().size()),
        Fact.of("calendar.events", report.events()),
        Fact.of(
            "calendar.events.not-understood",
            report.unknownRules() + report.unknownZones() + report.undated()),
        Fact.of("calendar.reminders", report.reminders()),
        Fact.of(
            "calendar.reminders.not-understood",
            report.repeatedReminders()
                + report.unknownReminderZones()
                + report.undatedReminders()));
  }

  private static String name(ReadOnlyReason reason) {
    return reason.getClass().getSimpleName();
  }

  private static <T> List<Fact> by(String prefix, Stream<T> things, Function<T, String> kind) {
    Map<String, Long> counts =
        things.collect(Collectors.groupingBy(kind, TreeMap::new, Collectors.counting()));
    return counts.entrySet().stream()
        .map(count -> Fact.of(prefix + count.getKey(), count.getValue()))
        .toList();
  }
}
