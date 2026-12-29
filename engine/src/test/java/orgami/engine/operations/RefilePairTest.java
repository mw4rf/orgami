package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.store.PairResult;
import orgami.store.ReadOnlyReason;
import orgami.store.Refusal;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** A refile to another file as the application submits it. */
class RefilePairTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final String INPUT = "* Walk\nText.\n** Child\n* End\n";
  private static final String OTHER = "* Plan\n** One\n* Last\n";

  @TempDir Path directory;

  private Session session(String target) {
    return new Session(
        directory,
        Preferences.DEFAULTS,
        Map.of(OperationCase.INPUT, INPUT, target, OTHER),
        WritePolicy.ALWAYS);
  }

  /** Makes the two requests from the files as they are now. */
  private static List<WriteRequest> requests(Session session, String to, int heading) {
    MovedSubtree moved = MovedSubtree.of(session.displayed(), 0);
    RefileAdd add =
        new RefileAdd(moved, heading >= 0, RefilePlace.LAST, LogMode.NONE, new NoteInput.Unasked());
    return List.of(
        session.request(new FileChange(to, heading, add), NOW),
        session.request(FileChange.onEntry(OperationCase.INPUT, 0, new RefileRemove(moved)), NOW));
  }

  private static PairResult submit(Session session, List<WriteRequest> requests) {
    return session.coordinator.submitPair(requests.get(0), requests.get(1)).join();
  }

  @Test
  void movesToTheOtherFile() {
    try (Session session = session("target.org")) {
      assertInstanceOf(PairResult.Done.class, submit(session, requests(session, "target.org", 0)));
      assertEquals(
          Map.of(
              OperationCase.INPUT,
              "* End\n",
              "target.org",
              "* Plan\n** One\n** Walk\nText.\n*** Child\n* Last\n"),
          OperationCase.texts(session.org));
    }
  }

  /** Stopped between the two halves: the text is twice there, and the next start says so. */
  @Test
  void aFailureBetweenTheTwoFilesLeavesTheTextInBoth() {
    WritePolicy.Reason reason = new WritePolicy.Reason("test.interrupted", "");
    WritePolicy onlyTheFirst =
        (file, _) ->
            file.endsWith(OperationCase.INPUT)
                    && Session.read(file.resolveSibling("target.org")).contains("Walk")
                ? new WritePolicy.Answer.Refuse(reason)
                : new WritePolicy.Answer.Allow();
    Map<String, String> files = Map.of(OperationCase.INPUT, INPUT, "target.org", OTHER);
    Map<String, String> twice =
        Map.of(
            OperationCase.INPUT,
            INPUT,
            "target.org",
            "* Plan\n** One\n** Walk\nText.\n*** Child\n* Last\n");
    try (Session session = new Session(directory, Preferences.DEFAULTS, files, onlyTheFirst)) {
      assertInstanceOf(
          PairResult.HalfDone.class, submit(session, requests(session, "target.org", 0)));
      assertEquals(twice, OperationCase.texts(session.org));
    }
    try (Session next =
        new Session(directory, Preferences.DEFAULTS, Map.of(), WritePolicy.ALWAYS)) {
      assertEquals(1, next.coordinator.started().join().halfPairs().size());
      assertEquals(twice, OperationCase.texts(next.org), "recovery completes nothing by itself");
    }
  }

  @Test
  void anArchiveIsNoDestination() {
    try (Session session = session("target.org_archive")) {
      Map<String, String> before = OperationCase.texts(session.org);
      for (List<WriteRequest> requests :
          List.of(
              requests(session, "target.org_archive", 0),
              requests(session, "target.org_archive", -1),
              requests(session, "new.org_archive", -1))) {
        PairResult.NothingDone nothing =
            assertInstanceOf(PairResult.NothingDone.class, submit(session, requests));
        WriteResult.Refused refused = assertInstanceOf(WriteResult.Refused.class, nothing.result());
        assertInstanceOf(
            ReadOnlyReason.Archive.class,
            assertInstanceOf(Refusal.ReadOnlyFile.class, refused.reasons().getFirst()).reason());
      }
      assertEquals(before, OperationCase.texts(session.org));
    }
  }

  @Test
  void aChildThatChangedSinceStaysWhereItIs() throws IOException {
    try (Session session = session("target.org")) {
      List<WriteRequest> requests = requests(session, "target.org", 0);
      Files.writeString(session.file, INPUT.replace("** Child\n", "** Child\nnew text\n"));
      Map<String, String> before = OperationCase.texts(session.org);
      assertInstanceOf(PairResult.NothingDone.class, submit(session, requests));
      assertEquals(before, OperationCase.texts(session.org));
    }
  }
}
