package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.operations.FeatureCases.FilesTranslation;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.store.PairResult;
import orgami.store.ReadOnlyReason;
import orgami.store.Refusal;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** Cases with several files are read whole, and replayed whole. */
class SeveralFilesTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Map<String, FilesTranslation> COMMANDS =
      OperationRegistry.commands(List.of(new SampleMove()));
  private static final String INPUT = "* Walk\nText.\n** Child\n* End\n";
  private static final String MOVED = "* Walk\nText.\n** Child\n";

  @TempDir Path directory;

  /** Writes a case as the oracle does; the names have the directory. */
  private OperationCase written(String command, Map<String, String> files) throws IOException {
    Path place = directory.resolve("sample-case");
    Map<String, String> all = new TreeMap<>(files);
    all.putIfAbsent("input.org", INPUT);
    all.putIfAbsent("expected.org", "* End\n");
    all.put(
        "case.el",
        "(:time \"2024-02-29 14:05\" :target \"Walk\" :variables ((org-reverse-note-order t))\n"
            + command
            + " :profiles (org-defaults))");
    for (Map.Entry<String, String> file : all.entrySet()) {
      Path path = place.resolve(file.getKey());
      Files.createDirectories(path.getParent());
      Files.writeString(path, file.getValue());
    }
    return OperationCase.read(place, "S01");
  }

  private static String move(String to) {
    return ":command sample-move :arguments (\"" + to + "\")";
  }

  private void replays(OperationCase one) {
    Map<String, String> expected = one.expectedFiles("org-defaults");
    assertEquals(expected, Replay.run(one, "org-defaults", one.files(), 0, COMMANDS).files());
    new CoordinatorReplay(one, "org-defaults", COMMANDS)
        .replay(directory.resolve("session"), expected);
  }

  @Test
  void readsEveryKey() throws IOException {
    OperationCase one =
        written(
            ":steps ((:command a :file \"other.org\" :target \"B\" :type \"New\") (:command b))",
            Map.of(
                "files/other.org", "* B\n",
                "expected/other.org", "* C\n",
                "expected/sub/new.org", "* D\n",
                "expected.own/other.org", "* E\n"));
    assertEquals(Map.of("input.org", INPUT, "other.org", "* B\n"), one.files());
    assertEquals(
        Map.of("input.org", "* End\n", "other.org", "* C\n", "sub/new.org", "* D\n"),
        one.expectedFiles("org-defaults"));
    assertEquals("* E\n", one.expectedFiles("own").get("other.org"));
    assertEquals(List.of("org-reverse-note-order"), List.copyOf(one.variables().keySet()));
    assertEquals("other.org", one.steps().get(0).file());
    assertEquals(Optional.of("New"), one.steps().get(0).type());
    assertEquals("input.org", one.steps().get(1).file());
  }

  @Test
  void movesToAnotherFile() throws IOException {
    replays(
        written(
            move("target.org"),
            Map.of(
                "files/target.org", "* One\n",
                "files/same.org", "* Same\n",
                "expected/target.org", "* One\n" + MOVED,
                "expected/same.org", "* Same\n")));
  }

  /** The other file gets the newline that it lacks, and lines that end as its own. */
  @Test
  void movesToAFileWrittenOtherwise() throws IOException {
    replays(
        written(
            move("target.org"),
            Map.of(
                "files/target.org",
                "* One\r\ntext",
                "expected/target.org",
                ("* One\ntext\n" + MOVED).replace("\n", "\r\n"))));
  }

  @Test
  void createsAFile() throws IOException {
    replays(written(move("new.org"), Map.of("expected/new.org", MOVED)));
  }

  @Test
  void writesAndCreatesArchives() throws IOException {
    replays(
        written(
            ":command sample-archive :arguments (\"input.org_archive\")",
            Map.of(
                "files/input.org_archive",
                "* Old\n",
                "expected/input.org_archive",
                "* Old\n" + MOVED)));
  }

  @Test
  void createsAnArchive() throws IOException {
    replays(
        written(
            ":command sample-archive :arguments (\"input.org_archive\")",
            Map.of("expected/input.org_archive", MOVED)));
  }

  /** Emacs archives wherever it is told to; the workspace may not know that file as an archive. */
  @Test
  void archivesToAFileWithAnyName() throws IOException {
    replays(
        written(
            ":command sample-archive :arguments (\"archive.org\")",
            Map.of("files/archive.org", "* Old\n", "expected/archive.org", "* Old\n" + MOVED)));
  }

  @Test
  void createsAnArchiveWithAnyName() throws IOException {
    replays(
        written(
            ":command sample-archive :arguments (\"yes.org\")", Map.of("expected/yes.org", MOVED)));
  }

  /** The replay on real files is elsewhere than the oracle was. */
  @Test
  void pathsAreThoseOfTheOracle() throws IOException {
    replays(
        written(
            ":command sample-path :arguments (\"target.org\")",
            Map.of(
                "expected.org", INPUT,
                "files/target.org", "* One\n",
                "expected/target.org", "* One\n* /home/oracle/oracle/target.org\n")));
  }

  /** The second file, a file that should not be there, and one that is missing. */
  @Test
  void wrongFilesFail() throws IOException {
    List<Map<String, String>> wrong =
        List.of(
            Map.of("files/target.org", "* One\n", "expected/target.org", "* One\n* Walk\n"),
            Map.of("files/target.org", "* One\n"),
            Map.of(
                "files/target.org", "* One\n",
                "expected/target.org", "* One\n" + MOVED,
                "expected/more.org", "* More\n"));
    for (int i = 0; i < wrong.size(); i++) {
      Path place = directory.resolve("wrong-" + i);
      SeveralFilesTest other = new SeveralFilesTest();
      other.directory = place;
      OperationCase one = other.written(move("target.org"), wrong.get(i));
      Map<String, String> expected = one.expectedFiles("org-defaults");
      assertThrows(
          AssertionError.class,
          () ->
              assertEquals(
                  expected, Replay.run(one, "org-defaults", one.files(), 0, COMMANDS).files()));
      assertThrows(
          AssertionError.class,
          () ->
              new CoordinatorReplay(one, "org-defaults", COMMANDS)
                  .replay(place.resolve("session"), expected));
    }
  }

  /** Stopped after a removal, the text would be nowhere. */
  @Test
  void removingFirstFails() throws IOException {
    OperationCase one =
        written(
            move("target.org"),
            Map.of("files/target.org", "* One\n", "expected/target.org", "* One\n" + MOVED));
    Map<String, FilesTranslation> reversed =
        Map.of(
            "sample-move", (step, files) -> COMMANDS.get("sample-move").of(step, files).reversed());
    AssertionError error =
        assertThrows(
            AssertionError.class,
            () ->
                new CoordinatorReplay(one, "org-defaults", reversed)
                    .replay(directory.resolve("session"), one.expectedFiles("org-defaults")));
    assertTrue(error.getMessage().contains("adds comes first"), error::toString);
  }

  /** Before the first entry, between two, at the end; also where the file has no text or a mark. */
  @Test
  void addsEntriesAnywhere() {
    record AddAt(int position) implements Operation {
      @Override
      public String name() {
        return "sample-add-at";
      }

      @Override
      public Reach reach() {
        return Reach.WHOLE_FILE;
      }

      @Override
      public Outcome plan(Situation situation) {
        PlanBuilder plan = new PlanBuilder(situation.file().document());
        plan.addEntries(position, List.of("* New"), List.of(outline()));
        return plan.build();
      }
    }

    Map<String, Integer> places =
        Map.of(
            "|* a\n* b\n", 0,
            "* a\ntext\n|* b\n", 1,
            "* a\n** b\n|", 2,
            "\uFEFF|* a\n", 0,
            "#+title: t\n|* a\n", 0,
            "#+title: t\n|", 0,
            "|", 0,
            "\uFEFF|", 0);
    places.forEach((text, position) -> {
      OrgFile file = Harness.file(Preferences.DEFAULTS, text.replace("|", ""));
      assertEquals(
          text.replace("|", "* New\n"),
          Replay.after(new AddAt(position), file, -1, Preferences.DEFAULTS, NOW).text());
    });
  }

  /** Only an operation that says so writes an archive, whoever makes the request. */
  @Test
  void archivesAreReadOnlyForTheOthers() {
    Map<String, String> files = Map.of("input.org", INPUT, "input.org_archive", "* Old\n");
    try (Session session =
        new Session(directory, Preferences.DEFAULTS, files, WritePolicy.ALWAYS)) {
      SampleMove.Add add = new SampleMove.Add(List.of("* New"), List.of(outline()), false);
      for (String name : List.of("input.org_archive", "new.org_archive")) {
        WriteResult result =
            session.coordinator.submit(session.request(FileChange.onFile(name, add), NOW)).join();
        WriteResult.Refused refused =
            assertInstanceOf(WriteResult.Refused.class, result, result::toString);
        assertTrue(
            refused.reasons().stream()
                .allMatch(
                    reason -> reason instanceof Refusal.ReadOnlyFile(ReadOnlyReason.Archive _)),
            refused::toString);
      }
      assertEquals(files, OperationCase.texts(session.org));
    }
  }

  private static EntryOutline outline() {
    return DocumentOutline.of(Harness.file(Preferences.DEFAULTS, "* New\n").document())
        .entries()
        .getFirst();
  }

  @Test
  void aFileIsCreatedOnce() {
    OperationRequests requests = new OperationRequests(Preferences.DEFAULTS, Clock.systemUTC());
    SampleMove.Add add = new SampleMove.Add(List.of("* New"), List.of(outline()), false);
    try (Session session = Session.of(directory, Preferences.DEFAULTS, INPUT)) {
      assertEquals(
          new WriteResult.Refused(List.of(Refusal.Plain.FILE_EXISTS)),
          session.coordinator.submit(requests.creating(add, session.file)).join());
      Path missing = session.org.resolve("missing.org");
      assertEquals(
          new WriteResult.Refused(List.of(Refusal.Plain.FILE_NOT_FOUND)),
          session.coordinator.submit(requests.onFile(add, missing)).join());
      assertThrows(
          IllegalArgumentException.class,
          () -> requests.creating(new SampleMove.Remove(""), missing));
      record ArchivesAnEntry() implements Operation {
        @Override
        public String name() {
          return "sample-wrong-reach";
        }

        @Override
        public boolean writesArchives() {
          return true;
        }

        @Override
        public Outcome plan(Situation situation) {
          return new Outcome.NoChange();
        }
      }
      assertThrows(
          IllegalArgumentException.class,
          () -> session.request(new ArchivesAnEntry(), 0, NOW),
          "an entry of an archive has no target in the store");
    }
  }

  /**
   * The path and the hash of an entry do not cover those under it: the change that removes must
   * compare the whole text with what the other one adds.
   */
  @Test
  void whatWasAddedSinceIsNotLost() throws IOException {
    Map<String, String> files = Map.of("input.org", INPUT, "target.org", "* One\n");
    try (Session session =
        new Session(directory, Preferences.DEFAULTS, files, WritePolicy.ALWAYS)) {
      OperationCase one = written(move("target.org"), Map.of());
      CaseFiles seen =
          new CaseFiles(one, one.steps().getFirst(), Preferences.DEFAULTS, session.home, files, 0);
      List<WriteRequest> requests =
          Replay.changes(one.steps().getFirst(), seen, COMMANDS).stream()
              .map(change -> session.request(change, NOW))
              .toList();
      Files.writeString(session.file, INPUT.replace("** Child\n", "** Child\nnew text\n"));
      Map<String, String> before = OperationCase.texts(session.org);
      assertInstanceOf(
          PairResult.NothingDone.class,
          session.coordinator.submitPair(requests.get(0), requests.get(1)).join());
      assertEquals(before, OperationCase.texts(session.org));
    }
  }

  /** What the reader can load, whether an operation replays it yet or not. */
  @Test
  void loadsEveryCase() {
    Map<String, Integer> cases = new TreeMap<>();
    Map<String, Integer> several = new TreeMap<>();
    for (OperationCase one : OperationCase.all().values()) {
      cases.merge(one.feature(), 1, Integer::sum);
      for (String profile : one.profiles()) {
        Map<String, String> before = one.files();
        Map<String, String> after = one.expectedFiles(profile);
        assertTrue(after.keySet().containsAll(before.keySet()), one + ": a file is gone");
        assertEquals(one.unchanged(), before.equals(after), one.name());
        assertTrue(
            one.steps().stream().map(OperationCase.Step::file).allMatch(before::containsKey),
            one.name());
      }
      if (one.expectedFiles(one.profiles().getFirst()).size() > 1) {
        several.merge(one.feature(), 1, Integer::sum);
      }
    }
    System.out.println("cases read: " + cases);
    System.out.println("with several files: " + several);
    assertEquals(
        OperationCase.index().values().stream().collect(Collectors.toSet()), cases.keySet());
  }
}
