package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DiagnosticFacts.Fact;
import orgami.app.platform.SystemVersions;
import orgami.app.session.SyncRecord;
import orgami.app.write.Incident;
import orgami.engine.preferences.InterfacePreferences.Theme;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.store.GitIndexLock;
import orgami.store.Guarantee;
import orgami.store.LogValue;

/** The text of a report, from facts alone. */
class DiagnosticReportTest {
  private static final Instant TIME = Instant.parse("2026-12-02T10:00:00Z");

  private static DiagnosticFacts facts(
      List<Fact> counts, List<Incident> incidents, List<SyncRecord> syncs, List<String> log) {
    return new DiagnosticFacts(
        TIME,
        new SystemVersions("1.2", "25", "27", "Mac OS X 27.0 aarch64"),
        Language.FRENCH,
        Theme.SYSTEM,
        true,
        List.of(
            new SettingsSummary.Section(
                "emacs", true, List.of(new Fact("lock_files", LogValue.key("WARN")))),
            new SettingsSummary.Section("safety", false, List.of())),
        counts,
        incidents,
        syncs,
        log);
  }

  @Test
  void everyPartIsWritten() {
    SyncResult failed =
        new SyncResult(
            List.of(
                new StepResult.Failed(
                    SyncStep.FETCH,
                    SyncFailure.GIT_FAILED,
                    OptionalInt.of(128),
                    List.of("said about secret.org"))),
            List.of(Path.of("/secret/changed.org").toAbsolutePath()),
            0,
            List.of(Path.of("/secret/conflict.org").toAbsolutePath()),
            0,
            Optional.of(GitIndexLock.Removal.REMOVED));
    String text =
        DiagnosticReport.of(
            facts(
                List.of(new Fact("files", LogValue.number(3))),
                List.of(new Incident(TIME, LogValue.key("set-title"), LogValue.key("CLOSED"))),
                List.of(
                    new SyncRecord(
                        TIME,
                        Map.of(
                            SyncStep.FETCH, Duration.ofMillis(20),
                            SyncStep.STATUS, Duration.ofMillis(10)),
                        new SyncRecord.Ran(failed)),
                    new SyncRecord(
                        TIME, Map.of(), new SyncRecord.NotStarted(SyncRecord.Reason.DRY_RUN)),
                    new SyncRecord(
                        TIME,
                        Map.of(),
                        new SyncRecord.NotStarted(SyncRecord.Reason.DEFECT),
                        SyncRecord.Kind.MARKED)),
                List.of("a line", "another")));

    assertEquals(
        """
        orgami diagnostics
        time: 2026-12-02T10:00:00Z

        [versions]
        orgami: 1.2
        java: 25
        javafx: 27
        system: Mac OS X 27.0 aarch64

        [interface]
        language: french
        theme: system
        colors: dark

        [settings]
        emacs: default lock_files=WARN
        safety: changed

        [counts]
        files: 3

        [refusals and failures]
        2026-12-02T10:00:00Z set-title: CLOSED

        [synchronisations]
        2026-12-02T10:00:00Z: FAILED at fetch: GIT_FAILED, exit code 128, index.lock REMOVED; status 10 ms; fetch 20 ms
        2026-12-02T10:00:00Z: not started DRY_RUN
        2026-12-02T10:00:00Z: marked, not started DEFECT

        [log]
        a line
        another
        """,
        text);
  }

  @Test
  void whatTheSystemDoesNotGuaranteeIsSaidOnce() {
    assertEquals(List.of(), DiagnosticFacts.notGuaranteed(Set.of()));
    assertEquals(
        List.of(new Fact("not-guaranteed.WRITE_SURVIVES_POWER_CUT", LogValue.number(1))),
        DiagnosticFacts.notGuaranteed(Set.of(Guarantee.WRITE_SURVIVES_POWER_CUT)));
  }

  @Test
  void whatThereIsNoneOfIsSaid() {
    String text = DiagnosticReport.of(facts(List.of(), List.of(), List.of(), List.of()));
    assertTrue(text.contains("[refusals and failures]\nnone\n"), text);
    assertTrue(text.contains("[synchronisations]\nnone\n"), text);
    assertTrue(text.endsWith("[log]\nnone\n"), text);
  }

  @Test
  void everySectionOfTheDefaultPreferencesIsTheDefault() {
    List<SettingsSummary.Section> sections = SettingsSummary.of(Preferences.DEFAULTS);
    assertEquals(Preferences.class.getRecordComponents().length, sections.size());
    for (SettingsSummary.Section section : sections) {
      assertTrue(section.isDefault(), section.name());
      section
          .facts()
          .forEach(fact -> assertFalse(fact.value().toString().equals("SET"), fact.name()));
    }
  }

  @Test
  void aSectionThatDiffersSaysSoWithoutWhatIsInIt() {
    Preferences preferences =
        new PreferencesReader()
            .read(
                """
                [tags]
                persistent = ["one", "two"]
                [git]
                enabled = true
                repository = "/somewhere"
                [emacs]
                lock_files = "refuse"
                """
                    .getBytes(StandardCharsets.UTF_8))
            .preferences();
    List<SettingsSummary.Section> changed =
        SettingsSummary.of(preferences).stream().filter(section -> !section.isDefault()).toList();
    assertEquals(
        List.of("tags", "git", "emacs"),
        changed.stream().map(SettingsSummary.Section::name).toList());
    assertEquals(
        "tags=2 groups=0 inherit=true enabled=true repository=SET"
            + " executable=DEFAULT environment=SHELL commit=AUTO commit_idle_minutes=5 sync=AUTO"
            + " fetch_minutes=15 quit_seconds=8 pull=true push=true"
            + " commit_message=DEFAULT lock_files=REFUSE",
        String.join(
            " ",
            changed.stream()
                .flatMap(section -> section.facts().stream())
                .map(fact -> fact.name() + "=" + fact.value())
                .toList()));
  }
}
