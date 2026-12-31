package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.NoteWriter;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.text.SourceText;
import orgami.store.PairResult;
import orgami.store.Preview;
import orgami.store.Retention;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** The writes of Carry Over, made on real files in the order that it says. */
class CarryOverTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final LocalDate TODAY = NOW.toLocalDate();
  private static final Path CASES = Path.of(System.getProperty("orgami.oracle.directory"), "cases");
  private static final String TREE = "mode = \"datetree\"\ndatetree_file = \"today.org\"\n";

  @TempDir Path place;

  private Preferences preferences = Preferences.DEFAULTS;
  private Preferences daily = Preferences.DEFAULTS;

  private Path root() {
    return place.resolve("org");
  }

  private void write(Map<String, String> files) {
    try {
      Files.createDirectories(root());
      for (Map.Entry<String, String> file : files.entrySet()) {
        Files.writeString(root().resolve(file.getKey()), file.getValue());
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private Map<String, String> texts() {
    Map<String, String> texts = new TreeMap<>();
    try (var files = Files.list(root())) {
      for (Path file : files.toList()) {
        texts.put(file.getFileName().toString(), Files.readString(file));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return texts;
  }

  /** The names of the files of the days are {@code 27.org} and so on. */
  private void notes(String text) {
    daily =
        orgami.engine.Files.preferences(
            "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"\"\n"
                + "file_name = \"{yyyy}-{MM}-{dd}.org\"\n"
                + text);
  }

  private WorkspaceIndex index() {
    SettingsReader reader = new SettingsReader(preferences);
    return WorkspaceIndex.of(
        texts().entrySet().stream()
            .map(file ->
                FileIndex.of(
                    reader.read(root().resolve(file.getKey()), SourceText.of(file.getValue()))))
            .toList());
  }

  private static List<EarlierNotes.OpenTask> named(WorkspaceIndex index, String... titles) {
    List<EarlierNotes.OpenTask> tasks = new ArrayList<>();
    for (String title : titles) {
      EntryInfo entry =
          index.files().stream()
              .flatMap(file -> file.outline().entries().stream())
              .filter(one -> one.title().equals(title))
              .findFirst()
              .orElseThrow();
      tasks.add(new EarlierNotes.OpenTask(entry, TODAY.minusDays(1)));
    }
    return tasks;
  }

  private List<EarlierNotes.OpenTask> all(WorkspaceIndex index) {
    return EarlierNotes.of(
        daily.notes(),
        List.of(root()),
        index.files().stream().map(FileIndex::outline).toList(),
        TODAY,
        30);
  }

  private CarryOver.Planned planned(
      WorkspaceIndex index, List<EarlierNotes.OpenTask> tasks, NoteInput note) {
    return CarryOver.of(
        preferences,
        new NoteWriter(daily, () -> "none", NOW, DateNames.ENGLISH),
        index,
        List.of(root()),
        TODAY,
        tasks,
        note);
  }

  private CarryOver ready(WorkspaceIndex index, List<EarlierNotes.OpenTask> tasks) {
    return assertInstanceOf(
            CarryOver.Planned.Ready.class, planned(index, tasks, new NoteInput.Unasked()))
        .command();
  }

  private OperationRequests requests() {
    return new OperationRequests(
        preferences, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
  }

  /** Tries every write, then makes them. */
  private void run(CarryOver command) {
    Map<String, String> before = texts();
    Workspace workspace =
        Workspace.open(
            new WorkspaceSettings(
                List.of(root()), List.of("**/*.org"), List.of(), List.of(), 1 << 20),
            new SettingsReader(preferences)::syntax,
            Runnable::run);
    WriteCoordinator coordinator =
        WriteCoordinator.open(
            workspace,
            place.resolve("application"),
            new Retention(30, 200),
            WritePolicy.ALWAYS,
            Runnable::run);
    try {
      for (CarryOver.Step step : command.steps()) {
        for (CarryOver.Write write : step.writes(List.of())) {
          Preview preview = coordinator.dryRun(write.request(requests())).join();
          assertInstanceOf(Preview.Change.class, preview, preview::toString);
        }
      }
      assertEquals(before, texts(), "a trial writes nothing");
      Set<Path> written = new HashSet<>();
      for (CarryOver.Step step : command.steps()) {
        List<CarryOver.Write> writes = step.writes(written);
        List<WriteRequest> made = writes.stream().map(write -> write.request(requests())).toList();
        if (made.size() == 1) {
          WriteResult result = coordinator.submit(made.getFirst()).join();
          assertInstanceOf(WriteResult.Written.class, result, result::toString);
        } else {
          PairResult result = coordinator.submitPair(made.getFirst(), made.getLast()).join();
          assertInstanceOf(PairResult.Done.class, result, result::toString);
        }
        writes.forEach(write -> written.add(write.file()));
      }
    } finally {
      coordinator.shutDown().join();
    }
  }

  // --- As org-refile ---------------------------------------------------------

  private static String oracle(String name, String file) {
    try {
      return Files.readString(CASES.resolve(name).resolve(file));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String expected(String name, String profile, String file) {
    boolean input = file.equals("input.org");
    String own = input ? "expected." + profile + ".org" : "expected." + profile + "/" + file;
    return oracle(
        name,
        Files.exists(CASES.resolve(name).resolve(own))
            ? own
            : input ? "expected.org" : "expected/" + file);
  }

  private void profile(String profile) {
    if (profile.equals("sample-preferences")) {
      preferences =
          orgami.engine.Files.preferences(orgami.engine.Files.resource("/demo/preferences.toml"));
    }
  }

  /** A file for each day: the end of the file, and the end of what is under its first heading. */
  @ParameterizedTest
  @CsvSource({
    "refile-two-files-top-level-last, file, org-defaults",
    "refile-two-files-top-level-last, file, sample-preferences",
    "refile-two-files-first-heading, first-heading, org-defaults",
    "refile-two-files-first-heading, first-heading, sample-preferences"
  })
  void theFilesOfTheDaysAreAsAfterRefile(String name, String under, String profile) {
    profile(profile);
    notes("entry_under = \"" + under + "\"\n");
    write(
        Map.of(
            "2024-02-27.org", oracle(name, "input.org"),
            "2024-02-28.org", oracle(name, "files/next.org"),
            "2024-02-29.org", oracle(name, "files/target.org")));
    WorkspaceIndex index = index();
    List<EarlierNotes.OpenTask> tasks = all(index);
    assertEquals(List.of("Walk", "Run"), tasks.stream().map(task -> task.entry().title()).toList());
    run(ready(index, tasks));
    assertEquals(
        Map.of(
            "2024-02-27.org", expected(name, profile, "input.org"),
            "2024-02-28.org", expected(name, profile, "next.org"),
            "2024-02-29.org", expected(name, profile, "target.org")),
        texts());
  }

  /** The note of today that is missing gets its first text, then what the same refiles write. */
  @ParameterizedTest
  @CsvSource({"org-defaults", "sample-preferences"})
  void aMissingFileIsMadeOfItsTemplateFirst(String profile) {
    String name = "refile-two-files-top-level-last";
    profile(profile);
    notes(
        "template = "
            + oracle(name, "files/target.org").lines().map(line -> "\"" + line + "\"").toList()
            + "\n");
    write(
        Map.of(
            "2024-02-27.org", oracle(name, "input.org"),
            "2024-02-28.org", oracle(name, "files/next.org")));
    WorkspaceIndex index = index();
    CarryOver command = ready(index, all(index));
    assertTrue(command.createsFile());
    assertEquals(root().resolve("2024-02-29.org"), command.destination());
    assertEquals(
        List.of(true, false, false),
        command.steps().stream().map(CarryOver.Step::createsNote).toList());
    run(command);
    assertEquals(expected(name, profile, "target.org"), texts().get("2024-02-29.org"));
    assertEquals(expected(name, profile, "input.org"), texts().get("2024-02-27.org"));
  }

  @ParameterizedTest
  @CsvSource({"org-defaults", "sample-preferences"})
  void theDaysOfOneTreeAreAsAfterRefile(String profile) {
    String name = "refile-two-days-day-created";
    profile(profile);
    notes(TREE);
    write(Map.of("today.org", oracle(name, "input.org")));
    WorkspaceIndex index = index();
    CarryOver command = ready(index, all(index));
    assertEquals(1, command.steps().size());
    assertEquals(2, command.steps().getFirst().entries());
    run(command);
    assertEquals(Map.of("today.org", expected(name, profile, "input.org")), texts());
  }

  /** Entries of other files, as those of a tree in another folder of the workspace. */
  @ParameterizedTest
  @CsvSource({
    "refile-file-day, org-defaults",
    "refile-file-day, sample-preferences",
    "refile-two-files-day-created, org-defaults",
    "refile-two-files-day-created, sample-preferences",
    "refile-two-files-day-created-between, org-defaults",
    "refile-two-files-day-created-between, sample-preferences"
  })
  void theDayOfATreeInAnotherFileIsAsAfterRefile(String name, String profile) {
    boolean two = name.startsWith("refile-two");
    profile(profile);
    notes(TREE);
    Map<String, String> files = new TreeMap<>();
    files.put("a.org", oracle(name, "input.org"));
    files.put("today.org", oracle(name, "files/target.org"));
    if (two) {
      files.put("b.org", oracle(name, "files/next.org"));
    }
    write(files);
    WorkspaceIndex index = index();
    run(ready(index, two ? named(index, "Walk", "Run") : named(index, "Walk")));
    assertEquals(expected(name, profile, "input.org"), texts().get("a.org"));
    assertEquals(expected(name, profile, "target.org"), texts().get("today.org"));
    if (two) {
      assertEquals(expected(name, profile, "next.org"), texts().get("b.org"));
    }
  }

  // --- Which, and where ------------------------------------------------------

  @Test
  void aTreeThatIsMissingIsMade() {
    notes(TREE);
    write(Map.of("a.org", "* TODO One\n* TODO Two\n* Rest\n"));
    WorkspaceIndex index = index();
    run(ready(index, named(index, "One", "Two")));
    assertEquals(
        Map.of(
            "a.org",
            "* Rest\n",
            "today.org",
            "\n* 2024\n** 2024-02 February\n*** 2024-02-29 Thursday\n**** TODO One\n**** TODO Two\n"),
        texts());
  }

  @Test
  void oneTaskAloneLeavesTheOthers() {
    notes("");
    write(
        Map.of(
            "2024-02-27.org", "* TODO A\n* TODO B\n* TODO C\n",
            "2024-02-28.org", "* TODO D\n",
            "2024-02-29.org", "* Morning"));
    WorkspaceIndex index = index();
    run(ready(index, all(index).subList(1, 2)));
    assertEquals(
        Map.of(
            "2024-02-27.org", "* TODO A\n* TODO C\n",
            "2024-02-28.org", "* TODO D\n",
            "2024-02-29.org", "* Morning\n* TODO B\n"),
        texts());
  }

  /** The place is the same whatever {@code refile.position} says; the record is as it says. */
  @Test
  void theRecordOfARefileIsMadeAndThePlaceIsThatOfAnEntry() {
    preferences =
        orgami.engine.Files.preferences(
            "refile.position = \"first-child\"\nlog.refile = \"time\"\n");
    notes("");
    write(Map.of("2024-02-28.org", "* TODO A\n", "2024-02-29.org", "* Morning\n* Noon\n"));
    WorkspaceIndex index = index();
    run(ready(index, all(index)));
    assertEquals(
        "* Morning\n* Noon\n* TODO A\n- Refiled on [2024-02-29 Thu 14:05]\n",
        texts().get("2024-02-29.org").replaceAll(":LOGBOOK:\n|:END:\n", ""));
  }

  @Test
  void theNoteOfARefileIsAskedForBefore() {
    preferences = orgami.engine.Files.preferences("log.refile = \"note\"\n");
    notes("");
    write(Map.of("2024-02-28.org", "* TODO A\n"));
    WorkspaceIndex index = index();
    List<EarlierNotes.OpenTask> tasks = all(index);
    assertEquals(
        Optional.of(Outcome.Question.REFILE_NOTE), ready(index, tasks).question(requests()));
    CarryOver answered =
        assertInstanceOf(
                CarryOver.Planned.Ready.class,
                planned(index, tasks, new NoteInput.Text("Not done.")))
            .command();
    assertEquals(Optional.empty(), answered.question(requests()));
    run(answered);
    assertTrue(texts().get("2024-02-29.org").contains("Not done.\n"));
  }

  /** The template may declare keywords; the tasks are read with them once the note is there. */
  @Test
  void aTemplateMayHaveSettings() {
    notes(
        "template = [\"#+TODO: TODO WAIT | DONE\", \"* WAIT Day\"]\nentry_under = \"first-heading\"\n");
    write(Map.of("2024-02-28.org", "* TODO A\n"));
    WorkspaceIndex index = index();
    run(ready(index, all(index)));
    assertEquals(
        "#+TODO: TODO WAIT | DONE\n* WAIT Day\n** TODO A\n", texts().get("2024-02-29.org"));
  }

  // --- Refused ---------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"operation.target-not-found, * TODO A, '#+title: x'"})
  void withoutAHeadingThereIsNoPlaceUnderIt(String key, String earlier, String today) {
    notes("entry_under = \"first-heading\"\n");
    write(Map.of("2024-02-28.org", earlier + "\n", "2024-02-29.org", today + "\n"));
    WorkspaceIndex index = index();
    CarryOver command = ready(index, all(index));
    OrgFile file = index.file(root().resolve("2024-02-29.org")).orElseThrow().outline().file();
    Outcome outcome =
        command
            .steps()
            .getFirst()
            .writes(List.of())
            .getFirst()
            .operation()
            .plan(new Situation(file, OptionalInt.empty(), preferences, NOW));
    assertEquals(key, assertInstanceOf(Outcome.Refused.class, outcome).reason().key());
  }

  @Test
  void withoutATaskOrNotesThereIsNoCommand() {
    notes("");
    write(Map.of("2024-02-28.org", "* TODO A\n"));
    WorkspaceIndex index = index();
    assertThrows(
        IllegalArgumentException.class, () -> planned(index, List.of(), new NoteInput.Unasked()));
    List<EarlierNotes.OpenTask> tasks = all(index);
    notes("mode = \"off\"\n");
    assertThrows(
        IllegalArgumentException.class, () -> planned(index, tasks, new NoteInput.Unasked()));
    assertFalse(tasks.toString().contains("A"));
  }
}
