package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.sync.Repositories;

/** Reads temporary repositories with the real git. */
class RepositoryTest {
  private static final Duration LONG = Duration.ofSeconds(30);
  private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

  @TempDir private Path directory;
  private Repositories repositories;
  private Path here;
  private final List<Repository> opened = new CopyOnWriteArrayList<>();

  /** What was started, by the first word that is a command. */
  private final List<Process> batches = new CopyOnWriteArrayList<>();

  @BeforeEach
  void makeRepositories() throws IOException {
    repositories = new Repositories(directory);
    here = repositories.here;
  }

  @AfterEach
  void close() {
    opened.forEach(Repository::close);
  }

  // Where

  @Test
  void findsTheTopFromADirectoryBelowIt() throws Exception {
    Path below = Files.createDirectories(here.resolve("a").resolve("b"));

    assertEquals(here.toRealPath(), open(below).top());
    assertEquals(ObjectFormat.SHA1, open(below).objectFormat());
  }

  @Test
  void saysWhyThereIsNoRepository() throws Exception {
    assertNone(Repository.Reason.NOT_A_REPOSITORY, repositories.directory);
    assertNone(Repository.Reason.NOT_A_REPOSITORY, repositories.directory.resolve("nothing"));
    assertNone(Repository.Reason.NOT_A_REPOSITORY, here.resolve(".git"));
    assertNone(Repository.Reason.BARE, repositories.remote);
    assertEquals(
        new Repository.Search.None(Repository.Reason.NO_GIT),
        Repository.find(
            where ->
                new GitProcess(
                    _ -> {
                      throw new IOException("none");
                    },
                    where),
            here));
    Files.writeString(here.resolve(".git").resolve("config"), "[core\n");
    assertNone(Repository.Reason.UNREADABLE_ANSWER, here);
  }

  private void assertNone(Repository.Reason reason, Path where) throws GitException {
    assertEquals(new Repository.Search.None(reason), Repository.find(runner(), where));
  }

  @Test
  void anOldGitIsTold() throws Exception {
    assumeFalse(WINDOWS, "needs a shell");
    assertFalse(withVersion("git version 2.37.9").rehearsesMerges());
    assertTrue(withVersion("git version 2.38.0.windows.1").rehearsesMerges());
    assertEquals(new GitVersion(2, 54, 1), withVersion("git version 2.54.1 (Any)").version());
    Repository strange = withVersion("something else");
    assertEquals(
        GitException.Kind.UNREADABLE_ANSWER,
        assertThrows(GitException.class, strange::rehearsesMerges).kind());
  }

  private Repository withVersion(String answer) throws GitException {
    ProcessStarter starter =
        description ->
            description.command().contains("version")
                ? description.command("echo", answer).start()
                : repositories.startAny(description);
    return open(here, where -> new GitProcess(starter, where), Repository.Limits.STANDARD);
  }

  @Test
  void theVersionOfTheRealGitIsRead() throws Exception {
    assertTrue(open(here).version().major() >= 2);
  }

  @Test
  void namesAContentAsGitDoes() throws Exception {
    Path other = repositories.directory.resolve("sha256");
    git(repositories.directory, "init", "--quiet", "--object-format=sha256", other.toString());
    byte[] bytes = {'a', '\n', 0, (byte) 0xff};
    for (Path where : List.of(here, other)) {
      Repository repository = open(where);
      Files.write(where.resolve("bytes"), bytes);
      Files.write(where.resolve("empty"), new byte[0]);

      assertEquals(git(where, "hash-object", "bytes"), repository.blobId(bytes));
      assertEquals(git(where, "hash-object", "empty"), repository.blobId(new byte[0]));
      assertEquals(
          git(where, "hash-object", "-t", "tree", "empty"), repository.objectFormat().emptyTree());
    }
    assertEquals(ObjectFormat.SHA256, open(other).objectFormat());
    commit(other, "bytes", "x\n", "made");
    assertEquals(
        64, open(other).versions(Path.of("bytes")).rest().getFirst().commit().id().length());
    assertEquals(1, open(other).ages(Path.of("bytes")).orElseThrow().size());
  }

  // Now

  @Test
  void tellsTheBranchAndWhatIsToSendAndToReceive() throws Exception {
    commit(repositories.there, "one.org", "1\n", "one");
    commit(repositories.there, "two.org", "2\n", "two");
    git(repositories.there, "push", "--quiet");
    commit(here, "three.org", "3\n", "three");
    git(here, "fetch", "--quiet");

    RepositoryState state = open(here).state(List.of());

    assertEquals(open(here).head(), state.head());
    assertEquals(Optional.of("main"), state.branch());
    assertEquals(Optional.of("origin/main"), state.upstream());
    assertEquals(OptionalInt.of(1), state.toSend());
    assertEquals(OptionalInt.of(2), state.toReceive());
    assertFalse(state.unfinished());
    assertEquals(Map.of(), state.files());
    assertEquals(git(here, "rev-parse", "origin/main"), open(here).upstream().orElseThrow());
  }

  @Test
  void tellsWhatTheFilesAskedAboutHaveThatIsNotCommitted() throws Exception {
    for (String name : List.of("same", "changed", "staged", "gone", "removed", "unasked")) {
      commit(here, name + ".org", "old\n", name);
    }
    Repositories.write(here, ".gitignore", "ignored.org\n");
    Repositories.write(here, "changed.org", "new\n");
    Repositories.write(here, "unasked.org", "new\n");
    Repositories.write(here, "staged.org", "new\n");
    Repositories.write(here, "added.org", "new\n");
    git(here, "add", "staged.org", "added.org");
    Files.delete(here.resolve("gone.org"));
    git(here, "rm", "--quiet", "--cached", "removed.org");
    Repositories.write(here, "deep/new.org", "new\n");
    Repositories.write(here, "ignored.org", "new\n");
    Map<Path, Uncommitted> expected =
        Map.of(
            here.resolve("changed.org"), Uncommitted.MODIFIED,
            here.resolve("staged.org"), Uncommitted.MODIFIED,
            here.resolve("added.org"), Uncommitted.NEW,
            here.resolve("gone.org"), Uncommitted.DELETED,
            here.resolve("removed.org"), Uncommitted.MODIFIED,
            Path.of("deep/new.org"), Uncommitted.NEW);
    Set<Path> asked = new HashSet<>(expected.keySet());
    asked.add(here.resolve("same.org"));
    asked.add(here.resolve("ignored.org"));

    assertEquals(expected, open(here).state(asked).files());

    // More names than fit in a command.
    IntStream.range(0, 3000).forEach(i -> asked.add(here.resolve("no-such-file-" + i + ".org")));
    assertEquals(expected, open(here).state(asked).files());
  }

  @Test
  void tellsAMergeThatWaits() throws Exception {
    commit(here, "agenda.org", "* First\n- here\n", "here");
    commit(repositories.there, "agenda.org", "* First\n- there\n", "there");
    git(repositories.there, "push", "--quiet");
    git(here, "fetch", "--quiet");
    assertThrows(AssertionError.class, () -> git(here, "merge", "origin/main"));

    RepositoryState state = open(here).state(List.of(here.resolve("agenda.org")));

    assertTrue(state.unfinished());
    assertEquals(Map.of(here.resolve("agenda.org"), Uncommitted.CONFLICT), state.files());
  }

  @Test
  void anEmptyRepositoryHasNothing() throws Exception {
    Path empty = repositories.directory.resolve("empty");
    git(repositories.directory, "init", "--quiet", "--initial-branch=main", empty.toString());
    Repositories.write(empty, "a.org", "a\n");
    Repository repository = open(empty);
    Path file = empty.resolve("a.org");

    RepositoryState state = repository.state(List.of(file));

    assertEquals(Optional.empty(), state.head());
    assertEquals(Optional.of("main"), state.branch());
    assertEquals(Optional.empty(), state.upstream());
    assertEquals(OptionalInt.empty(), state.toSend());
    assertEquals(Map.of(file, Uncommitted.NEW), state.files());
    assertEquals(Optional.empty(), repository.head());
    assertEquals(Optional.empty(), repository.upstream());
    assertEquals(Optional.empty(), repository.lastBefore(Instant.now()));
    assertEquals(Optional.empty(), repository.ages(file));
    assertEquals(List.of(), repository.versions(file).rest());
    assertEquals(List.of(), repository.deleted(List.of(empty)).rest());
    assertEquals(List.of(), repository.between(Instant.EPOCH, Instant.now()).rest());
    assertEquals(List.of(), repository.commits(_ -> true).rest());
    Listing<CommitChanges> mentions = mentions(repository, "a", Optional.empty(), 5);
    assertEquals(List.of(), mentions.rest());
    assertEquals(Optional.empty(), mentions.stopped());
  }

  @Test
  void aDetachedHeadAndABranchThatFollowsNothing() throws Exception {
    git(here, "checkout", "--quiet", "-b", "alone");
    RepositoryState alone = open(here).state(List.of());
    assertEquals(Optional.of("alone"), alone.branch());
    assertEquals(Optional.empty(), alone.upstream());
    assertEquals(OptionalInt.empty(), alone.toSend());
    assertEquals(OptionalInt.empty(), alone.toReceive());
    assertEquals(Optional.empty(), open(here).upstream());

    git(here, "checkout", "--quiet", "--detach");
    RepositoryState detached = open(here).state(List.of());
    assertEquals(Optional.empty(), detached.branch());
    assertEquals(open(here).head(), detached.head());
    assertEquals(Optional.empty(), open(here).upstream());
    assertEquals(1, open(here).versions(Path.of("agenda.org")).rest().size());
  }

  @Test
  void lookingLeavesTheIndexUntouched() throws Exception {
    Path file = here.resolve("agenda.org");
    Path index = here.resolve(".git").resolve("index");
    // Another time, the same content: git would write that down.
    Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000_000_000L));
    FileTime past = FileTime.fromMillis(1_100_000_000_000L);
    Files.setLastModifiedTime(index, past);
    byte[] before = Files.readAllBytes(index);
    Repository repository = open(here);

    assertEquals(Map.of(), repository.state(List.of(file)).files());
    repository.versions(file).rest();
    repository.ages(file);

    assertArrayEquals(before, Files.readAllBytes(index));
    assertEquals(past, Files.getLastModifiedTime(index));
    // The test of the test: without the option it is written.
    git(here, "status");
    assertFalse(Arrays.equals(before, Files.readAllBytes(index)));
  }

  // Versions

  @Test
  void followsAFileThatWasRenamedTwice() throws Exception {
    commit(here, "a.org", lines(20), "one");
    move("a.org", "b.org", "two");
    commit(here, "b.org", lines(21), "three");
    move("b.org", "deep/c.org", "four");
    commit(here, "deep/c.org", lines(22), "five");
    Repository repository = open(here);

    List<FileVersion> versions = repository.versions(here.resolve("deep/c.org")).rest();

    assertEquals(List.of("five", "four", "three", "two", "one"), subjects(versions));
    assertEquals(
        List.of("deep/c.org", "deep/c.org", "b.org", "b.org", "a.org"),
        versions.stream().map(FileVersion::path).toList());
    assertEquals(
        new Change(Change.Kind.RENAMED, "deep/c.org", Optional.of("b.org")),
        versions.get(1).change());
    assertEquals(Change.Kind.ADDED, versions.getLast().change().kind());
    Commit first = versions.getFirst().commit();
    assertEquals("Test", first.author());
    assertEquals(repository.head(), Optional.of(first.id()));
    assertEquals(List.of(versions.get(1).commit().id()), first.parents());
    assertTrue(Duration.between(first.instant(), Instant.now()).abs().toHours() < 1);
    for (int i = 0; i < 5; i++) {
      FileVersion version = versions.get(i);
      assertEquals(
          lines(i == 0 ? 22 : i < 3 ? 21 : 20),
          text(repository, version.commit().id(), version.path()));
    }
  }

  @Test
  void aMergeIsAVersionIfItMadeItsOwnText() throws Exception {
    commit(here, "a.org", lines(20), "base");
    git(here, "checkout", "--quiet", "-b", "side");
    commit(here, "a.org", lines(20).replace("line 2\n", "side\n"), "side");
    git(here, "checkout", "--quiet", "main");
    commit(here, "a.org", lines(20).replace("line 18\n", "main\n"), "main");
    git(here, "merge", "--quiet", "--no-edit", "-m", "both", "side");
    git(here, "checkout", "--quiet", "-b", "other", "HEAD");
    commit(here, "b.org", "b\n", "elsewhere");
    git(here, "checkout", "--quiet", "main");
    git(here, "merge", "--quiet", "--no-ff", "-m", "brought", "other");
    Repository repository = open(here);

    List<FileVersion> versions = repository.versions(Path.of("a.org")).rest();

    assertEquals("both", versions.getFirst().commit().subject());
    assertTrue(versions.getFirst().commit().isMerge());
    assertEquals(Change.of(Change.Kind.MODIFIED, "a.org"), versions.getFirst().change());
    assertEquals(Set.of("both", "side", "main", "base"), Set.copyOf(subjects(versions)));
    assertEquals(4, versions.size());
    String brought = repository.head().orElseThrow();
    assertEquals(List.of(), repository.changed(brought));
    assertEquals(
        List.of(Change.of(Change.Kind.ADDED, "b.org")),
        repository.changedBetween(git(here, "rev-parse", "HEAD^1"), brought));
  }

  @Test
  void aFileDeletedAndMadeAgainKeepsItsVersions() throws Exception {
    commit(here, "a.org", "one\n", "one");
    git(here, "rm", "--quiet", "a.org");
    git(here, "commit", "--quiet", "-m", "gone");
    commit(here, "a.org", "two\n", "again");
    Repository repository = open(here);

    List<FileVersion> versions = repository.versions(Path.of("a.org")).rest();

    assertEquals(List.of("again", "gone", "one"), subjects(versions));
    assertEquals(List.of(true, false, true), versions.stream().map(FileVersion::exists).toList());
    assertInstanceOf(
        Content.Absent.class, repository.content(versions.get(1).commit().id(), "a.org"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"sha1", "sha256"})
  void aVersionHasTheBlobThatItsCommitHas(String format) throws Exception {
    Path story = repositories.directory.resolve("story");
    git(
        repositories.directory,
        "init",
        "--quiet",
        "--initial-branch=main",
        "--object-format=" + format,
        story.toString());
    commit(story, "template.org", lines(20), "template");
    // Git takes it for a copy.
    commit(story, "a.org", lines(20), "made");
    git(story, "checkout", "--quiet", "-b", "side");
    commit(story, "a.org", lines(20).replace("line 2\n", "side\n"), "side");
    git(story, "checkout", "--quiet", "main");
    commit(story, "a.org", lines(20).replace("line 18\n", "main\n"), "main");
    git(
        story,
        "-c",
        "user.name=Test",
        "-c",
        "user.email=test@example.invalid",
        "merge",
        "--quiet",
        "--no-edit",
        "-m",
        "both",
        "side");
    git(story, "mv", "a.org", "b.org");
    commit(story, "b.org", lines(21), "moved and changed");
    git(story, "rm", "--quiet", "b.org");
    commit(story, "other.org", "other\n", "gone");
    commit(story, "b.org", lines(22), "again");
    // Another repository in the place of the file.
    git(story, "rm", "--quiet", "--cached", "b.org");
    String head = git(story, "rev-parse", "HEAD");
    git(story, "update-index", "--add", "--cacheinfo", "160000," + head + ",b.org");
    git(
        story,
        "-c",
        "user.name=Test",
        "-c",
        "user.email=test@example.invalid",
        "commit",
        "--quiet",
        "-m",
        "another repository");
    Repository repository = open(story);

    List<FileVersion> versions = repository.versions(Path.of("b.org")).rest();

    assertEquals(
        List.of("another repository", "again", "gone", "moved and changed", "both"),
        subjects(versions).subList(0, 5));
    assertEquals(Set.of("main", "side", "made"), Set.copyOf(subjects(versions).subList(5, 8)));
    assertEquals(8, versions.size());
    assertEquals(Change.Kind.RENAMED, versions.get(3).change().kind());
    for (FileVersion version : versions) {
      String subject = version.commit().subject();
      if (List.of("another repository", "gone").contains(subject)) {
        assertEquals(Optional.empty(), version.blob(), subject);
        continue;
      }
      String place = version.commit().id() + ":" + version.path();
      assertEquals(Optional.of(git(story, "rev-parse", place)), version.blob(), subject);
      byte[] bytes =
          git(story, "cat-file", "blob", place).concat("\n").getBytes(StandardCharsets.UTF_8);
      assertEquals(Optional.of(repository.blobId(bytes)), version.blob(), subject);
    }
  }

  @Test
  void aNewFileThatIsLikeAnotherHasNotItsVersions() throws Exception {
    commit(here, "a.org", lines(20), "template");
    commit(here, "b.org", lines(20), "copy");

    assertEquals(List.of("copy"), subjects(open(here).versions(Path.of("b.org")).rest()));

    git(here, "rm", "--quiet", "b.org");
    git(here, "commit", "--quiet", "-m", "gone");
    commit(here, "b.org", lines(20), "again");
    List<FileVersion> versions = open(here).versions(Path.of("b.org")).rest();
    assertEquals(List.of("again", "gone", "copy"), subjects(versions));
    assertEquals(Change.of(Change.Kind.ADDED, "b.org"), versions.getFirst().change());
  }

  @Test
  void aRenamedFileThatIsLikeAnotherKeepsItsVersions() throws Exception {
    commit(here, "a/note.org", lines(20) + "own\n", "own");
    commit(here, "a/note.org", lines(20), "like it");
    commit(here, "b/note.org", lines(20), "twin");
    commit(here, "c/note.org", lines(20), "another twin");
    move("a/note.org", "d/note.org", "moved");
    commit(here, "d/note.org", lines(19), "after");

    assertEquals(
        List.of("after", "moved", "like it", "own"),
        subjects(open(here).versions(Path.of("d/note.org")).rest()));
  }

  @Test
  void aNameIsANameWhateverItHolds() throws Exception {
    assumeFalse(WINDOWS, "has no such names");
    commit(here, "decoy.org", "decoy\n", "decoy");
    List<String> names =
        List.of(
            "-p.org",
            "--all",
            "a b  c.org",
            "\u00e9t\u00e9 \u00e0 No\u00ebl.org",
            "two\nlines.org",
            "end\r",
            "\"quoted\"\t'\\.org",
            "*.org",
            ":(top)decoy.org",
            "\nR100\n/:0.org");
    for (String name : names) {
      Repositories.write(here, name, name + "\n");
      git(here, "add", "--all");
      git(here, "commit", "--quiet", "-m", "made");
    }
    Repository repository = open(here);
    String head = repository.head().orElseThrow();
    for (String name : names) {
      Path file = here.resolve(name);
      List<FileVersion> versions = repository.versions(file).rest();
      assertEquals(1, versions.size(), name);
      assertEquals(name, versions.getFirst().path());
      assertEquals(name + "\n", text(repository, head, name));
      assertEquals(
          List.of(Change.of(Change.Kind.ADDED, name)),
          repository.changed(versions.getFirst().commit().id()));
      assertEquals(name.split("\n", -1).length, repository.ages(file).orElseThrow().size(), name);
      Files.writeString(file, "other\n");
      assertEquals(Map.of(file, Uncommitted.MODIFIED), repository.state(List.of(file)).files());
      assertEquals(1, mentions(repository, name, Optional.of(file), 9).rest().size(), name);
    }
  }

  @Test
  void anAccentApartFromItsLetterIsTheSameNameWhereGitSaysSo() throws Exception {
    String composed = "\u00e9t\u00e9.org";
    commit(here, composed, "a\n", "made");
    Path apart = here.resolve(Normalizer.normalize(composed, Normalizer.Form.NFD));

    git(here, "config", "core.precomposeUnicode", "true");
    assertEquals(1, open(here).versions(apart).rest().size());
    Repositories.write(here, composed, "b\n");
    assertEquals(Map.of(apart, Uncommitted.MODIFIED), open(here).state(List.of(apart)).files());
  }

  @Test
  void aSubjectAndAnAuthorCanHoldAnything() throws Exception {
    String subject = ":\"%x00 A\ta.org \u00e9\u4e2d";
    Repositories.write(here, "a.org", "a\n");
    git(here, "add", "a.org");
    git(here, "-c", "user.name=M a.org", "commit", "--quiet", "-m", subject + "\nsecond");
    Repositories.write(here, "a.org", "b\n");
    git(here, "commit", "--quiet", "--all", "--allow-empty-message", "-m", "");

    List<FileVersion> versions = open(here).versions(Path.of("a.org")).rest();

    assertEquals(List.of("", subject + " second"), subjects(versions));
    assertEquals("M a.org", versions.getLast().commit().author());
  }

  @Test
  void theCommitsThatAreWantedComeInPagesWithTheirWords() throws Exception {
    String odd = "@:\"%x00 M\ta.org \u00e9\u4e2d";
    git(here, "commit", "--quiet", "--allow-empty", "-m", odd);
    Repositories.write(here, "a.org", "a\n");
    git(here, "add", "a.org");
    git(here, "commit", "--quiet", "-m", "not this one");
    git(here, "commit", "--quiet", "--allow-empty", "-m", "--amend\nsecond\n\nbody");

    Repository repository = open(here);
    try (Listing<Commit> commits =
        repository.commits(commit -> !commit.subject().equals("not this one"))) {
      assertEquals(
          List.of("--amend second", odd), commits.next(2).stream().map(Commit::subject).toList());
      assertEquals(List.of("start"), commits.next(2).stream().map(Commit::subject).toList());
    }
    assertEquals(4, repository.commits(_ -> true).rest().size());
  }

  /** Only the trailers of a message count: neither its subject nor a paragraph before others. */
  @Test
  void aMarkIsKnownByTheTrailerWhoeverWroteIt() throws Exception {
    git(here, "commit", "--quiet", "--allow-empty", "-m", "marked", "-m", Commit.MARK);
    git(
        here,
        "commit",
        "--quiet",
        "--allow-empty",
        "-m",
        "by hand",
        "-m",
        "Some words.",
        "-m",
        "Signed-off-by: Ann <ann@example.invalid>\nMarked-with: another\nmarked-with:orgami");
    git(here, "commit", "--quiet", "--allow-empty", "-m", Commit.MARK);
    git(
        here,
        "commit",
        "--quiet",
        "--allow-empty",
        "-m",
        "quoted",
        "-m",
        Commit.MARK,
        "-m",
        "End.");
    git(here, "commit", "--quiet", "--allow-empty", "-m", "x", "-m", "Marked-with: another");

    Repository repository = open(here);
    assertEquals(
        List.of("by hand", "marked"),
        repository.commits(Commit::isMark).rest().stream().map(Commit::subject).toList());
  }

  @Test
  void theSettingsOfTheUserDoNotChangeWhatIsRead() throws Exception {
    commit(here, "a.org", "one\ntwo\n", "one");
    commit(here, "a.org", "one\n2\n", "changed");
    String changed = git(here, "rev-parse", "HEAD");
    Files.writeString(here.resolve(".git/ignored-commits"), changed + "\n");
    for (String setting :
        List.of(
            "log.showRoot=false",
            "log.showSignature=true",
            "log.follow=true",
            "log.date=relative",
            "trailer.separators==",
            "color.ui=always",
            "diff.renames=false",
            "diff.noprefix=true",
            "diff.external=false",
            "status.showUntrackedFiles=no",
            "status.aheadBehind=false",
            "status.branch=false",
            "status.showStash=true",
            "blame.ignoreRevsFile=.git/ignored-commits",
            "blame.showEmail=true",
            "format.pretty=oneline",
            "core.quotePath=true",
            "core.pager=false")) {
      String[] parts = setting.split("=", 2);
      git(here, "config", parts[0], parts[1]);
    }
    git(here, "commit", "--quiet", "--allow-empty", "-m", "a mark", "-m", Commit.MARK);
    move("a.org", "b.org", "two");
    Repositories.write(here, "new.org", "new\n");
    Repository repository = open(here);

    assertEquals(
        List.of("a mark"),
        repository.commits(Commit::isMark).rest().stream().map(Commit::subject).toList());
    assertEquals(
        List.of("two", "changed", "one"), subjects(repository.versions(Path.of("b.org")).rest()));
    assertEquals(
        Change.Kind.RENAMED, repository.changed(repository.head().orElseThrow()).getFirst().kind());
    assertEquals(changed, repository.ages(Path.of("b.org")).orElseThrow().get(1).commit());
    RepositoryState state = repository.state(List.of(Path.of("new.org")));
    assertEquals(Map.of(Path.of("new.org"), Uncommitted.NEW), state.files());
    assertEquals(OptionalInt.of(4), state.toSend());
    String first = git(here, "rev-list", "--max-parents=0", "HEAD");
    assertEquals(2, repository.changed(first).size());
  }

  @Test
  void refusesAPathThatIsNotBelowTheTop() throws Exception {
    Repository repository = open(here);
    String head = repository.head().orElseThrow();
    for (Path path :
        List.of(Path.of("..", "there", "agenda.org"), repositories.there, here, Path.of(""))) {
      assertThrows(IllegalArgumentException.class, () -> repository.versions(path));
    }
    for (String path : List.of("", "/a", "a//b", "../a", "a/.", "a\0b")) {
      assertThrows(IllegalArgumentException.class, () -> repository.content(head, path));
      assertThrows(IllegalArgumentException.class, () -> repository.file(path));
    }
    for (String commit : List.of("HEAD", "--all", "", head.substring(1))) {
      assertThrows(IllegalArgumentException.class, () -> repository.changed(commit));
      assertThrows(IllegalArgumentException.class, () -> repository.content(commit, "a"));
    }
  }

  @Test
  void takesAPathThroughALink() throws Exception {
    assumeFalse(WINDOWS, "needs a right");
    Path link = Files.createSymbolicLink(repositories.directory.resolve("link"), here);

    assertEquals(1, open(link).versions(link.resolve("agenda.org")).rest().size());
    assertEquals(List.of(), open(link).versions(link.resolve("no/such.org")).rest());
  }

  // Contents

  @Test
  void givesTheBytesAndTheTextOfAVersion() throws Exception {
    byte[] bytes = {'a', '\r', '\n', 0, (byte) 0xff, '\n'};
    Files.write(here.resolve("bytes.org"), bytes);
    commit(here, "empty.org", "", "empty");
    commit(here, "text.org", "\u00e9\n", "text");
    git(here, "add", "--all");
    git(here, "commit", "--quiet", "-m", "bytes");
    Repository repository = open(here);
    String head = repository.head().orElseThrow();

    // Each answer begins where the one before ends.
    for (int i = 0; i < 2; i++) {
      assertArrayEquals(
          bytes,
          assertInstanceOf(Content.Found.class, repository.content(head, "bytes.org")).bytes());
      assertEquals(new Content.Absent(), repository.content(head, "no such.org"));
      assertEquals("", text(repository, head, "empty.org"));
      assertEquals("\u00e9\n", text(repository, head, "text.org"));
      assertEquals(new TextContent.NotText(4), repository.text(head, "bytes.org"));
    }
    assertEquals(new TextContent.Absent(), repository.text(head, "no such.org"));
    assertEquals(new Content.Absent(), repository.content("0".repeat(40), "text.org"));
    assertEquals(1, batches.size());
  }

  @Test
  void aDirectoryIsNoFile() throws Exception {
    commit(here, "deep/a.org", "a\n", "made");
    Repository repository = open(here);

    assertEquals(new Content.Absent(), repository.content(repository.head().orElseThrow(), "deep"));
  }

  @Test
  void aVersionBeyondTheLimitIsTooLarge() throws Exception {
    byte[] large = new byte[Repository.MAX_CONTENT + 1];
    Files.write(here.resolve("large"), large);
    Files.write(here.resolve("limit"), Arrays.copyOf(large, Repository.MAX_CONTENT));
    git(here, "add", "--all");
    git(here, "commit", "--quiet", "-m", "large");
    Repository repository = open(here);
    String head = repository.head().orElseThrow();

    assertEquals(new Content.TooLarge(large.length), repository.content(head, "large"));
    assertEquals(new TextContent.TooLarge(large.length), repository.text(head, "large"));
    assertInstanceOf(Content.Found.class, repository.content(head, "limit"));
    assertEquals("* First\n", text(repository, head, "agenda.org"));
  }

  @Test
  void theGitThatReadsVersionsIsStartedAgainWhenItDied() throws Exception {
    Repository repository = open(here);
    String head = repository.head().orElseThrow();
    assertEquals("* First\n", text(repository, head, "agenda.org"));

    batches.getFirst().destroyForcibly().waitFor();

    assertEquals("* First\n", text(repository, head, "agenda.org"));
    assertEquals(2, batches.size());
  }

  @Test
  void theGitThatReadsVersionsEndsWhenItIsIdleOrClosed() throws Exception {
    Repository repository =
        open(here, runner(), new Repository.Limits(LONG, LONG, Duration.ofMillis(50)));
    String head = repository.head().orElseThrow();
    assertEquals("* First\n", text(repository, head, "agenda.org"));

    assertTrue(batches.getFirst().waitFor(20, TimeUnit.SECONDS));

    assertEquals("* First\n", text(repository, head, "agenda.org"));
    repository.close();
    assertTrue(batches.getLast().waitFor(20, TimeUnit.SECONDS));
    assertEquals(
        GitException.Kind.INTERRUPTED,
        assertThrows(GitException.class, () -> repository.content(head, "agenda.org")).kind());
    assertTrue(batches.stream().noneMatch(Process::isAlive));
  }

  @Test
  void aGitThatSaysNothingIsNotWaitedForForEver() throws Exception {
    assumeFalse(WINDOWS, "needs a shell");
    Function<Path, GitProcess> silent =
        where ->
            new GitProcess(
                description ->
                    description.command().contains("rev-parse")
                        ? repositories.startAny(description)
                        : description.command("sleep", "60").start(),
                where);
    Duration soon = Duration.ofSeconds(2);
    Repository repository = open(here, silent, new Repository.Limits(LONG, soon, LONG));
    Repository impatient = open(here, silent, new Repository.Limits(soon, soon, LONG));
    String head = repository.head().orElseThrow();

    Listing<FileVersion> versions = repository.versions(Path.of("agenda.org"));
    assertEquals(
        GitException.Kind.TIMEOUT, assertThrows(GitException.class, versions::next).kind());
    assertEquals(Optional.empty(), versions.next());
    assertEquals(
        GitException.Kind.TIMEOUT,
        assertThrows(GitException.class, () -> impatient.content(head, "agenda.org")).kind());
  }

  // Ages

  @Test
  void tellsForEachLineTheCommitThatLastChangedIt() throws Exception {
    String text = "one\ntwo\nthree\nfour";
    Path story =
        new History()
            .commit(History.START, "a", "a.org", text)
            .commit(History.START + 10, "b", "a.org", text.replace("two", "2"))
            .commit(History.START + 20, "c", "a.org", null, "b.org", text.replace("two", "2"))
            .commit(History.START + 30, "d", "b.org", "zero\n" + text.replace("two", "2") + "\n")
            .writeTo(repositories, "story");
    Repositories.write(story, "b.org", "not committed\n");
    Repository repository = open(story);
    List<String> ids = git(story, "rev-list", "--reverse", "HEAD").lines().toList();

    List<LineAge> ages = repository.ages(Path.of("b.org")).orElseThrow();

    assertEquals(
        List.of(ids.get(3), ids.get(0), ids.get(1), ids.get(0), ids.get(3)),
        ages.stream().map(LineAge::commit).toList());
    assertEquals(
        List.of(30L, 0L, 10L, 0L, 30L),
        ages.stream().map(age -> age.instant().getEpochSecond() - History.START).toList());
    assertEquals(Optional.empty(), repository.ages(Path.of("a.org")));
  }

  // The folder

  @Test
  void tellsWhatACommitAndTwoCommitsChanged() throws Exception {
    commit(here, "a.org", lines(20), "one");
    commit(here, "b.org", "b\n", "two");
    Repository repository = open(here);
    String before = repository.head().orElseThrow();
    git(here, "mv", "a.org", "c d.org");
    git(here, "rm", "--quiet", "b.org");
    Repositories.write(here, "agenda.org", "other\n");
    Repositories.write(here, "new.org", "new\n");
    git(here, "add", "--all");
    git(here, "commit", "--quiet", "-m", "three");
    String after = repository.head().orElseThrow();
    Set<Change> expected =
        Set.of(
            new Change(Change.Kind.RENAMED, "c d.org", Optional.of("a.org")),
            Change.of(Change.Kind.DELETED, "b.org"),
            Change.of(Change.Kind.MODIFIED, "agenda.org"),
            Change.of(Change.Kind.ADDED, "new.org"));

    assertEquals(expected, Set.copyOf(repository.changed(after)));
    assertEquals(expected, Set.copyOf(repository.changedBetween(before, after)));
    assertEquals(List.of(), repository.changedBetween(after, after));
    assertEquals(4, repository.changedBetween(repository.objectFormat().emptyTree(), after).size());
    String unknown = "0".repeat(39) + "1";
    assertThrows(GitException.class, () -> repository.changed(unknown));
  }

  @Test
  void findsWhereAWordCameAndWent() throws Exception {
    Path story =
        new History()
            .commit(History.START, "came", "a/x.org", "Word \u00c9t\u00e9\n", "b/y.org", "-Word\n")
            .commit(History.START + 1, "other", "a/x.org", "Word \u00c9t\u00e9\nmore\n")
            .commit(History.START + 2, "went", "a/x.org", "more\n")
            .commit(History.START + 3, "lower", "b/y.org", "-Word word\n")
            .writeTo(repositories, "story");
    Repository repository = open(story);

    Listing<CommitChanges> all = mentions(repository, "Word", Optional.empty(), 9);
    List<CommitChanges> found = all.rest();
    assertEquals(List.of("went", "came"), commitSubjects(found));
    assertEquals(List.of(Change.of(Change.Kind.MODIFIED, "a/x.org")), found.getFirst().changes());
    assertEquals(2, found.getLast().changes().size());
    assertEquals(Optional.empty(), all.stopped());
    assertEquals(
        List.of("lower", "came"),
        commitSubjects(
            repository
                .mentions(
                    "WORD", Repository.Letters.ANY_CASE, Optional.of(story.resolve("b")), 9, LONG)
                .rest()));
    assertEquals(
        List.of("came"),
        commitSubjects(mentions(repository, "-Word", Optional.of(story), 9).rest()));

    Listing<CommitChanges> one = mentions(repository, "Word", Optional.empty(), 1);
    assertEquals(List.of("went"), commitSubjects(one.rest()));
    assertEquals(Optional.of(Listing.Stop.COUNT), one.stopped());
    assertThrows(
        IllegalArgumentException.class, () -> mentions(repository, "", Optional.empty(), 1));
  }

  @Test
  void aTextIsSearchedInTheFormsOfItsLetters() throws Exception {
    String odd = ".*[](){}|+?^$\\";
    String apart = Normalizer.normalize("\u00e9t\u00e9", Normalizer.Form.NFD);
    String[] texts = {
      "small", "un \u00e9t\u00e9\n",
      "capital", "un \u00c9T\u00c9\n",
      "bare", "un ete\n",
      "apart", "un " + apart + "\n",
      "ligature", "\u0152UF \u1e9e\n",
      "odd", "x" + odd + "x\n",
      "syllable", "\uac01\n",
      "syllable apart", Normalizer.normalize("\uac01\n", Normalizer.Form.NFD),
      "other", "un \u00e0t\u00e8 a.b axb\n",
    };
    History history = new History();
    for (int i = 0; i < texts.length; i += 2) {
      history.commit(i + 1, texts[i], "n" + i + ".org", texts[i + 1]);
    }
    Repository repository = open(history.writeTo(repositories, "story"));
    Repository.Letters exact = Repository.Letters.EXACT;
    Repository.Letters anyCase = Repository.Letters.ANY_CASE;
    Repository.Letters anyAccent = Repository.Letters.ANY_ACCENT;
    Repository.Letters any = Repository.Letters.ANY_CASE_OR_ACCENT;

    String summer = "\u00e9t\u00e9";
    assertEquals(List.of("small"), subjectsWith(repository, summer, exact));
    assertEquals(List.of("capital", "small"), subjectsWith(repository, summer, anyCase));
    assertEquals(List.of("apart", "bare", "small"), subjectsWith(repository, summer, anyAccent));
    for (String typed : List.of(summer, "ETE", apart)) {
      assertEquals(
          List.of("apart", "bare", "capital", "small"), subjectsWith(repository, typed, any));
    }
    assertEquals(List.of("apart"), subjectsWith(repository, apart, exact));
    assertEquals(List.of("apart"), subjectsWith(repository, apart, anyCase));
    assertEquals(List.of("syllable"), subjectsWith(repository, "\uac01", anyCase));
    assertEquals(
        List.of("syllable apart", "syllable"), subjectsWith(repository, "\uac01", anyAccent));
    assertEquals(List.of("ligature"), subjectsWith(repository, "\u0153uf \u00df", anyCase));
    assertEquals(List.of(), subjectsWith(repository, "oeuf", any));

    for (Repository.Letters letters : Repository.Letters.values()) {
      assertEquals(List.of("odd"), subjectsWith(repository, odd, letters));
      assertEquals(List.of("other"), subjectsWith(repository, "a.b", letters));
      for (int i = 0; i < odd.length(); i++) {
        String one = odd.substring(i, i + 1);
        assertEquals(
            one.equals(".") ? List.of("other", "odd") : List.of("odd"),
            subjectsWith(repository, one, letters),
            one);
      }
    }
  }

  /** The longest expressions reach git whole; a longer text is searched as it is. */
  @Test
  void aLongTextIsSearchedToo() throws Exception {
    String text = "Un jardin ferm\u00e9 ".repeat(20);
    Path story =
        new History()
            .commit(1, "first", "a.org", text + "\n")
            .commit(2, "second", "b.org", text.toUpperCase(Locale.ROOT) + "\n")
            .writeTo(repositories, "story");
    Repository repository = open(story);
    Repository.Letters any = Repository.Letters.ANY_CASE_OR_ACCENT;

    assertEquals(List.of("second", "first"), subjectsWith(repository, text.substring(0, 200), any));
    assertEquals(List.of("first"), subjectsWith(repository, text.substring(0, 201), any));
  }

  private static List<String> subjectsWith(
      Repository repository, String text, Repository.Letters letters) throws GitException {
    return commitSubjects(repository.mentions(text, letters, Optional.empty(), 99, LONG).rest());
  }

  @Test
  void aSearchStopsAtItsTimeAndSaysSo() throws Exception {
    assumeFalse(WINDOWS, "needs a shell");
    String id = "a".repeat(40);
    String file = ":100644 100644 " + id + " " + id + " M";
    String script =
        ("printf '@" + id + "\\0\\0000\\0Ann\\0subject\\0\\0\\n" + file + "\\0a.org\\0'; ")
            + "exec sleep 60";
    Repository repository =
        open(
            here,
            where ->
                new GitProcess(
                    description ->
                        description.command().contains("log")
                            ? description.command("sh", "-c", script).start()
                            : repositories.startAny(description),
                    where),
            Repository.Limits.STANDARD);

    try (Listing<CommitChanges> found =
        repository.mentions(
            "x", Repository.Letters.EXACT, Optional.empty(), 9, Duration.ofSeconds(1))) {
      assertEquals("subject", found.next().orElseThrow().commit().subject());
      assertEquals(Optional.empty(), found.stopped());
      assertEquals(Optional.empty(), found.next());
      assertEquals(Optional.of(Listing.Stop.TIME), found.stopped());
    }
  }

  @Test
  void listsTheFilesThatWereDeleted() throws Exception {
    Path story =
        new History()
            .commit(1, "one", "a/x.org", lines(20), "a/y.org", "y\n", "b/z.org", "z\n")
            .commit(2, "two", "a/y.org", null, "b/z.org", null)
            .commit(3, "three", "a/x.org", null, "c/x.org", lines(20))
            .commit(4, "four", "a/y.org", "again\n")
            .commit(5, "five", "a/y.org", null)
            .writeTo(repositories, "story");
    Repository repository = open(story);

    List<DeletedFile> deleted = repository.deleted(List.of(story.resolve("a"))).rest();

    // Neither the renamed file nor the one of another directory.
    assertEquals(List.of("a/y.org", "a/y.org"), deleted.stream().map(DeletedFile::path).toList());
    assertEquals(
        List.of(5L, 2L),
        deleted.stream().map(file -> file.commit().instant().getEpochSecond()).toList());
    assertEquals("again\n", text(repository, deleted.getFirst().before(), "a/y.org"));
    assertEquals("y\n", text(repository, deleted.getLast().before(), "a/y.org"));
    assertEquals(3, repository.deleted(List.of(story)).rest().size());
    assertEquals(List.of(), repository.deleted(List.of()).rest());
  }

  @Test
  void findsAFileThatLivedOnAnotherBranchOnly() throws Exception {
    git(here, "checkout", "--quiet", "-b", "side");
    commit(here, "short.org", "a word\n", "made");
    git(here, "rm", "--quiet", "short.org");
    git(here, "commit", "--quiet", "-m", "gone");
    git(here, "checkout", "--quiet", "main");
    commit(here, "main.org", "m\n", "main");
    git(here, "merge", "--quiet", "--no-edit", "side");
    Repository repository = open(here);

    assertEquals(1, repository.deleted(List.of(here)).rest().size());
    assertEquals(
        2, mentions(repository, "a word", Optional.of(here.resolve("short.org")), 9).rest().size());
  }

  @Test
  void listsTheCommitsOfAPeriodByTheirOwnTime() throws Exception {
    Path story =
        new History()
            .commit(1000, "early", "a.org", "1\n")
            .commit(2000, "first", "a.org", "2\n")
            // Written in the period, made anew after it.
            .commit(2500, 3500, "again", "b.org", "b\n")
            .commit(3000, 3600, "late", "a.org", "3\n")
            .writeTo(repositories, "story");
    Repository repository = open(story);

    List<CommitChanges> found =
        repository.between(Instant.ofEpochSecond(2000), Instant.ofEpochSecond(3000)).rest();

    assertEquals(List.of("again", "first"), commitSubjects(found));
    assertEquals(List.of(Change.of(Change.Kind.ADDED, "b.org")), found.getFirst().changes());
    assertEquals(4, repository.between(Instant.ofEpochSecond(-5), Instant.now()).rest().size());

    List<String> ids = git(story, "rev-list", "--reverse", "HEAD").lines().toList();
    assertEquals(Optional.empty(), repository.lastBefore(Instant.ofEpochSecond(1000)));
    assertEquals(Optional.of(ids.get(0)), repository.lastBefore(Instant.ofEpochSecond(1000, 1)));
    assertEquals(Optional.of(ids.get(1)), repository.lastBefore(Instant.ofEpochSecond(3500)));
    assertEquals(Optional.of(ids.get(3)), repository.lastBefore(Instant.now()));
    assertEquals(Optional.empty(), repository.lastBefore(Instant.EPOCH));
  }

  @Test
  void findsWhereTwoHistoriesPart() throws Exception {
    Repository repository = open(here);
    String base = repository.head().orElseThrow();
    commit(here, "a.org", "a\n", "here");
    String one = repository.head().orElseThrow();
    git(here, "checkout", "--quiet", "-b", "side", base);
    commit(here, "b.org", "b\n", "side");
    String other = repository.head().orElseThrow();
    git(here, "checkout", "--quiet", "--orphan", "strange");
    git(here, "commit", "--quiet", "-m", "strange");
    String strange = repository.head().orElseThrow();

    assertEquals(Optional.of(base), repository.commonAncestor(one, other));
    assertEquals(Optional.of(base), repository.commonAncestor(base, other));
    assertEquals(Optional.empty(), repository.commonAncestor(one, strange));
  }

  // Many

  @Test
  void givesTheFirstVersionsOfALongHistoryBeforeTheLast() throws Exception {
    History history = new History();
    for (int i = 0; i < 5000; i++) {
      history.commit(History.START + i, "change " + i, i % 2 == 0 ? "a.org" : "b.org", i + "\n");
    }
    Path story = history.writeTo(repositories, "long");
    Repository repository = open(story);
    long best = Long.MAX_VALUE;
    for (int round = 0; round < 5; round++) {
      long start = System.nanoTime();
      try (Listing<FileVersion> versions = repository.versions(Path.of("a.org"))) {
        List<FileVersion> first = versions.next(100);
        best = Math.min(best, System.nanoTime() - start);
        assertEquals(100, first.size());
        assertEquals("change 4998", first.getFirst().commit().subject());
      }
    }
    // The budget is 150 ms; a loaded machine gets more.
    assertTrue(best < Duration.ofMillis(600).toNanos(), "took " + best / 1_000_000 + " ms");
    assertEquals(2500, repository.versions(Path.of("a.org")).rest().size());
  }

  @Test
  void aListingThatIsClosedEndsItsGit() throws Exception {
    Listing<FileVersion> versions = open(here).versions(Path.of("agenda.org"));
    versions.close();
    versions.close();

    assertEquals(
        GitException.Kind.INTERRUPTED, assertThrows(GitException.class, versions::next).kind());
  }

  // Help

  private Function<Path, GitProcess> runner() {
    return where ->
        new GitProcess(
            description -> {
              Process process = repositories.startAny(description);
              if (description.command().contains("--batch")) {
                batches.add(process);
              }
              return process;
            },
            where);
  }

  private Repository open(Path where) throws GitException {
    return open(where, runner(), Repository.Limits.STANDARD);
  }

  private Repository open(Path where, Function<Path, GitProcess> runner, Repository.Limits limits)
      throws GitException {
    Repository repository =
        assertInstanceOf(Repository.Search.Found.class, Repository.find(runner, where, limits))
            .repository();
    opened.add(repository);
    return repository;
  }

  private static Listing<CommitChanges> mentions(
      Repository repository, String text, Optional<Path> under, int count) throws GitException {
    return repository.mentions(text, Repository.Letters.EXACT, under, count, LONG);
  }

  private static String text(Repository repository, String commit, String path)
      throws GitException {
    return assertInstanceOf(TextContent.Found.class, repository.text(commit, path)).source().text();
  }

  private static List<String> subjects(List<FileVersion> versions) {
    return versions.stream().map(version -> version.commit().subject()).toList();
  }

  private static List<String> commitSubjects(List<CommitChanges> commits) {
    return commits.stream().map(commit -> commit.commit().subject()).toList();
  }

  private static String lines(int count) {
    return IntStream.range(0, count)
        .mapToObj(i -> "line " + i + "\n")
        .collect(Collectors.joining());
  }

  private String git(Path where, String... arguments) throws IOException {
    return repositories.git(where, arguments);
  }

  private void commit(Path where, String file, String text, String subject) throws IOException {
    Repositories.write(where, file, text);
    git(where, "add", "--", file);
    git(
        where,
        "-c",
        "user.name=Test",
        "-c",
        "user.email=test@example.invalid",
        "commit",
        "--quiet",
        "-m",
        subject);
  }

  private void move(String from, String to, String subject) throws IOException {
    Files.createDirectories(here.resolve(to).getParent());
    git(here, "mv", from, to);
    git(here, "commit", "--quiet", "-m", subject);
  }
}
