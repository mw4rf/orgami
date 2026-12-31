package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.git.Commit;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.Timeline;
import orgami.engine.history.Version;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.preferences.HistoryPreferences;
import orgami.store.BackupReader;
import orgami.store.JournaledWrite;
import orgami.store.SyntaxResolver;
import orgami.store.Workspace;

/** The names of versions: which words can be one, and which commits have one. */
class VersionNamesTest {
  private static final String DEFAULT = GitPreferences.DEFAULTS.commitMessage();
  private static final Path FILE = Path.of("/org/a.org");

  private static Commit commit(String subject, String... parents) {
    return new Commit("0".repeat(40), List.of(parents), Instant.EPOCH, "Test", subject, false);
  }

  private static boolean isNamed(String text, String subject) {
    return new VersionNames(text).isNamed(commit(subject, "1".repeat(40)));
  }

  // The text of the preferences

  /** What a text becomes is not named, and what only begins or ends like it is. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{yyyy}    | 2026     | 26",
        "{MM}      | 03       | 3",
        "{dd}      | 31       | 311",
        "{HH}      | 09       | 9 h",
        "{mm}      | 59       | 5",
        "{count}   | 12       | twelve",
        "{host}    | herons.local | two words",
        "{summary} | 3 states, 1 capture, 2 notes edited | 3 states, 1 captures of birds",
        "{summary} | update   | update of the plan",
        "{summary} | 1 archived, 2 changed elsewhere | 2 changed",
        "{summary} | 1 tag change, 2 property changes, 1 restored | tag change",
        "orgami {yyyy}-{MM}-{dd} {HH}:{mm} | orgami 2026-10-24 09:05 | orgami 2026-10-24",
        "{host}: {summary} ({count}) | herons: 1 state (4) | herons: a state (4)",
        "a.c {count} | a.c 3   | abc 3",
        "{{count}} {count} | {count} 3 | 3 3",
        "saved     | saved    | saved again",
      })
  void aSubjectThatTheTextCouldHaveBecomeIsNotNamed(String text, String made, String other) {
    assertFalse(isNamed(text, made), made);
    assertTrue(isNamed(text, other), other);
    assertTrue(isNamed(text, "before " + made + " x"));
    assertEquals(Optional.of(VersionName.Refusal.LOOKS_MADE), new VersionNames(text).refusal(made));
    assertEquals(Optional.empty(), new VersionNames(text).refusal(other));
  }

  /** Each word with what {@link CommitMessage} itself makes of it. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{yyyy}",
        "{MM}",
        "{dd}",
        "{HH}",
        "{mm}",
        "{count}",
        "{host}",
        "{summary}",
        "sync of {host}, {yyyy}{MM}{dd}T{HH}{mm}: {summary} [{count}] {{x}}"
      })
  void theMessagesThatAreMadeAreNotNamed(String text) {
    JournaledWrite write =
        new JournaledWrite("set-state", FILE, Optional.empty(), Instant.EPOCH, Optional.empty());
    CommitMessage message =
        new CommitMessage(
            text,
            () -> LocalDateTime.of(2026, 1, 2, 3, 4),
            () -> "herons-2.local",
            () -> Optional.of(List.of(write)));
    assertFalse(isNamed(text, message.of(List.of(FILE, Path.of("/org/b.org")))));
  }

  @Test
  void theTextIsTheOneInForce() {
    assertFalse(isNamed(DEFAULT, "update"));
    assertTrue(isNamed("notes {yyyy}", "update"), "that of an older text counts as named");
    assertTrue(isNamed(DEFAULT, "notes 2026"));
    assertFalse(isNamed("notes {yyyy}", "notes 2026"));
  }

  @Test
  void onlyTheFirstParagraphOfTheTextIsTheSubject(@TempDir Path temporary) throws Exception {
    Repositories repositories = new Repositories(temporary);
    String text = "\nnotes of {host}  \non {yyyy}\n \n{summary}\n";
    CommitMessage message =
        new CommitMessage(text, () -> LocalDateTime.of(2026, 1, 2, 3, 4), () -> "herons");
    Repositories.write(repositories.here, "agenda.org", "* Changed\n");
    new GitSync(repositories::start, GitSync.Limits.DEFAULT)
        .commit(request(repositories.here, message));
    String subject = repositories.git(repositories.here, "log", "-1", "--format=%s");
    assertEquals("notes of herons on 2026", subject);
    assertFalse(isNamed(text, subject));
  }

  @Test
  void aMergeThatOrgamiOrGitMadeIsNotNamed() {
    VersionNames names = new VersionNames(DEFAULT);
    for (String subject :
        List.of(
            "Merge origin/main",
            "Merge remote-tracking branch 'origin/main'",
            "Merge branch 'main' of /remote")) {
      assertFalse(names.isNamed(commit(subject, "1", "2")), subject);
      assertTrue(names.isNamed(commit(subject, "1")), "no merge: " + subject);
    }
    assertTrue(names.isNamed(commit("Merge the plans of the two houses", "1", "2")));
    assertFalse(names.isNamed(commit("", "1")));
  }

  /** The trailer says who made the commit, not that somebody wrote its subject. */
  @Test
  void aSubjectOfTheTextIsNotNamedInAMarkEither() {
    VersionNames names = new VersionNames(DEFAULT);
    for (String subject : List.of("update", "3 states, 1 capture", "Before the move")) {
      Commit mark = new Commit("0".repeat(40), List.of("1"), Instant.EPOCH, "Test", subject, true);
      assertEquals(subject.equals("Before the move"), names.isNamed(mark), subject);
    }
  }

  @Test
  void aTextThatThePreferencesRefuseIsRefused() {
    assertThrows(IllegalArgumentException.class, () -> new VersionNames("{title}"));
    assertThrows(IllegalArgumentException.class, () -> new VersionNames("a\0b"));
  }

  // The words

  @Test
  void nothingToBeSeenIsNoName() {
    for (String typed : List.of("", "  ", "\t\n", "\u00a0", "\u2003\u200b", "\u2028")) {
      assertEquals(Optional.of(VersionName.Refusal.EMPTY), VersionName.refusal(typed));
      assertThrows(IllegalArgumentException.class, () -> new VersionName(typed));
    }
  }

  @Test
  void aNameIsOneLineOfSeventyTwoCharacters() {
    String longest = "\ud83e\udebf" + "é".repeat(71);
    assertEquals(Optional.empty(), VersionName.refusal("  " + longest + "\u00a0\n"));
    assertEquals(longest, VersionName.trimmed("  " + longest + "\u00a0\n"));
    assertEquals(Optional.of(VersionName.Refusal.TOO_LONG), VersionName.refusal(longest + "x"));
    assertEquals("one  two", VersionName.trimmed("one\r\ntwo"));
    assertThrows(IllegalArgumentException.class, () -> new VersionName("one\ntwo"));
    assertThrows(IllegalArgumentException.class, () -> new VersionName(" one"));
    assertFalse(new VersionName("heron").toString().contains("heron"));
  }

  // From the words to the versions

  @ParameterizedTest
  @ValueSource(
      strings = {"--amend", "-m", "--file=/etc/hosts", "# before the move", "$(id) `id` \"é\""})
  void wordsThatLookLikeAnOptionAreWords(String words, @TempDir Path temporary) throws Exception {
    Repositories repositories = new Repositories(temporary);
    Path here = repositories.here;
    String before = repositories.git(here, "rev-parse", "HEAD");
    mark(repositories, here, words);
    assertEquals(words + "\n\n" + Commit.MARK, repositories.git(here, "log", "-1", "--format=%B"));
    // They are the value of the first -m and in nothing else that git is given.
    List<String> command =
        repositories.commands.stream().filter(one -> one.contains("commit")).findFirst().get();
    int at = command.indexOf("-m");
    assertEquals(List.of("-m", words, "-m", Commit.MARK), command.subList(at, at + 4));
    assertEquals(
        List.of(at + 1),
        IntStream.range(0, command.size())
            .filter(i -> i != at && i != at + 2 && command.get(i).contains(words))
            .boxed()
            .toList());
    assertEquals(before, repositories.git(here, "rev-parse", "HEAD^"));
    assertTrue(isNamed(DEFAULT, words));
  }

  /** Marked here with a change that waits and there with none, then exchanged. */
  @Test
  void aMarkedVersionIsListedWithItsWordsOnBothClones(@TempDir Path temporary) throws Exception {
    Repositories repositories = new Repositories(temporary);
    Path here = repositories.here;
    Path there = repositories.there;
    Repositories.write(here, "agenda.org", "* First\nBefore the move.\n");
    mark(repositories, here, "Before the move");
    exchange(repositories, here);
    exchange(repositories, there);
    mark(repositories, there, "--amend");
    // By hand, of another file: a version with a name, but none of this note.
    Repositories.write(there, "other.org", "* Other\n");
    repositories.git(there, "add", "other.org");
    repositories.git(there, "commit", "--quiet", "-m", "Written in a terminal");
    exchange(repositories, there);
    exchange(repositories, here);

    for (Path clone : List.of(here, there)) {
      assertEquals(
          List.of("Written in a terminal", "--amend", "Before the move", "start"),
          named(repositories, clone));
      assertEquals(
          List.of("--amend", "Before the move", "start"),
          versions(repositories, clone).stream().flatMap(it -> it.name().stream()).toList());
    }
  }

  private static SyncRequest request(Path where, CommitMessage message) {
    return new SyncRequest(where, true, true, message, Repositories.workspace(where), false);
  }

  private static SyncRequest request(Path where) {
    return request(where, new CommitMessage(DEFAULT, LocalDateTime::now, () -> "herons"));
  }

  private static void mark(Repositories repositories, Path where, String words) {
    SyncResult result =
        new GitSync(repositories::start, GitSync.Limits.DEFAULT)
            .mark(request(where), new VersionName(words).words());
    assertEquals(Optional.empty(), result.failure());
  }

  private static void exchange(Repositories repositories, Path where) {
    SyncResult result =
        new GitSync(repositories::start, GitSync.Limits.DEFAULT)
            .run(request(where), SyncListener.NONE);
    assertEquals(Optional.empty(), result.failure());
  }

  private static Repository open(Repositories repositories, Path where) throws GitException {
    return ((Repository.Search.Found)
            Repository.find(path -> new GitProcess(repositories::startAny, path), where))
        .repository();
  }

  private static List<String> named(Repositories repositories, Path where) throws GitException {
    VersionNames names = new VersionNames(DEFAULT);
    try (Repository repository = open(repositories, where);
        var commits = repository.commits(names::isNamed)) {
      return commits.next(50).stream().map(Commit::subject).toList();
    }
  }

  private static List<Version> versions(Repositories repositories, Path where) throws GitException {
    VersionNames names = new VersionNames(DEFAULT);
    BackupReader none =
        new BackupReader(
            Workspace.open(Repositories.workspace(where), SyntaxResolver.DEFAULTS, Runnable::run),
            Optional.empty());
    Timeline.Settings settings =
        new Timeline.Settings(
            _ -> true,
            Optional.of(names::isNamed),
            Timeline.Untouched.MARKS,
            HistoryPreferences.DEFAULTS,
            Instant::now);
    try (Repository repository = open(repositories, where);
        Timeline timeline =
            Timeline.of(where.resolve("agenda.org"), Optional.of(repository), none, settings)) {
      List<Version> versions = timeline.next(50);
      for (Version version : versions) {
        assertTrue(timeline.text(version.id()) instanceof TextContent.Found);
      }
      return versions;
    }
  }
}
