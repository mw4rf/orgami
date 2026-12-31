package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.abort;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.git.Commit;
import orgami.engine.git.Content;
import orgami.engine.git.FileVersion;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.sync.Repositories;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.store.BackupReader;
import orgami.store.Fingerprint;
import orgami.store.Operation;
import orgami.store.Retention;
import orgami.store.StoredBackup;
import orgami.store.SyntaxResolver;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** With the real git, and a real vault in a temporary directory. */
class TimelineTest {
  private static final Instant START = Instant.now().truncatedTo(ChronoUnit.SECONDS);
  private static final String NOTE = "note.org";

  @TempDir private Path temporary;

  private final List<AutoCloseable> opened = new ArrayList<>();

  /** The words of the commands that the timelines ran. */
  private final Set<String> asked = ConcurrentHashMap.newKeySet();

  private Repositories repositories;
  private Path here;
  private Path application;

  @BeforeEach
  void makeRepositories() throws IOException {
    repositories = new Repositories(temporary);
    here = repositories.here;
    application = repositories.directory.resolve("application");
  }

  @AfterEach
  void close() throws Exception {
    for (AutoCloseable one : opened.reversed()) {
      one.close();
    }
  }

  // The scenario

  @Test
  void theVersionsOfANoteWithTheirOrigins() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    commit(here, -60, "made");
    desk.addLine("add-first", NOTE, "one");
    desk.addLine("add-second", NOTE, "two");
    // Another program, which knows nothing of orgami.
    Files.writeString(here.resolve(NOTE), "* A\nby Emacs\n");
    desk.addLine("add-third", NOTE, "three");
    commit(here, 60, "changed");
    repositories.git(here, "push", "--quiet");

    Path there = repositories.there;
    repositories.git(there, "config", "user.name", "Someone");
    repositories.git(there, "pull", "--quiet");
    Repositories.write(there, NOTE, "* A\nfrom there\n");
    commit(there, 120, "other");
    repositories.git(there, "push", "--quiet");
    repositories.git(here, "pull", "--quiet");
    Files.writeString(here.resolve(NOTE), "* A\nfrom there\nand here\n");

    Timeline timeline = timeline(NOTE);
    List<Version> versions = timeline.next(100);

    assertEquals(Timeline.Source.REPOSITORY, timeline.source());
    assertEquals(
        List.of(
            "* A\nfrom there\nand here\n",
            "* A\nfrom there\n",
            "* A\nby Emacs\nthree\n",
            "* A\nby Emacs\n",
            "* A\none\n",
            "* A\n"),
        texts(timeline, versions));
    assertEquals(
        List.of(
            new Version.Origin.Now(),
            new Version.Origin.OtherAuthor("Someone"),
            new Version.Origin.ThisMachine(),
            new Version.Origin.ChangedElsewhere(),
            new Version.Origin.OrgamiWrite("add-first"),
            new Version.Origin.ThisMachine()),
        versions.stream().map(Version::origin).toList());
    assertEquals(at(120), versions.get(1).instant());
    for (int i = 0; i < versions.size(); i++) {
      byte[] bytes = texts(timeline, versions).get(i).getBytes(StandardCharsets.UTF_8);
      assertEquals(Optional.of(Fingerprint.of(bytes)), timeline.content(versions.get(i)));
      // Only what is known without git is in the list.
      assertEquals(
          !(versions.get(i).id() instanceof VersionId.Commit),
          versions.get(i).content().isPresent());
    }
    assertEquals(List.of(), timeline.next(1));
    assertFalse(timeline.backupsUnreadable());
    assertFalse(versions.toString().contains("Someone") || versions.toString().contains(NOTE));
  }

  // Backups and commits

  @ParameterizedTest
  @ValueSource(strings = {"sha1", "sha256"})
  void aBackupThatIsInACommitIsNotListedTwice(String format) throws Exception {
    Path notes = newRepository("notes", format);
    Desk desk = new Desk(notes);
    desk.create(NOTE, "* A\n");
    commit(notes, -300, "first");
    Files.writeString(notes.resolve(NOTE), "* A\nx\n");
    commit(notes, -240, "second");
    Files.writeString(notes.resolve(NOTE), "* A\ny\n");
    commit(notes, -180, "third");
    // Back to the first content, whose commit is not the last one, and then replaced by orgami.
    Files.writeString(notes.resolve(NOTE), "* A\n");
    desk.addLine("add", NOTE, "one");
    desk.addLine("add", NOTE, "two");

    Timeline timeline = timeline(notes, NOTE, HistoryPreferences.DEFAULTS, _ -> false);
    assertEquals(List.of("Now", "Backup", "Commit", "Commit", "Commit"), kinds(timeline.next(100)));
    HistoryPreferences without =
        new HistoryPreferences(false, HistoryPreferences.Compare.PREVIOUS, 500, 200);
    assertEquals(
        List.of("Now", "Commit", "Commit", "Commit"),
        kinds(timeline(notes, NOTE, without, _ -> false).next(100)));
  }

  @Test
  void noContentOfACommitIsReadForTheList() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    commit(here, -300, "first");
    desk.addLine("add", NOTE, "one");
    commit(here, -240, "second");
    desk.addLine("add", NOTE, "two");
    desk.addLine("add", NOTE, "three");
    Timeline timeline = timeline(NOTE);

    List<Version> versions = timeline.next(100);
    assertEquals(List.of("Now", "Backup", "Commit", "Commit"), kinds(versions));
    assertFalse(asked.contains("cat-file"));
    // The test of the test.
    timeline.content(versions.getLast());
    assertTrue(asked.contains("cat-file"));
  }

  @Test
  void whereGitConvertsLineEndsABackupIsBesideItsCommit() throws Exception {
    Files.writeString(here.resolve(".gitattributes"), "*.org text eol=crlf\n");
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\r\n");
    commit(here, -60, "made");
    Files.writeString(here.resolve(NOTE), "* A\r\nx\r\n");
    commit(here, -30, "changed");
    Files.writeString(here.resolve(NOTE), "* A\r\n");
    desk.addLine("add", NOTE, "one\r");

    Timeline timeline = timeline(NOTE);
    List<Version> versions = timeline.next(9);
    assertEquals(List.of("Now", "Backup", "Commit", "Commit"), kinds(versions));
    assertEquals(List.of("* A\r\n", "* A\nx\n", "* A\n"), texts(timeline, versions.subList(1, 4)));
  }

  @Test
  void aBackupThatCannotBeReadIsListedAllTheSame() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    commit(here, 0, "made");
    desk.addLine("add", NOTE, "one");
    commit(here, 60, "changed");
    assertEquals(List.of("Commit", "Commit"), kinds(timeline(NOTE).next(9)));

    StoredBackup backup =
        new BackupReader(workspace(here), Optional.of(application))
            .backups(here.resolve(NOTE))
            .orElseThrow()
            .getFirst()
            .backup();
    Files.delete(backup.location());
    // A backup that is not in the list of the vault any more is no version either.
    assertEquals(List.of("Commit", "Commit"), kinds(timeline(NOTE).next(9)));
    Files.writeString(backup.location(), "damaged");
    assertTrue(kinds(timeline(NOTE).next(9)).contains("Backup"));
  }

  @Test
  void aCommitOfTheSameSecondCameAfterTheBackup() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    desk.addLine("add", NOTE, "one");
    Path note = here.resolve(NOTE);
    Instant written =
        new BackupReader(workspace(here), Optional.of(application))
            .backups(note)
            .orElseThrow()
            .getFirst()
            .madeBy()
            .orElseThrow()
            .time();
    commitAt(here, written.truncatedTo(ChronoUnit.SECONDS), "same second");
    assertEquals(List.of("Commit", "Backup"), kinds(timeline(NOTE).next(9)));
  }

  @Test
  void aNoteInNoCommitHasItsBackupsAndNow() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    desk.addLine("add", NOTE, "one");
    Timeline timeline = timeline(NOTE);

    assertEquals(List.of("* A\none\n", "* A\n"), texts(timeline, timeline.next(9)));
    assertEquals(Timeline.Source.REPOSITORY, timeline.source());

    // Git does not name an ignored file among those that differ.
    Files.writeString(here.resolve(".gitignore"), NOTE + "\n");
    assertEquals(List.of("Now", "Backup"), kinds(timeline(NOTE).next(9)));
  }

  @Test
  void outsideARepositoryThereAreBackupsOnly() throws Exception {
    Path plain = Files.createDirectories(repositories.directory.resolve("plain"));
    Desk desk = new Desk(plain);
    desk.create(NOTE, "* A\n");
    desk.addLine("add", NOTE, "one");

    Timeline none = timeline(plain, Optional.empty(), NOTE);
    assertEquals(Timeline.Source.NO_REPOSITORY, none.source());
    List<Version> versions = none.next(9);
    assertEquals(List.of("* A\n"), texts(none, versions));
    assertEquals(new Version.Origin.OrgamiWrite("create"), versions.getFirst().origin());

    // A repository that is somewhere else is none.
    Timeline other = timeline(plain, Optional.of(open(here)), NOTE);
    assertEquals(Timeline.Source.NO_REPOSITORY, other.source());
    assertEquals(List.of("Backup"), kinds(other.next(9)));
  }

  @Test
  void aVaultThatCannotBeReadIsTold() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    commit(here, 0, "made");
    Path backups = application.resolve("backups");
    Files.move(backups, application.resolve("aside"));
    Files.writeString(backups, "not a directory");

    Timeline timeline = timeline(NOTE);
    assertEquals(List.of("Commit"), kinds(timeline.next(9)));
    assertTrue(timeline.backupsUnreadable());
  }

  @Test
  void aBackupThatIsGoneHasNoText() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    desk.addLine("add", NOTE, "one");
    Timeline timeline = timeline(NOTE);
    VersionId.Backup backup =
        assertInstanceOf(VersionId.Backup.class, timeline.next(9).getLast().id());
    Files.delete(backup.stored().location());
    assertInstanceOf(TextContent.Absent.class, timeline.text(backup));
  }

  // Commits

  @Test
  void neighboursWithTheSameBytesAreOne() throws Exception {
    Repositories.write(here, "old.org", "* A\nsome text that git knows again\n");
    commit(here, 0, "made");
    repositories.git(here, "mv", "old.org", NOTE);
    commit(here, 60, "renamed");
    // Another mode, the same bytes: git says that the file differs.
    assertTrue(here.resolve(NOTE).toFile().setExecutable(true));

    List<Version> versions = timeline(NOTE).next(9);
    assertEquals(1, versions.size());
    assertEquals("old.org", ((VersionId.Commit) versions.getFirst().id()).path());
    // The name is not lost.
    Version named =
        timeline(here, NOTE, HistoryPreferences.DEFAULTS, "renamed"::equals).next(9).getFirst();
    assertEquals(Optional.of("renamed"), named.name());
    assertEquals(NOTE, ((VersionId.Commit) named.id()).path());
  }

  @Test
  void aDeletedNoteHasTheVersionsFromBefore() throws Exception {
    Repositories.write(here, NOTE, "* A\n");
    commit(here, 0, "made");
    repositories.git(here, "rm", "--quiet", NOTE);
    assertEquals(List.of("Commit"), kinds(timeline(NOTE).next(9)));
    commit(here, 60, "deleted");
    assertEquals(List.of("Commit"), kinds(timeline(NOTE).next(9)));
  }

  @Test
  void whatIsNoTextIsAVersionAllTheSame() throws Exception {
    byte[] bytes = {'*', ' ', (byte) 0xff, '\n'};
    Files.write(here.resolve(NOTE), bytes);
    commit(here, 0, "made");
    Timeline timeline = timeline(NOTE);
    Version version = timeline.next(9).getFirst();
    assertEquals(new TextContent.NotText(2), timeline.text(version.id()));
    assertEquals(Optional.of(Fingerprint.of(bytes)), timeline.content(version));
  }

  @Test
  void aLinkHasTheVersionsOfItsTarget() throws Exception {
    Repositories.write(here, NOTE, "* A\n");
    commit(here, 0, "made");
    try {
      Files.createSymbolicLink(here.resolve("link.org"), Path.of(NOTE));
    } catch (IOException | UnsupportedOperationException e) {
      abort("no symbolic links here");
    }
    commit(here, 60, "linked");
    Timeline timeline = timeline("link.org");
    assertEquals(List.of("* A\n"), texts(timeline, timeline.next(9)));
  }

  @Test
  void aClosedTimelineGivesNoMore() throws Exception {
    Repositories.write(here, NOTE, "* A\n");
    commit(here, 0, "made");
    Timeline timeline = timeline(NOTE);
    Version version = timeline.next(1).getFirst();
    timeline.close();
    assertEquals(
        GitException.Kind.INTERRUPTED,
        assertThrows(GitException.class, () -> timeline.next(1)).kind());
    assertInstanceOf(TextContent.Found.class, timeline.text(version.id()));
  }

  @Test
  void lookingWritesNothing() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    desk.addLine("add", NOTE, "one");
    commit(here, 0, "made");
    byte[] index = Files.readAllBytes(here.resolve(".git/index"));
    List<Path> before = tree();
    timeline(NOTE).next(9);
    assertEquals(before, tree());
    assertArrayEquals(index, Files.readAllBytes(here.resolve(".git/index")));

    Path nowhere = repositories.directory.resolve("nowhere");
    assertEquals(
        Optional.of(List.of()),
        new BackupReader(workspace(here), Optional.of(nowhere)).backups(here.resolve(NOTE)));
    assertFalse(Files.exists(nowhere));
  }

  // Many

  @Test
  void aThousandVersionsComeInPages() throws Exception {
    Path notes = newRepository("many", "sha1");
    writeMany(notes, 1000, "a line of the note\n".repeat(200));
    Desk desk = new Desk(notes);
    desk.addLine("add", NOTE, "one");
    desk.addLine("add", NOTE, "two");
    // The backup "one" is in no commit: all of them have to be read before it is given.
    for (int round = 0; round < 3; round++) {
      Timeline timeline = timeline(notes, NOTE, HistoryPreferences.DEFAULTS, _ -> false);
      long start = System.nanoTime();
      List<Version> page = timeline.next(100);
      Duration first = Duration.ofNanos(System.nanoTime() - start);
      assertEquals(100, page.size());
      List<Version> all = new ArrayList<>(page);
      while (page.size() == 100) {
        page = timeline.next(100);
        all.addAll(page);
      }
      Duration whole = Duration.ofNanos(System.nanoTime() - start);
      assertEquals(1002, all.size());
      assertEquals(1002, all.stream().map(Version::id).distinct().count());
      System.out.println(
          "timeline of 1000 commits: first page "
              + first.toMillis()
              + " ms, all "
              + whole.toMillis()
              + " ms");
      // Far above the budget of 300 ms, which is for a quiet machine.
      assertTrue(first.compareTo(Duration.ofSeconds(10)) < 0);
    }
  }

  @Test
  void theFirstPageOfALargeNoteReadsNoneOfItsVersions() throws Exception {
    int count = 1000;
    Path notes = newRepository("large", "sha1");
    StringBuilder body = new StringBuilder();
    for (int line = 0; body.length() < 1_000_000; line++) {
      body.append("line ").append(line).append(" of a long note\n");
    }
    writeMany(notes, count, body.toString());
    Desk desk = new Desk(notes);
    desk.addLine("add", NOTE, "one");
    desk.addLine("add", NOTE, "two");
    Duration before = Duration.ofDays(1);
    Duration after = before;
    for (int round = 0; round < 3; round++) {
      Timeline timeline = timeline(notes, NOTE, HistoryPreferences.DEFAULTS, _ -> false);
      long start = System.nanoTime();
      List<Version> page = timeline.next(100);
      after = shortest(after, start);
      assertEquals(List.of("Now", "Backup", "Commit"), kinds(page).subList(0, 3));

      // As it was: each content is read and hashed before the backup is known to be in none.
      Repository repository = open(notes);
      start = System.nanoTime();
      Set<Fingerprint> contents = new HashSet<>();
      for (FileVersion version : repository.versions(notes.resolve(NOTE)).rest()) {
        contents.add(
            Fingerprint.of(
                assertInstanceOf(
                        Content.Found.class,
                        repository.content(version.commit().id(), version.path()))
                    .bytes()));
      }
      before = shortest(before, start);
      assertEquals(count, contents.size());
      assertTrue(contents.stream().allMatch(content -> content.size() > 1_000_000));
    }
    System.out.println(
        "timeline of 1000 commits of 1 MB, first page: contents read "
            + before.toMillis()
            + " ms, blobs compared "
            + after.toMillis()
            + " ms");
    // Far above the budget of 300 ms, which is for a quiet machine.
    assertTrue(after.compareTo(Duration.ofSeconds(3)) < 0, after::toString);
  }

  private static Duration shortest(Duration best, long start) {
    Duration taken = Duration.ofNanos(System.nanoTime() - start);
    return taken.compareTo(best) < 0 ? taken : best;
  }

  /** Writes them one by one: together they may be more than the memory holds. */
  private void writeMany(Path repository, int count, String body) throws Exception {
    fastImport(
        repository,
        input -> {
          for (int i = 1; i <= count; i++) {
            input.write(commitOf(i, "* A\n" + body + i + "\n").getBytes(StandardCharsets.UTF_8));
          }
        });
  }

  @FunctionalInterface
  private interface Commits {
    void writeTo(OutputStream input) throws IOException;
  }

  private void fastImport(Path repository, Commits commits) throws Exception {
    Process process =
        repositories.startAny(
            new ProcessBuilder("git", "fast-import", "--quiet")
                .directory(repository.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD));
    try (OutputStream input = process.getOutputStream()) {
      commits.writeTo(input);
    }
    assertEquals(0, process.waitFor());
    repositories.git(repository, "reset", "--quiet", "--hard");
  }

  private static String commitOf(int i, String text) {
    StringBuilder stream = new StringBuilder();
    stream.append("commit refs/heads/main\nmark :").append(i);
    stream.append("\ncommitter Test <test@example.invalid> ").append(1_600_000_000L + i * 60L);
    stream.append(" +0000\ndata 1\nx\n");
    stream.append(i > 1 ? "from :" + (i - 1) + "\n" : "");
    stream.append("M 100644 inline ").append(NOTE).append("\ndata ").append(text.length());
    return stream.append('\n').append(text).append('\n').toString();
  }

  // Commits that are there for their name

  /** The predicate of a test: what begins with a capital letter was written by somebody. */
  private static boolean isWritten(String subject) {
    return Character.isUpperCase(subject.charAt(0));
  }

  /** As orgami marks a version. */
  private void markAt(Path where, int minutes, String words) throws IOException {
    repositories.git(
        where,
        "commit",
        "--quiet",
        "--allow-empty",
        "--date=" + at(minutes),
        "--message=" + words,
        "--message=" + Commit.MARK);
  }

  private static List<String> said(List<Version> versions) {
    return versions.stream()
        .map(version ->
            version.name().orElse(version.id() instanceof VersionId.Commit ? "commit" : "other"))
        .toList();
  }

  @Test
  void aNamedCommitThatDidNotTouchTheNoteStandsAtItsPlace() throws Exception {
    Repositories.write(here, NOTE, "* A\n");
    markAt(here, 0, "Before the note");
    commit(here, 10, "made");
    markAt(here, 20, "First plan");
    Repositories.write(here, "other.org", "* Other\n");
    commit(here, 30, "another note, by itself");
    Repositories.write(here, NOTE, "* A\ntwo\n");
    commit(here, 40, "changed");
    markAt(here, 50, "Second plan");
    markAt(here, 55, "Third plan");
    Files.writeString(here.resolve(NOTE), "* A\nthree\n");

    Timeline timeline = timeline(here, NOTE, HistoryPreferences.DEFAULTS, TimelineTest::isWritten);
    List<Version> versions = new ArrayList<>(timeline.next(2));
    versions.addAll(timeline.next(1));
    versions.addAll(timeline.next(9));
    assertEquals(
        List.of("other", "Third plan", "Second plan", "commit", "First plan", "commit"),
        said(versions));
    assertEquals(
        List.of("* A\nthree\n", "* A\ntwo\n", "* A\ntwo\n", "* A\ntwo\n", "* A\n", "* A\n"),
        texts(timeline, versions));
    assertEquals(at(20), versions.get(4).instant());
    assertEquals(new Version.Origin.ThisMachine(), versions.get(4).origin());
    assertEquals(3, timeline(here, Optional.of(open(here)), NOTE).next(9).size(), "none is named");
  }

  @Test
  void aNamedCommitHasTheNoteUnderTheNameOfThen() throws Exception {
    Repositories.write(here, "old.org", "* A\nsome text that git knows again\n");
    commit(here, 0, "made");
    markAt(here, 10, "Under the old name");
    repositories.git(here, "mv", "old.org", NOTE);
    commit(here, 20, "renamed");
    markAt(here, 30, "Under the new name");
    repositories.git(here, "rm", "--quiet", NOTE);
    commit(here, 40, "deleted");
    markAt(here, 50, "Without the note");

    Timeline timeline = timeline(here, NOTE, HistoryPreferences.DEFAULTS, TimelineTest::isWritten);
    List<Version> versions = timeline.next(9);
    assertEquals(
        List.of("Under the new name", "commit", "Under the old name", "commit"), said(versions));
    assertEquals(
        List.of(NOTE, NOTE, "old.org", "old.org"),
        versions.stream().map(version -> ((VersionId.Commit) version.id()).path()).toList());
    assertEquals(4, texts(timeline, versions).size());
  }

  /** A name on the other side of a merge, where the note had another text. */
  @Test
  void aNamedCommitOfAnotherBranchHasItsOwnText() throws Exception {
    Repositories.write(here, NOTE, "* A\n\n* B\n");
    commit(here, 0, "made");
    repositories.git(here, "switch", "--quiet", "--create", "side");
    markAt(here, 10, "On the side");
    repositories.git(here, "switch", "--quiet", "main");
    Repositories.write(here, NOTE, "* A\nchanged\n\n* B\n");
    commit(here, 5, "changed");
    repositories.git(here, "merge", "--quiet", "--no-ff", "--no-edit", "side");

    Timeline timeline = timeline(here, NOTE, HistoryPreferences.DEFAULTS, "On the side"::equals);
    List<Version> versions = timeline.next(9);
    int side = said(versions).indexOf("On the side");
    assertTrue(side >= 0);
    assertEquals("* A\n\n* B\n", texts(timeline, versions).get(side));
    assertEquals(3, versions.size());
  }

  /** A backup is before the first commit that is older, and still not there twice. */
  @Test
  void aBackupKeepsItsPlaceAmongNamedCommits() throws Exception {
    Desk desk = new Desk(here);
    desk.create(NOTE, "* A\n");
    commit(here, -60, "made");
    markAt(here, -50, "Marked");
    desk.addLine("add-first", NOTE, "one");
    desk.addLine("add-second", NOTE, "two");
    commit(here, 60, "changed");

    Timeline timeline = timeline(here, NOTE, HistoryPreferences.DEFAULTS, TimelineTest::isWritten);
    assertEquals(List.of("commit", "other", "Marked", "commit"), said(timeline.next(9)));
  }

  /**
   * In a repository that is kept by hand every commit has a name. The bar of a note has those that
   * touched it and the marks of orgami; all the others are found when they are asked for.
   */
  @Test
  void theCommitsMadeByHandForOtherNotesAreNotInTheBar() throws Exception {
    int count = 300;
    StringBuilder stream = new StringBuilder();
    for (int i = 1; i <= count; i++) {
      boolean touches = i == 1 || i == 100 || i == 200;
      String message =
          "By me " + i + (i == 150 ? "\n\nWhy.\n\nSigned-off-by: Me\n" + Commit.MARK : "") + "\n";
      stream.append("commit refs/heads/main\nmark :").append(i);
      stream.append("\ncommitter Test <test@example.invalid> ").append(1_600_000_000L + i * 60L);
      stream.append(" +0000\ndata ").append(message.length()).append("\n").append(message);
      stream.append(i > 1 ? "from :" + (i - 1) + "\n" : "");
      stream.append("M 100644 inline ").append(touches ? NOTE : "other-" + i + ".org");
      stream.append("\ndata 4\n").append(1000 + i).append("\n");
    }
    Path notes = newRepository("by-hand", "sha1");
    fastImport(notes, input -> input.write(stream.toString().getBytes(StandardCharsets.UTF_8)));
    markAt(notes, 0, "Marked in orgami");

    long begin = System.nanoTime();
    Timeline timeline = timeline(notes, NOTE, HistoryPreferences.DEFAULTS, TimelineTest::isWritten);
    List<Version> versions = timeline.next(count);
    System.out.printf(
        "Timeline: %d versions among %d commits by hand after %d ms%n",
        versions.size(), count, (System.nanoTime() - begin) / 1_000_000);
    assertEquals(
        List.of("Marked in orgami", "By me 200", "By me 150", "By me 100", "By me 1"),
        said(versions));
    assertEquals(List.of("1200", "1200", "1100", "1100", "1001"), texts(timeline, versions));

    List<Version> all =
        timeline(
                notes,
                Optional.of(open(notes)),
                NOTE,
                HistoryPreferences.DEFAULTS,
                TimelineTest::isWritten,
                Timeline.Untouched.ALL_NAMED)
            .next(2 * count);
    assertEquals(count + 1, all.size());
    assertEquals(List.of("Marked in orgami", "By me 300", "By me 299"), said(all).subList(0, 3));
  }

  /** The time is for the report. */
  @Test
  void manyNamedCommitsComeInPages() throws Exception {
    int count = 3000;
    StringBuilder stream = new StringBuilder(commitOf(1, "* A\n"));
    for (int i = 2; i <= count; i++) {
      stream.append("commit refs/heads/main\nmark :").append(i);
      stream.append("\ncommitter Test <test@example.invalid> ").append(1_600_000_000L + i * 60L);
      stream.append(" +0000\ndata 6\nBy me\n\nfrom :").append(i - 1).append("\n");
      stream.append("M 100644 inline other.org\ndata 5\n").append(10_000 + i).append("\n");
    }
    Path notes = newRepository("many", "sha1");
    fastImport(notes, input -> input.write(stream.toString().getBytes(StandardCharsets.UTF_8)));

    Timeline timeline =
        timeline(
            notes,
            Optional.of(open(notes)),
            NOTE,
            HistoryPreferences.DEFAULTS,
            TimelineTest::isWritten,
            Timeline.Untouched.ALL_NAMED);
    long begin = System.nanoTime();
    assertEquals(50, timeline.next(50).size());
    long first = System.nanoTime();
    assertEquals(count - 50, timeline.next(count).size());
    System.out.printf(
        "Timeline: 50 of %d named commits after %d ms, all after %d ms%n",
        count, (first - begin) / 1_000_000, (System.nanoTime() - begin) / 1_000_000);
  }

  // Helpers

  private Path newRepository(String name, String format) throws IOException {
    Path path = repositories.directory.resolve(name);
    repositories.git(
        repositories.directory,
        "init",
        "--quiet",
        "--initial-branch=main",
        "--object-format=" + format,
        path.toString());
    repositories.git(path, "config", "user.name", "Test");
    repositories.git(path, "config", "user.email", "test@example.invalid");
    return path;
  }

  private static Instant at(int minutes) {
    return START.plus(Duration.ofMinutes(minutes));
  }

  /**
   * @param minutes from the start of the test, when the commit says that it was written
   */
  private void commit(Path where, int minutes, String subject) throws IOException {
    commitAt(where, at(minutes), subject);
  }

  private void commitAt(Path where, Instant written, String subject) throws IOException {
    repositories.git(where, "add", "--all");
    repositories.git(where, "commit", "--quiet", "--date=" + written, "--message=" + subject);
  }

  private Repository open(Path where) throws GitException {
    Repository repository =
        assertInstanceOf(
                Repository.Search.Found.class,
                Repository.find(
                    path ->
                        new GitProcess(
                            description -> {
                              asked.addAll(description.command());
                              return repositories.startAny(description);
                            },
                            path),
                    where))
            .repository();
    opened.add(repository);
    return repository;
  }

  private Timeline timeline(String name) throws GitException {
    return timeline(here, name, HistoryPreferences.DEFAULTS, _ -> false);
  }

  private Timeline timeline(
      Path root, String name, HistoryPreferences preferences, Predicate<String> isNamed)
      throws GitException {
    return timeline(root, Optional.of(open(root)), name, preferences, isNamed);
  }

  private Timeline timeline(Path root, Optional<Repository> repository, String name) {
    return timeline(root, repository, name, HistoryPreferences.DEFAULTS, _ -> false);
  }

  private Timeline timeline(
      Path root,
      Optional<Repository> repository,
      String name,
      HistoryPreferences preferences,
      Predicate<String> isNamed) {
    return timeline(root, repository, name, preferences, isNamed, Timeline.Untouched.MARKS);
  }

  private Timeline timeline(
      Path root,
      Optional<Repository> repository,
      String name,
      HistoryPreferences preferences,
      Predicate<String> isNamed,
      Timeline.Untouched untouched) {
    Timeline timeline =
        Timeline.of(
            root.resolve(name),
            repository,
            new BackupReader(workspace(root), Optional.of(application)),
            new Timeline.Settings(
                "Test"::equals,
                Optional.of(commit -> isNamed.test(commit.subject())),
                untouched,
                preferences,
                Instant::now));
    opened.add(timeline);
    return timeline;
  }

  private static List<String> texts(Timeline timeline, List<Version> versions) throws GitException {
    List<String> texts = new ArrayList<>();
    for (Version version : versions) {
      texts.add(
          assertInstanceOf(TextContent.Found.class, timeline.text(version.id())).source().text());
    }
    return texts;
  }

  private static List<String> kinds(List<Version> versions) {
    return versions.stream().map(version -> version.id().getClass().getSimpleName()).toList();
  }

  private List<Path> tree() throws IOException {
    try (var files = Files.walk(repositories.directory)) {
      return files.sorted().toList();
    }
  }

  private static Workspace workspace(Path root) {
    return Workspace.open(
        new WorkspaceSettings(
            List.of(root), List.of("**/*.org"), List.of("**/.*"), List.of(), 1 << 20),
        SyntaxResolver.DEFAULTS,
        Runnable::run);
  }

  /** The writes of the application, with their backups and their journal. */
  private final class Desk {
    private final Path root;
    private final WriteCoordinator coordinator;

    Desk(Path root) {
      this.root = root;
      Workspace workspace = workspace(root);
      coordinator =
          WriteCoordinator.open(
              workspace, application, new Retention(30, 200), WritePolicy.ALWAYS, Runnable::run);
      assertEquals(Optional.empty(), coordinator.started().join().obstacle());
      opened.add(() -> coordinator.shutDown().join());
    }

    void create(String name, String text) {
      assertInstanceOf(
          WriteResult.Written.class, coordinator.create("create", root.resolve(name), text).join());
    }

    /** Adds a line at the end of the first entry, which is the last one. */
    void addLine(String operation, String name, String line) {
      Operation add =
          base -> {
            Document document = base.text().document();
            int end = OwnSpans.of(document).entry(0).end();
            return new Operation.Outcome.Change(
                new EditPlan(
                    List.of(TextEdit.insert(end, line + "\n")),
                    List.of(Region.lines(0, new Span(end, end))),
                    StructuralDelta.of(
                        FinalNewline.KEPT,
                        new EntryChange.Modified(
                            0, DocumentOutline.of(document).entries().get(0)))));
          };
      WriteResult result =
          coordinator.submit(WriteRequest.wholeFile(operation, root.resolve(name), add)).join();
      assertInstanceOf(WriteResult.Written.class, result, result::toString);
    }
  }
}
