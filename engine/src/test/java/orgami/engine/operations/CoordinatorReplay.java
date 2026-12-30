package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.FeatureCases.FilesTranslation;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;
import orgami.store.GateVerdict;
import orgami.store.PairResult;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.Refusal.ByOperation;
import orgami.store.UndoToken;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * Replays a case on real files through the coordinator: each step is previewed and submitted, then
 * all are undone and redone. Two files that change together are also submitted to a coordinator
 * that is stopped between them.
 */
final class CoordinatorReplay {
  /** A step that was written: its tokens, in the order of the changes. */
  private record Done(List<UndoToken> tokens, boolean created) {}

  private final OperationCase one;
  private final Preferences preferences;
  private final Map<String, FilesTranslation> commands;

  CoordinatorReplay(OperationCase one, String profile, Map<String, FilesTranslation> commands) {
    this.one = one;
    this.preferences = Profiles.preferences(profile, one.settings());
    this.commands = commands;
  }

  /**
   * @param place a directory of its own
   * @param expected every file at the end
   */
  void replay(Path place, Map<String, String> expected) {
    try (Session session = new Session(place, preferences, one.files(), WritePolicy.ALWAYS)) {
      List<Map<String, String>> states = new ArrayList<>(List.of(Session.tree(session.org)));
      List<Done> writes = new ArrayList<>();
      for (Step step : one.steps()) {
        List<FileChange> changes = changes(step, session);
        boolean half =
            changes.size() == 2
                && interrupted(place.resolve("interrupted-" + writes.size()), session, step);
        boolean created =
            changes.stream().anyMatch(change -> !Files.exists(session.org.resolve(change.file())));
        List<UndoToken> tokens = write(place, session, changes, step);
        assertEquals(changes.size() == 2 && !tokens.isEmpty(), half, "stopped between the two");
        if (!tokens.isEmpty()) {
          writes.add(new Done(tokens, created));
          states.add(Session.tree(session.org));
        }
      }
      assertEquals(expected, asEmacsSaw(session));
      undoAndRedo(session, writes, states);
    }
  }

  private List<FileChange> changes(Step step, Session session) {
    CaseFiles files =
        new CaseFiles(one, step, preferences, session.home, OperationCase.texts(session.org), 0);
    return Replay.changes(step, files, commands);
  }

  /** The files, with the home directory that the oracle writes for its own. */
  private static Map<String, String> asEmacsSaw(Session session) {
    Map<String, String> texts = new TreeMap<>(OperationCase.texts(session.org));
    texts.replaceAll((_, text) -> text.replace(WrittenPath.of(session.home), Replay.ORACLE_HOME));
    return texts;
  }

  /** Returns the tokens of what was written; none if nothing was. */
  private static List<UndoToken> write(
      Path place, Session session, List<FileChange> changes, Step step) {
    List<WriteRequest> requests =
        changes.stream().map(change -> session.request(change, step.time())).toList();
    Map<String, String> before = Session.tree(place);
    List<Preview> previews =
        requests.stream().map(request -> session.coordinator.dryRun(request).join()).toList();
    assertEquals(before, Session.tree(place), "a dry run writes nothing");
    List<WriteResult> results = submit(session, requests);
    List<UndoToken> tokens = new ArrayList<>();
    for (WriteResult result : results) {
      if (result instanceof WriteResult.Written written) {
        tokens.add(written.undo());
      } else {
        assertEquals(before, Session.tree(place), "nothing is written, not even a backup");
        assertTrue(
            result instanceof WriteResult.NoChange
                || result instanceof WriteResult.Refused(var reasons)
                    && reasons.stream().allMatch(ByOperation.class::isInstance),
            result::toString);
        assertTrue(
            previews.stream()
                .anyMatch(preview ->
                    preview instanceof Preview.NoChange || preview instanceof Preview.Refused));
      }
    }
    if (!tokens.isEmpty()) {
      for (Preview preview : previews) {
        Preview.Change change = assertInstanceOf(Preview.Change.class, preview, preview::toString);
        assertInstanceOf(GateVerdict.Passed.class, change.verdict());
        assertFalse(change.diff().isEmpty());
      }
    }
    return tokens;
  }

  /** Returns the results of what was written, or the one that was the obstacle. */
  private static List<WriteResult> submit(Session session, List<WriteRequest> requests) {
    if (requests.size() == 1) {
      return List.of(session.coordinator.submit(requests.getFirst()).join());
    }
    return switch (session.coordinator.submitPair(requests.get(0), requests.get(1)).join()) {
      case PairResult.Done(var first, var second) -> List.of(first, second);
      case PairResult.NothingDone(_, var result) -> List.of(result);
      case PairResult.HalfDone half -> throw new AssertionError(half.toString());
    };
  }

  /**
   * The same two changes on a copy of the files, when the second becomes impossible once the first
   * is made: what moves is then in both files, and never in none (DEC-029).
   *
   * @return whether the first one was made
   */
  private boolean interrupted(Path place, Session before, Step step) {
    Interruption policy = new Interruption();
    Map<String, String> files = OperationCase.texts(before.org);
    try (Session session = new Session(place, preferences, files, policy)) {
      List<FileChange> changes = changes(step, session);
      Path first = session.org.resolve(changes.get(0).file());
      Path second = session.org.resolve(changes.get(1).file());
      policy.between(first, second);
      PairResult result =
          session
              .coordinator
              .submitPair(
                  session.request(changes.get(0), step.time()),
                  session.request(changes.get(1), step.time()))
              .join();
      Map<String, String> after = OperationCase.texts(session.org);
      if (result instanceof PairResult.NothingDone) {
        assertEquals(files, after);
        return false;
      }
      PairResult.HalfDone half =
          assertInstanceOf(PairResult.HalfDone.class, result, result::toString);
      assertEquals(
          Optional.of(new WriteResult.Refused(List.of(new Refusal.ByPolicy(Interruption.REASON)))),
          half.second());
      Map<String, String> others = new TreeMap<>(files);
      others.put(changes.get(0).file(), after.get(changes.get(0).file()));
      assertEquals(others, after, "only the first file has changed");
      // The other order would have removed the text from one file before it is in the other.
      assertTrue(
          Session.read(first).length() > files.getOrDefault(changes.get(0).file(), "").length(),
          "the change that adds comes first");
      return true;
    }
  }

  /** Refuses the second file as soon as the first is written. */
  private static final class Interruption implements WritePolicy {
    static final Reason REASON = new Reason("test.interrupted", "");

    private Path first;
    private Path second;
    private String before;

    void between(Path firstFile, Path secondFile) {
      this.first = firstFile;
      this.second = secondFile;
      this.before = text();
    }

    private String text() {
      return Files.exists(first) ? Session.read(first) : "";
    }

    @Override
    public Answer mayWrite(Path file, Path realFile) {
      return file.equals(second) && !text().equals(before)
          ? new Answer.Refuse(REASON)
          : new Answer.Allow();
    }
  }

  /** The latest write first; one that created a file is where undoing ends (SAFETY.md §8). */
  private static void undoAndRedo(
      Session session, List<Done> writes, List<Map<String, String>> states) {
    int undone = writes.size();
    while (undone > 0) {
      Done write = writes.get(undone - 1);
      List<WriteResult> results = undo(session, write);
      if (write.created()) {
        assertEquals(
            List.of(new WriteResult.Refused(List.of(new ByOperation(UndoRefusals.CREATED_FILE)))),
            results);
        assertEquals(states.get(undone), Session.tree(session.org));
        break;
      }
      undone--;
      writes.set(undone, new Done(tokens(results), false));
      assertEquals(states.get(undone), Session.tree(session.org), "undo");
    }
    for (int i = undone; i < writes.size(); i++) {
      if (!writes.get(i).created()) {
        tokens(undo(session, writes.get(i)));
        assertEquals(states.get(i + 1), Session.tree(session.org), "redo");
      }
    }
  }

  /** Returns the results in the order of the undoing, which is the reverse one. */
  private static List<WriteResult> undo(Session session, Done write) {
    if (write.tokens().size() == 1) {
      return List.of(session.coordinator.undo(write.tokens().getFirst()).join());
    }
    return switch (session
        .coordinator
        .undoPair(write.tokens().get(0), write.tokens().get(1))
        .join()) {
      case PairResult.Done(var first, var second) -> List.of(first, second);
      case PairResult.NothingDone(_, var result) -> List.of(result);
      case PairResult.HalfDone half -> throw new AssertionError(half.toString());
    };
  }

  private static List<UndoToken> tokens(List<WriteResult> results) {
    return results.stream()
        .map(result -> assertInstanceOf(WriteResult.Written.class, result, result::toString).undo())
        .toList();
  }
}
