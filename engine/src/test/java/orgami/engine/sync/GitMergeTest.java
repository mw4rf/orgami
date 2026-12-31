package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.git.Commit;
import orgami.engine.git.ProcessStarter;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.store.WorkspaceSettings;

/** What becomes of two histories, with the real git on repositories of the test. */
class GitMergeTest {
  private static final String BASE =
      "* One\nfirst\n* Two\nsecond\n* Three\nthird\n* Four\nfourth\n* Five\nfifth\n";
  private static final String MINE = BASE.replace("third", "third, mine");
  private static final String THEIRS = BASE.replace("third", "third, theirs");
  private static final String BOTH = BASE.replace("third", "third, mine and theirs");
  private static final SettingsReader SETTINGS = new SettingsReader(Preferences.DEFAULTS);
  private static final List<String> MARKS = List.of("<<<<<<<", "=======", ">>>>>>>", "|||||||");

  private Repositories repositories;
  private Path here;
  private Path there;

  @BeforeEach
  void create(@TempDir Path temporary) throws IOException {
    repositories = new Repositories(temporary);
    here = repositories.here;
    there = repositories.there;
    repositories.pushFromThere("agenda.org", BASE);
    repositories.git(here, "pull", "--quiet", "--ff-only");
  }

  // Both sides have gone on

  @ParameterizedTest
  @ValueSource(strings = {"none", "true", "false"})
  void joinsChangesToDifferentFilesWhateverTheSettingsSayOfPull(String rebase) throws IOException {
    if (!rebase.equals("none")) {
      repositories.git(here, "config", "pull.rebase", rebase);
    }
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.pushFromThere("readme.txt", "two\n");
    String theirs = head(there);
    repositories.commitHere("mine.org", "* Mine\n");
    String mine = head(here);

    SyncResult result = sync();

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome(), result::toString);
    assertEquals(
        List.of(
            new StepResult.NothingToDo(SyncStep.STATUS),
            new StepResult.NothingToDo(SyncStep.ADD),
            new StepResult.NothingToDo(SyncStep.COMMIT),
            new StepResult.Done(SyncStep.FETCH, 2),
            new StepResult.Done(SyncStep.REHEARSE, 2),
            new StepResult.Done(SyncStep.MERGE, 2),
            new StepResult.Done(SyncStep.PUSH, 1)),
        result.steps());
    assertEquals(List.of(here.resolve("theirs.org")), result.changedFiles());
    assertEquals(1, result.otherChangedFiles());
    assertEquals(mine + " " + theirs, repositories.git(here, "log", "-1", "--format=%P"));
    assertEquals("Merge origin/main", repositories.git(here, "log", "-1", "--format=%B"));
    assertEquals(Optional.of(new SyncResult.Arrival(mine, head(here))), result.arrival());
    assertEquals("", repositories.git(here, "status", "--porcelain"));
    assertEquals(Set.of("index"), indexes());
    repositories.git(there, "pull", "--quiet", "--ff-only");
    assertEquals(head(here), head(there));
    assertEquals("* Mine\n", Repositories.read(there, "mine.org"));
  }

  @Test
  void joinsChangesToDifferentPartsOfOneFile() throws IOException {
    repositories.pushFromThere("agenda.org", BASE.replace("fifth", "fifth, theirs"));
    Repositories.write(here, "agenda.org", BASE.replace("first", "first, mine"));

    SyncResult result = sync();

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(
        BASE.replace("fifth", "fifth, theirs").replace("first", "first, mine"),
        Repositories.read(here, "agenda.org"));
    assertEquals("1", repositories.git(here, "rev-list", "--count", "--merges", "HEAD"));
  }

  /** What differs between the two commits is what the other machine has changed, and no more. */
  @Test
  void theArrivalHasNothingOfWhatThisMachineCommits() throws IOException {
    String before = head(here);
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    Repositories.write(here, "mine.org", "* Mine\n");

    SyncResult.Arrival arrival = sync().arrival().orElseThrow();

    assertEquals(before, repositories.git(here, "rev-parse", arrival.before() + "^"));
    assertEquals(head(here), arrival.after());
    assertEquals(
        "theirs.org",
        repositories.git(here, "diff", "--name-only", arrival.before(), arrival.after()));

    assertEquals(Optional.empty(), sync().arrival(), "nothing was received");
    Repositories.write(here, "mine.org", "* Mine again\n");
    assertEquals(Optional.empty(), sync().arrival(), "it was only sent");

    before = head(here);
    repositories.git(there, "pull", "--quiet", "--ff-only");
    repositories.pushFromThere("theirs.org", "* Theirs again\n");
    assertEquals(
        Optional.of(new SyncResult.Arrival(before, head(there))),
        git().receive(request(here), SyncListener.NONE).arrival());
  }

  @Test
  void leavesWhatIsStagedByHand() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.commitHere("mine.org", "* Mine\n");
    Repositories.write(here, "readme.txt", "staged\n");
    repositories.git(here, "add", "readme.txt");

    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync().outcome());

    assertEquals("readme.txt", repositories.git(here, "diff", "--cached", "--name-only"));
    assertEquals("staged\n", Repositories.read(here, "readme.txt"));
  }

  @Test
  void takesTheFilesOfTheRemoteIntoABranchWithoutACommit() throws IOException {
    Path fresh = Files.createDirectory(repositories.directory.resolve("fresh"));
    repositories.git(fresh, "init", "--quiet", "--initial-branch=main");
    repositories.git(fresh, "remote", "add", "origin", repositories.remote.toString());
    repositories.git(fresh, "config", "branch.main.remote", "origin");
    repositories.git(fresh, "config", "branch.main.merge", "refs/heads/main");

    SyncResult result = git().run(request(fresh), SyncListener.NONE);

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome(), result::toString);
    assertEquals(List.of(fresh.resolve("agenda.org")), result.changedFiles());
    assertEquals(head(there), head(fresh));
    assertEquals(Optional.empty(), result.arrival(), "there was no commit before");
  }

  // A conflict

  @Test
  void touchesNothingAtAConflictAndGivesTheVersions() throws IOException {
    diverge(MINE, THEIRS);
    repositories.pushFromThere("other.org", "* Merges by itself\n");
    String remote = head(repositories.remote);
    Snapshot before = snapshot();

    SyncResult result = sync();

    assertFailure(result, SyncStep.REHEARSE, SyncFailure.NEEDS_CHOICE);
    assertEquals(before, snapshot());
    assertEquals(remote, head(repositories.remote));
    assertEquals(Optional.empty(), result.arrival());
    assertEquals(List.of(), result.changedFiles());
    assertEquals(List.of(here.resolve("agenda.org")), result.conflictedFiles());
    NeedsChoice choice = result.needsChoice().orElseThrow();
    assertEquals(
        new NeedsChoice.Sides(
            head(here), remote, Optional.of(repositories.git(here, "rev-parse", "HEAD~1"))),
        choice.sides());
    ConflictedFile file = choice.files().getFirst();
    assertEquals(1, choice.files().size());
    assertEquals("agenda.org", file.path());
    assertEquals(here.resolve("agenda.org"), file.file());
    assertTrue(file.inWorkspace());
    assertVersions(file, BASE, MINE, THEIRS);
    assertFalse(result.toString().contains("third"));
    assertEquals(Optional.empty(), choice.byThemselves(SETTINGS));
  }

  @Test
  void resolvesInOneMergeThatTheOtherSideReceivesByAFastForward() throws IOException {
    diverge(MINE, THEIRS);
    String mine = head(here);
    String theirs = head(there);
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    repositories.commands.clear();

    SyncResult result = resolve(choice, Map.of("agenda.org", merged(BOTH)));

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome(), result::toString);
    assertEquals(List.of(here.resolve("agenda.org")), result.changedFiles());
    assertEquals(BOTH, Repositories.read(here, "agenda.org"));
    assertEquals(mine + " " + theirs, repositories.git(here, "log", "-1", "--format=%P"));
    assertEquals(Optional.of(new SyncResult.Arrival(mine, head(here))), result.arrival());
    assertEquals("1", repositories.git(here, "rev-list", "--count", "--merges", "HEAD"));
    assertEquals("", repositories.git(here, "status", "--porcelain"));
    assertEquals(Set.of("index"), indexes());
    assertEquals(theirs, head(repositories.remote));
    assertEquals(SyncResult.Outcome.SYNCHRONISED, git().send(request(here)).outcome());
    repositories.git(there, "pull", "--quiet", "--ff-only");
    assertEquals(BOTH, Repositories.read(there, "agenda.org"));
    assertEquals(head(here), head(there));
  }

  @Test
  void theEntriesOfTheUserDecideAndTheSideIsTakenWhole() throws IOException {
    String mine = MINE.replace("fourth", "fourth, mine");
    String theirs = THEIRS.replace("fifth", "fifth, theirs").replace("* Four", "* Four, theirs");
    diverge(mine, theirs);
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    var merge = choice.files().getFirst().merge(SETTINGS);
    Map<Integer, Choice> choices = new HashMap<>();
    merge.conflicts().forEach(conflict -> choices.put(conflict.id(), Choice.THEIRS));
    assertFalse(choices.isEmpty());

    FileResolution resolution = ConflictedFile.resolution(merge.resolve(choices)).orElseThrow();
    assertEquals(
        Optional.empty(), ConflictedFile.resolution(merge.resolve(Map.of())), "nothing chosen");
    SyncResult result = resolve(choice, Map.of("agenda.org", resolution));

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome(), result::toString);
    assertTrue(Repositories.read(here, "agenda.org").contains("third, theirs"));
    assertTrue(Repositories.read(here, "agenda.org").contains("fifth, theirs"));
  }

  @Test
  void neighboursAreAConflictForGitAndNoneByEntries() throws IOException {
    diverge(BASE.replace("third", "mine"), BASE.replace("* Four", "* Theirs"));
    NeedsChoice choice = sync().needsChoice().orElseThrow();

    Map<String, FileResolution> resolutions = choice.byThemselves(SETTINGS).orElseThrow();
    assertEquals(SyncResult.Outcome.SYNCHRONISED, resolve(choice, resolutions).outcome());

    assertEquals(
        BASE.replace("third", "mine").replace("* Four", "* Theirs"),
        Repositories.read(here, "agenda.org"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aFileThatOneSideRemovedIsKeptOrRemovedWhole(boolean mine) throws IOException {
    repositories.git(there, "rm", "--quiet", "agenda.org");
    repositories.git(there, "commit", "--quiet", "-m", "remove");
    repositories.git(there, "push", "--quiet");
    repositories.commitHere("agenda.org", MINE);
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    assertEquals(Optional.empty(), choice.files().getFirst().theirs());
    assertEquals(Optional.empty(), choice.byThemselves(SETTINGS));

    resolve(
        choice,
        Map.of(
            "agenda.org", mine ? new FileResolution.TakeMine() : new FileResolution.TakeTheirs()));

    assertEquals(mine, Files.exists(here.resolve("agenda.org")));
    if (mine) {
      assertEquals(MINE, Repositories.read(here, "agenda.org"));
    }
    assertEquals("", repositories.git(here, "status", "--porcelain"));
  }

  @Test
  void aFileCanBeRemovedAndKeepsItsMode() throws IOException {
    repositories.git(here, "update-index", "--chmod=+x", "agenda.org");
    assertTrue(here.resolve("agenda.org").toFile().setExecutable(true));
    diverge(MINE, THEIRS);
    repositories.pushFromThere("both.org", "* Theirs\n");
    repositories.commitHere("both.org", "* Mine\n");
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    assertEquals(
        List.of("agenda.org", "both.org"),
        choice.files().stream().map(ConflictedFile::path).toList());

    resolve(
        choice,
        Map.of(
            "agenda.org",
            new FileResolution.TakeTheirs(),
            "both.org",
            new FileResolution.Deletion()));

    assertTrue(repositories.git(here, "ls-tree", "HEAD", "agenda.org").startsWith("100755 "));
    assertEquals(THEIRS, Repositories.read(here, "agenda.org"));
    assertFalse(Files.exists(here.resolve("both.org")));
  }

  /** Git lists the text of the other side under the new name only. */
  @Test
  void aFileThatOneSideRenamedHasTheVersionOfTheOther() throws IOException {
    repositories.pushFromThere("agenda.org", THEIRS);
    repositories.git(here, "mv", "agenda.org", "plans.org");
    Repositories.write(here, "plans.org", MINE);
    NeedsChoice choice = sync().needsChoice().orElseThrow();

    ConflictedFile file = choice.files().getFirst();
    assertEquals("plans.org", file.path());
    assertVersions(file, BASE, MINE, THEIRS);
    resolve(choice, Map.of("plans.org", new FileResolution.TakeTheirs()));

    assertEquals(THEIRS, Repositories.read(here, "plans.org"));
    assertFalse(Files.exists(here.resolve("agenda.org")));
  }

  /** The new note of the other side is in no tree under the name that git proposes. */
  @Test
  void aNoteAddedToAFolderThatWasRenamedIsNotLost() throws IOException {
    repositories.pushFromThere("old/a.org", "* A\n");
    repositories.git(here, "pull", "--quiet", "--ff-only");
    repositories.pushFromThere("old/b.org", "* B\n");
    repositories.git(here, "mv", "old", "new");
    repositories.git(here, "commit", "--quiet", "-m", "rename");
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    assertEquals("new/b.org", choice.files().getFirst().path());

    resolve(choice, choice.byThemselves(SETTINGS).orElseThrow());

    assertEquals("* B\n", Repositories.read(here, "new/b.org"));
    assertEquals("* A\n", Repositories.read(here, "new/a.org"));
  }

  /** Git then lists its own mixture, with marks, as the version of each side. */
  @Test
  void aFileThatBothRenamedAndChangedIsLeftToATerminal() throws IOException {
    repositories.git(there, "mv", "agenda.org", "theirs.org");
    repositories.git(there, "commit", "--quiet", "-m", "rename");
    repositories.pushFromThere("theirs.org", THEIRS);
    repositories.git(here, "mv", "agenda.org", "mine.org");
    repositories.commitHere("mine.org", MINE);
    repositories.git(here, "commit", "--quiet", "--allow-empty", "-a", "-m", "all");
    Snapshot before = snapshot();

    assertFailure(sync(), SyncStep.REHEARSE, SyncFailure.MERGE_BY_HAND);

    assertEquals(before, snapshot());
  }

  /** With two ancestors git makes one of its own, which may have marks. */
  @Test
  void theAncestorNeverHasMarks() throws IOException {
    diverge(MINE, THEIRS);
    repositories.git(here, "fetch", "--quiet");
    repositories.git(there, "fetch", "--quiet", here.toString(), "main:refs/heads/other");
    mergeByHand(here, "origin/main", BOTH);
    mergeByHand(there, "other", BASE.replace("third", "third, otherwise"));
    repositories.git(there, "push", "--quiet");

    NeedsChoice choice = sync().needsChoice().orElseThrow();

    ConflictedFile file = choice.files().getFirst();
    assertVersions(file, null, BOTH, BASE.replace("third", "third, otherwise"));
    String ancestor = file.ancestor().orElseThrow().text().orElseThrow();
    assertTrue(MARKS.stream().noneMatch(ancestor::contains), ancestor);
  }

  private void mergeByHand(Path where, String other, String text) throws IOException {
    repositories.git(where, 1, "merge", "--quiet", other);
    Repositories.write(where, "agenda.org", text);
    repositories.git(where, "commit", "--quiet", "-a", "-m", "by hand");
  }

  // What a resolution refuses

  @Test
  void refusesAResolutionWhenASideHasMoved() throws IOException {
    diverge(MINE, THEIRS);
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    Map<String, FileResolution> resolutions = Map.of("agenda.org", merged(BOTH));

    repositories.commitHere("more.org", "* More\n");
    Snapshot before = snapshot();
    assertFailure(resolve(choice, resolutions), SyncStep.REHEARSE, SyncFailure.STALE);
    assertEquals(before, snapshot());

    choice = sync().needsChoice().orElseThrow();
    repositories.pushFromThere("yet.org", "* More\n");
    repositories.git(here, "fetch", "--quiet");
    assertFailure(resolve(choice, resolutions), SyncStep.REHEARSE, SyncFailure.STALE);
    assertEquals(before, snapshot());
  }

  @Test
  void refusesWhatHasNoChoiceOrMayNotBeWritten() throws IOException {
    diverge(MINE, THEIRS);
    repositories.pushFromThere("both.org", "* Theirs\n");
    repositories.commitHere("both.org", "* Mine\n");
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    Snapshot before = snapshot();
    repositories.commands.clear();

    SyncResult missing = resolve(choice, Map.of("both.org", new FileResolution.TakeMine()));
    assertFailure(missing, SyncStep.REHEARSE, SyncFailure.MISSING_CHOICE);
    assertEquals(List.of(here.resolve("agenda.org")), missing.conflictedFiles());
    assertFailure(
        resolve(choice, Map.of("other.org", new FileResolution.TakeMine())),
        SyncStep.REHEARSE,
        SyncFailure.STALE);
    for (String text :
        List.of("x".repeat((1 << 20) + 1), "<<<<<<< a\n* Mine\n=======\n* Theirs\n>>>>>>> b\n")) {
      SyncResult refused =
          resolve(
              choice,
              Map.of("both.org", new FileResolution.TakeMine(), "agenda.org", merged(text)));
      assertFailure(refused, SyncStep.REHEARSE, SyncFailure.CONTENT_REFUSED);
      assertEquals(List.of(here.resolve("agenda.org")), refused.conflictedFiles());
    }

    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("-w")));
    assertEquals(before, snapshot());
  }

  @Test
  void aDryRunChangesNoFile() throws IOException {
    diverge(MINE, THEIRS);
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    Snapshot before = snapshot();
    SyncRequest dry = request(here, SyncRequest.Holds.NONE, true);

    assertFailure(
        git().resolve(dry, choice.sides(), Map.of("agenda.org", merged(BOTH)), SyncListener.NONE),
        SyncStep.REHEARSE,
        SyncFailure.DRY_RUN);
    assertEquals(before, snapshot());

    repositories.git(here, "update-ref", "refs/heads/main", "HEAD~1");
    repositories.git(here, "reset", "--quiet", "--hard");
    before = snapshot();
    assertFailure(git().receive(dry, SyncListener.NONE), SyncStep.MERGE, SyncFailure.DRY_RUN);
    assertEquals(before, snapshot());
  }

  // What stands in the way

  @ParameterizedTest
  @ValueSource(strings = {"untracked", "ignored", "changed"})
  void aFileInTheWayStopsTheMergeAndIsLeft(String kind) throws IOException {
    String file = kind.equals("changed") ? "readme.txt" : "paper.txt";
    repositories.pushFromThere(file, "theirs\n");
    repositories.pushFromThere("agenda.org", THEIRS);
    Repositories.write(here, file, "mine\n");
    if (kind.equals("ignored")) {
      Repositories.write(here, ".git/info/exclude", file + "\n");
    }
    // It would set the change aside, and put it back with marks.
    repositories.git(here, "config", "merge.autoStash", "true");
    Snapshot before = snapshot();

    SyncResult result = sync();

    assertFailure(result, SyncStep.MERGE, SyncFailure.LOCAL_CHANGES_IN_THE_WAY);
    assertEquals(before, snapshot());
    assertEquals(List.of(), result.changedFiles());
    assertEquals(
        kind.equals("ignored") ? List.of() : List.of(here.resolve(file)), result.blockingFiles());
  }

  @Test
  void waitsForAnotherProgramThatHoldsAFile() throws IOException {
    repositories.pushFromThere("agenda.org", THEIRS);
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    Snapshot before = snapshot();
    List<List<Path>> asked = new ArrayList<>();
    SyncRequest request =
        request(
            here,
            files -> {
              asked.add(files);
              return Set.of(here.resolve("agenda.org"));
            },
            false);

    SyncResult result =
        git()
            .receive(
                request,
                new SyncListener() {
                  @Override
                  public void began(Path repository) {
                    throw new AssertionError("held for nothing");
                  }
                });

    assertFailure(result, SyncStep.MERGE, SyncFailure.HELD_BY_ANOTHER_PROGRAM);
    assertEquals(List.of(here.resolve("agenda.org")), result.blockingFiles());
    assertEquals(List.of(List.of(here.resolve("agenda.org"), here.resolve("theirs.org"))), asked);
    assertEquals(before, snapshot());
    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync().outcome());
  }

  @Test
  void anOldGitOnlyFastForwards() throws IOException {
    ProcessStarter old =
        description ->
            description.command().contains("version")
                ? description.command("sh", "-c", "echo git version 2.37.1").start()
                : repositories.start(description);
    GitSync sync = new GitSync(old, GitSync.Limits.DEFAULT);
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    assertEquals(
        SyncResult.Outcome.SYNCHRONISED, sync.run(request(here), SyncListener.NONE).outcome());
    assertEquals("* Theirs\n", Repositories.read(here, "theirs.org"));

    repositories.pushFromThere("more.org", "* Theirs\n");
    repositories.commitHere("mine.org", "* Mine\n");
    Snapshot before = snapshot();

    assertFailure(
        sync.run(request(here), SyncListener.NONE), SyncStep.REHEARSE, SyncFailure.OLD_GIT);

    assertEquals(before, snapshot());
  }

  // Somebody else moves the branch

  @Test
  void rehearsesAgainWhenTheBranchMovedBeforeTheWritesAreHeld() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    AtomicBoolean moved = new AtomicBoolean();

    SyncResult result =
        git()
            .receive(
                request(here),
                new SyncListener() {
                  @Override
                  public void began(Path repository) {
                    if (!moved.getAndSet(true)) {
                      commitByHand();
                    }
                  }
                });

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome(), result::toString);
    assertEquals("1", repositories.git(here, "rev-list", "--count", "--merges", "HEAD"));
    assertEquals("* Theirs\n", Repositories.read(here, "theirs.org"));
    assertEquals("* Moved\n", Repositories.read(here, "moved0.org"));
  }

  /** Between the making of the commit and the move to it, and also at the very last moment. */
  @ParameterizedTest
  @ValueSource(strings = {"commit-tree", "merge"})
  void rehearsesAgainWhenTheBranchMovedAtTheLastMoment(String command) throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.commitHere("mine.org", "* Mine\n");
    AtomicBoolean moved = new AtomicBoolean();
    GitSync sync =
        new GitSync(
            description -> {
              if (description.command().contains(command) && !moved.getAndSet(true)) {
                commitByHand();
              }
              return repositories.start(description);
            },
            GitSync.Limits.DEFAULT);

    SyncResult result = sync.run(request(here), SyncListener.NONE);

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome(), result::toString);
    assertEquals("1", repositories.git(here, "rev-list", "--count", "--merges", "HEAD"));
    assertEquals("* Moved\n", Repositories.read(here, "moved0.org"));
    assertEquals(Set.of("index"), indexes());
  }

  /** Git would move the branch all the same, and bring back what the user has just taken away. */
  @ParameterizedTest
  @ValueSource(strings = {"began", "commit-tree"})
  void aCommitTakenBackAtTheLastMomentStaysAway(String moment) throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.commitHere("mine.org", "* Mine\n");
    repositories.commitHere("dropped.org", "* Dropped\n");
    AtomicBoolean moved = new AtomicBoolean();
    Runnable takeBack =
        () -> {
          if (!moved.getAndSet(true)) {
            try {
              repositories.git(here, "reset", "--quiet", "--hard", "HEAD~1");
            } catch (IOException e) {
              throw new UncheckedIOException(e);
            }
          }
        };
    GitSync sync =
        new GitSync(
            description -> {
              if (description.command().contains(moment)) {
                takeBack.run();
              }
              return repositories.start(description);
            },
            GitSync.Limits.DEFAULT);

    SyncResult result =
        sync.receive(
            request(here),
            new SyncListener() {
              @Override
              public void began(Path repository) {
                if (moment.equals("began")) {
                  takeBack.run();
                }
              }
            });

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome(), result::toString);
    assertFalse(Files.exists(here.resolve("dropped.org")));
    assertEquals("* Mine\n", Repositories.read(here, "mine.org"));
    assertEquals("* Theirs\n", Repositories.read(here, "theirs.org"));
  }

  @Test
  void givesUpWhenTheBranchMovesEveryTime() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    SyncResult result =
        git()
            .receive(
                request(here),
                new SyncListener() {
                  @Override
                  public void began(Path repository) {
                    commitByHand();
                  }
                });

    assertFailure(result, SyncStep.MERGE, SyncFailure.STALE);
    assertFalse(Files.exists(here.resolve("theirs.org")));
  }

  private final AtomicInteger byHand = new AtomicInteger();

  private void commitByHand() {
    try {
      repositories.commitHere("moved" + byHand.getAndIncrement() + ".org", "* Moved\n");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // Stopped

  /** How the command of git at which a run stops ends. */
  private enum Stop {
    /** It is not started, as if orgami had ended before it. */
    BEFORE,
    /** It does all its work, and nobody hears of it. */
    AFTER,
    /** It is killed at once. */
    KILLED
  }

  private GitSync stopping(Stop stop, int at, AtomicInteger count) {
    return new GitSync(
        description -> {
          if (count.getAndIncrement() != at) {
            return repositories.start(description);
          }
          switch (stop) {
            case BEFORE -> {}
            case AFTER -> {
              Process process = repositories.start(description);
              // What is on its standard input is lost: none of these commands does harm then.
              process.getOutputStream().close();
              process.getInputStream().readAllBytes();
              try {
                process.waitFor();
              } catch (InterruptedException e) {
                throw new AssertionError(e);
              }
            }
            case KILLED -> {
              return description.command("sh", "-c", "kill -9 $$").start();
            }
          }
          throw new IOException("stopped");
        },
        GitSync.Limits.DEFAULT);
  }

  @ParameterizedTest
  @EnumSource
  void aResolutionStoppedAnywhereLeavesAFolderThatTheNextRunFinishes(Stop stop) throws IOException {
    diverge(MINE, THEIRS);
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    NeedsChoice choice = sync().needsChoice().orElseThrow();
    Map<String, FileResolution> resolutions = Map.of("agenda.org", merged(BOTH));
    String start = head(here);
    boolean stopped = true;
    int at = 0;
    for (; stopped; at++) {
      repositories.git(here, "reset", "--quiet", "--hard", start);
      Snapshot before = snapshot();
      AtomicInteger count = new AtomicInteger();

      SyncResult result =
          stopping(stop, at, count)
              .resolve(request(here), choice.sides(), resolutions, SyncListener.NONE);

      stopped = count.get() > at;
      assertNormal();
      boolean moved = !head(here).equals(start);
      if (!moved) {
        assertEquals(before, snapshot(), "command " + at);
        assertTrue(result.failure().isPresent());
        if (at % 8 != 0) {
          // Nothing tells it from the start, and from the start the end is reached.
          continue;
        }
        SyncResult next = sync();
        assertEquals(choice.sides(), next.needsChoice().orElseThrow().sides());
        assertEquals(SyncResult.Outcome.SYNCHRONISED, resolve(choice, resolutions).outcome());
      }
      assertEquals(BOTH, Repositories.read(here, "agenda.org"));
      assertEquals("* Theirs\n", Repositories.read(here, "theirs.org"));
      assertEquals("", repositories.git(here, "status", "--porcelain"));
      assertEquals(SyncResult.Outcome.NOTHING_TO_DO, git().commit(request(here)).outcome());
      assertEquals(Set.of("index"), indexes());
    }
    assertTrue(at > 20, at + " commands");
  }

  @ParameterizedTest
  @EnumSource
  void aRunStoppedAnywhereLeavesAFolderThatTheNextRunFinishes(Stop stop) throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    String theirs = head(there);
    String start = head(here);
    Set<List<Object>> finished = new HashSet<>();
    boolean stopped = true;
    int at = 0;
    for (; stopped; at++) {
      repositories.git(repositories.remote, "update-ref", "refs/heads/main", theirs);
      repositories.git(here, "reset", "--quiet", "--hard", start);
      Repositories.write(here, "mine.org", "* Mine\n");
      AtomicInteger count = new AtomicInteger();

      stopping(stop, at, count).run(request(here), SyncListener.NONE);

      stopped = count.get() > at;
      assertNormal();
      assertEquals("* Mine\n", Repositories.read(here, "mine.org"));
      // Two stops that leave the same come to the same end.
      if (!finished.add(
          List.of(
              snapshot().files(),
              indexes(),
              repositories.git(here, "status", "--porcelain"),
              repositories.git(here, "log", "--format=%T %D")))) {
        continue;
      }
      SyncResult next = sync();
      assertTrue(next.failure().isEmpty(), next::toString);
      assertEquals("* Theirs\n", Repositories.read(here, "theirs.org"));
      assertEquals("* Mine\n", repositories.git(here, "show", "HEAD:mine.org") + "\n");
      assertEquals(head(here), head(repositories.remote));
      assertEquals("", repositories.git(here, "status", "--porcelain"));
      assertEquals(Set.of("index"), indexes());
    }
    assertTrue(at > 20, at + " commands");
  }

  /** What plain git reads as a repository at rest, with no mark in any file. */
  private void assertNormal() throws IOException {
    for (String name : List.of("MERGE_HEAD", "MERGE_MSG", "index.lock", "AUTO_MERGE")) {
      assertFalse(Files.exists(here.resolve(".git").resolve(name)), name);
    }
    assertEquals("", repositories.git(here, "ls-files", "--unmerged"));
    assertEquals("", repositories.git(here, "stash", "list"));
    snapshot()
        .files()
        .forEach((name, text) -> assertTrue(MARKS.stream().noneMatch(text::contains), name));
  }

  /** Git writes each file as a whole or in part; the index and the branch come last. */
  private GitSync cutting(Map<String, String> left) {
    return new GitSync(
        description -> {
          if (!description.command().contains("merge")) {
            return repositories.start(description);
          }
          for (Map.Entry<String, String> file : left.entrySet()) {
            Repositories.write(here, file.getKey(), file.getValue());
          }
          return description.command("sh", "-c", "kill -9 $$").start();
        },
        GitSync.Limits.DEFAULT);
  }

  @Test
  void aFileThatAMergeLeftInPartIsNeverCommitted() throws IOException {
    repositories.pushFromThere("agenda.org", THEIRS);
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    String start = head(here);

    SyncResult cut =
        cutting(Map.of("theirs.org", "* Theirs\n", "agenda.org", THEIRS.substring(0, 20)))
            .run(request(here), SyncListener.NONE);

    assertFailure(cut, SyncStep.MERGE, SyncFailure.GIT_FAILED);
    assertEquals(
        List.of(here.resolve("agenda.org"), here.resolve("theirs.org")), cut.changedFiles());
    // Another start of orgami, and versions that are made by themselves.
    for (SyncResult next : List.of(sync(), git().commit(request(here)))) {
      assertFailure(next, SyncStep.STATUS, SyncFailure.MERGE_CUT_SHORT);
      assertEquals(List.of(here.resolve("agenda.org")), next.blockingFiles());
      assertEquals(start, head(here));
    }
    repositories.git(here, "checkout", "--", "agenda.org");
    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync().outcome());
    assertEquals(THEIRS, Repositories.read(here, "agenda.org"));
    assertEquals(Set.of("index"), indexes());
  }

  @Test
  void theFilesThatAMergeLeftWholeComeToTheSameEnd() throws IOException {
    repositories.pushFromThere("agenda.org", THEIRS);
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    cutting(Map.of("agenda.org", THEIRS)).run(request(here), SyncListener.NONE);

    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync().outcome());

    assertEquals(THEIRS, Repositories.read(here, "agenda.org"));
    assertEquals("* Theirs\n", Repositories.read(here, "theirs.org"));
    assertEquals("", repositories.git(here, "status", "--porcelain"));
  }

  /** The user has looked at the file and wants it so. */
  @Test
  void aCommitByHandEndsTheDoubt() throws IOException {
    repositories.pushFromThere("agenda.org", THEIRS);
    cutting(Map.of("agenda.org", MINE)).run(request(here), SyncListener.NONE);
    assertFailure(sync(), SyncStep.STATUS, SyncFailure.MERGE_CUT_SHORT);
    repositories.commitHere("agenda.org", MINE);

    assertFailure(sync(), SyncStep.REHEARSE, SyncFailure.NEEDS_CHOICE);
  }

  /** A hook that has no end, for example, comes after the files are in place. */
  @Test
  void aMergeThatWasMadeIsToldAlsoWhenWhatFollowsFails() throws IOException {
    String before = head(here);
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.hook(here.resolve(".git"), "post-merge", "sleep 60");
    GitSync sync =
        new GitSync(
            repositories::start, new GitSync.Limits(Duration.ofSeconds(3), Duration.ofSeconds(30)));

    SyncResult result = sync.receive(request(here), SyncListener.NONE);

    assertFailure(result, SyncStep.MERGE, SyncFailure.TIMEOUT);
    assertEquals(Optional.of(new SyncResult.Arrival(before, head(there))), result.arrival());
    assertEquals(List.of(here.resolve("theirs.org")), result.changedFiles());
    assertEquals(head(there), head(here));
    assertEquals(Set.of("index"), indexes());
  }

  /** A quit does not stop git while it writes the files. */
  @Test
  void anInterruptionLetsTheMergeEnd() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    Thread runner = Thread.currentThread();
    GitSync sync =
        new GitSync(
            description -> {
              if (!description.command().contains("merge")) {
                return repositories.start(description);
              }
              runner.interrupt();
              repositories.hook(here.resolve(".git"), "post-merge", "sleep 1");
              return repositories.start(description);
            },
            GitSync.Limits.DEFAULT);

    SyncResult result = sync.run(request(here), SyncListener.NONE);

    assertTrue(Thread.interrupted());
    assertFailure(result, SyncStep.PUSH, SyncFailure.INTERRUPTED);
    assertEquals(head(there), head(here));
    assertEquals(List.of(here.resolve("theirs.org")), result.changedFiles());
    assertEquals(Set.of("index"), indexes());
  }

  // The parts

  @Test
  void aCommitAsksNothingOfTheRemote() throws IOException {
    repositories.git(here, "remote", "remove", "origin");
    Repositories.write(here, "agenda.org", MINE);

    SyncResult result = git().commit(request(here));

    assertEquals(
        List.of(
            new StepResult.Done(SyncStep.STATUS, 1),
            new StepResult.Done(SyncStep.ADD, 1),
            new StepResult.Done(SyncStep.COMMIT, 1)),
        result.steps());
    assertEquals(SyncResult.Outcome.NOTHING_TO_DO, git().commit(request(here)).outcome());
  }

  @Test
  void aMarkedVersionHasTheWordsOfTheUserWithOrWithoutAChange() throws IOException {
    Repositories.write(here, "readme.txt", "staged\n");
    repositories.git(here, "add", "readme.txt");
    Repositories.write(here, "agenda.org", MINE);
    // Without a cleanup of our own git would drop the last words, which begin as a comment.
    repositories.git(here, "config", "commit.cleanup", "strip");
    String words = "{count} --amend";

    assertEquals(
        new StepResult.Done(SyncStep.COMMIT, 1),
        git().mark(request(here), words).steps().getLast());
    assertEquals(words + "\n\n" + Commit.MARK, repositories.git(here, "log", "-1", "--format=%B"));
    assertEquals("agenda.org", repositories.git(here, "show", "--format=", "--name-only", "HEAD"));

    SyncResult empty = git().mark(request(here), "# again");
    assertEquals(new StepResult.Done(SyncStep.COMMIT, 0), empty.steps().getLast());
    assertEquals(SyncResult.Outcome.SYNCHRONISED, empty.outcome());
    assertEquals("# again\n\n" + Commit.MARK, repositories.git(here, "log", "-1", "--format=%B"));
    assertEquals("", repositories.git(here, "show", "--format=", "--name-only", "HEAD"));
    assertEquals("readme.txt", repositories.git(here, "diff", "--cached", "--name-only"));
    assertThrows(IllegalArgumentException.class, () -> git().mark(request(here), " "));
  }

  @Test
  void aReceiveCommitsNothingAndHoldsTheWritesForTheMergeOnly() throws IOException {
    Repositories.write(here, "mine.org", "* Not committed\n");
    List<String> events = new ArrayList<>();
    SyncListener listener =
        new SyncListener() {
          @Override
          public void began(Path repository) {
            events.add("began");
          }

          @Override
          public void ended(Path repository) {
            events.add("ended");
          }
        };
    GitSync sync =
        new GitSync(
            description -> {
              for (String word : List.of("fetch", "merge")) {
                if (description.command().contains(word)) {
                  events.add(word);
                }
              }
              return repositories.start(description);
            },
            GitSync.Limits.DEFAULT);

    assertEquals(SyncResult.Outcome.NOTHING_TO_DO, sync.receive(request(here), listener).outcome());
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync.receive(request(here), listener).outcome());

    assertEquals(List.of("fetch", "fetch", "began", "merge", "ended"), events);
    assertEquals("?? mine.org", repositories.git(here, "status", "--porcelain"));
  }

  @Test
  void aSendNeverMerges() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.commitHere("mine.org", "* Mine\n");
    String mine = head(here);

    assertFailure(git().send(request(here)), SyncStep.PUSH, SyncFailure.PUSH_REJECTED);

    assertEquals(mine, head(here));
    assertEquals(
        1, repositories.commands.stream().filter(command -> command.contains("push")).count());
  }

  // Helpers

  private void diverge(String mine, String theirs) throws IOException {
    repositories.pushFromThere("agenda.org", theirs);
    repositories.commitHere("agenda.org", mine);
  }

  private static FileResolution merged(String text) {
    return new FileResolution.Merged(text.getBytes(StandardCharsets.UTF_8));
  }

  private GitSync git() {
    return new GitSync(repositories::start, GitSync.Limits.DEFAULT);
  }

  private SyncResult sync() {
    return git().run(request(here), SyncListener.NONE);
  }

  private SyncResult resolve(NeedsChoice choice, Map<String, FileResolution> resolutions) {
    return git().resolve(request(here), choice.sides(), resolutions, SyncListener.NONE);
  }

  private static SyncRequest request(Path repository) {
    return request(repository, SyncRequest.Holds.NONE, false);
  }

  private static SyncRequest request(Path repository, SyncRequest.Holds holds, boolean dryRun) {
    WorkspaceSettings workspace = Repositories.workspace(repository);
    CommitMessage message =
        new CommitMessage("x", () -> LocalDateTime.of(2026, 10, 24, 9, 5), () -> "herons");
    return new SyncRequest(repository, true, true, message, workspace, dryRun, holds);
  }

  private String head(Path repository) throws IOException {
    return repositories.git(repository, "rev-parse", "HEAD");
  }

  private static void assertVersions(
      ConflictedFile file, String ancestor, String mine, String theirs) {
    if (ancestor != null) {
      assertEquals(Optional.of(ancestor), file.ancestor().orElseThrow().text());
    }
    assertEquals(Optional.of(mine), file.mine().orElseThrow().text());
    assertArrayEquals(theirs.getBytes(StandardCharsets.UTF_8), file.theirs().orElseThrow().bytes());
  }

  /**
   * All that a run could change here without a merge: the files, the index to the byte, and where
   * the branch is.
   */
  private record Snapshot(
      Map<String, String> files, String index, Set<String> indexes, String head, String status) {}

  private Snapshot snapshot() throws IOException {
    Map<String, String> files = new HashMap<>();
    List<Path> tops;
    try (Stream<Path> all = Files.list(here)) {
      tops = all.filter(top -> !top.endsWith(".git")).toList();
    }
    for (Path top : tops) {
      try (Stream<Path> all = Files.walk(top)) {
        for (Path file : all.filter(Files::isRegularFile).toList()) {
          files.put(
              here.relativize(file).toString().replace('\\', '/'),
              Files.readString(file, StandardCharsets.ISO_8859_1));
        }
      }
    }
    return new Snapshot(
        files,
        Files.readString(here.resolve(".git/index"), StandardCharsets.ISO_8859_1),
        indexes(),
        head(here),
        repositories.git(here, "--no-optional-locks", "status", "--porcelain"));
  }

  /** The index of the repository, and any that orgami has left. */
  private Set<String> indexes() throws IOException {
    Set<String> names = new HashSet<>();
    try (Stream<Path> all = Files.list(here.resolve(".git"))) {
      all.map(file -> file.getFileName().toString())
          .filter(name -> name.contains("index") || name.contains("orgami"))
          .forEach(names::add);
    }
    return names;
  }

  private static void assertFailure(SyncResult result, SyncStep step, SyncFailure reason) {
    StepResult.Failed failure = result.failure().orElseThrow(() -> new AssertionError(result));
    assertEquals(reason, failure.reason(), result::toString);
    assertEquals(step, failure.step());
    assertEquals(failure, result.steps().getLast());
  }
}
