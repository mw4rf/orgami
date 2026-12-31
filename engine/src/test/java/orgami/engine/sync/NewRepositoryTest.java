package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitProcess;
import orgami.engine.sync.NewRepository.Outcome;

/** Makes repositories with the real git, in folders of the test. */
class NewRepositoryTest {
  @TempDir private Path directory;
  private Repositories repositories;
  private Path folder;
  private final List<List<String>> commands = new CopyOnWriteArrayList<>();

  @BeforeEach
  void prepare() throws IOException {
    repositories = new Repositories(directory);
    folder = Files.createDirectory(repositories.directory.resolve("folder"));
    Files.writeString(
        repositories.directory.resolve("empty-config"),
        "[user]\n\tname = Test\n\temail = test@example.invalid\n");
    Repositories.write(folder, "agenda.org", "* One\n");
    Repositories.write(folder, "notes/a [b].org", "* Two\n");
    Repositories.write(folder, "old.org_archive", "* Three\n");
  }

  private SyncRequest request(Path where, Path root, boolean dryRun) {
    return new SyncRequest(
        where,
        true,
        true,
        new CommitMessage("first {count}", LocalDateTime::now, () -> "host"),
        Repositories.workspace(root),
        dryRun);
  }

  private Outcome make(SyncRequest request, SyncListener listener) {
    return new NewRepository(place ->
        new GitProcess(
            builder -> {
              commands.add(List.copyOf(builder.command()));
              return repositories.startAny(builder);
            },
            place))
        .make(request, listener);
  }

  private Outcome make(Path where) {
    return make(request(where, where, false), SyncListener.NONE);
  }

  private List<String> git(String... arguments) throws IOException {
    return repositories.git(folder, arguments).lines().toList();
  }

  @Test
  void oneCommitHasTheFilesOfTheWorkspaceAndNothingElse() throws IOException {
    Repositories.write(folder, "readme.txt", "not loaded\n");
    Repositories.write(folder, "private/secret.org", "* Excluded\n");
    // Another repository in this one.
    repositories.git(folder, "init", "--quiet", "inner.org");
    Repositories.write(folder, "inner.org/a.txt", "x\n");

    assertEquals(new Outcome.Made(3), make(folder));

    assertEquals(List.of("first 3"), git("log", "--format=%s"));
    assertEquals(
        List.of("agenda.org", "notes/a [b].org", "old.org_archive"),
        git("ls-tree", "-r", "--name-only", "HEAD"));
    assertEquals(
        List.of("?? inner.org/", "?? private/secret.org", "?? readme.txt"),
        git("status", "--porcelain", "--untracked-files=all"));
    assertEquals(List.of(), git("remote"));
    assertTrue(
        commands.stream()
            .flatMap(List::stream)
            .noneMatch(word -> List.of("-A", "--all", "-a", ".").contains(word)));
  }

  @Test
  void aFolderWithoutAFileOfTheWorkspaceHasNoCommit() throws IOException {
    Path empty = Files.createDirectory(repositories.directory.resolve("nothing"));

    assertEquals(new Outcome.Made(0), make(empty));

    assertTrue(Files.isDirectory(empty.resolve(".git")));
  }

  @Test
  void nothingIsMadeInARepository() throws IOException {
    Path part = Files.createDirectory(repositories.here.resolve("part"));
    for (Path where :
        List.of(repositories.here, part, repositories.here.resolve(".git"), repositories.remote)) {
      assertEquals(new Outcome.InRepository(), make(where), where.toString());
    }
    assertFalse(Files.exists(part.resolve(".git")));
    assertTrue(commands.stream().noneMatch(command -> command.contains("init")));
  }

  @Test
  void aDryRunAndAFolderOutsideTheWorkspaceStartNothing() {
    assertEquals(new Outcome.DryRun(), make(request(folder, folder, true), SyncListener.NONE));
    assertEquals(
        new Outcome.Failed(false, SyncFailure.OUTSIDE_WORKSPACE),
        make(request(folder, repositories.there, false), SyncListener.NONE));
    assertEquals(new Outcome.Failed(false, SyncFailure.NO_DIRECTORY), make(folder.resolve("none")));
    assertEquals(List.of(), commands);
    assertFalse(Files.exists(folder.resolve(".git")));
  }

  @Test
  void withoutAnIdentityTheRepositoryStaysAndNoSettingIsMade() throws IOException {
    // Otherwise git may make one up from the name of the machine.
    Files.writeString(
        repositories.directory.resolve("empty-config"), "[user]\n\tuseConfigOnly = true\n");

    assertEquals(new Outcome.Failed(true, SyncFailure.IDENTITY_MISSING), make(folder));

    assertTrue(Files.isDirectory(folder.resolve(".git")));
    assertFalse(Files.readString(folder.resolve(".git/config")).contains("[user]"));
    assertTrue(commands.stream().noneMatch(command -> command.contains("config")));
  }

  @Test
  void theWritesAreHeldWhileGitRuns() {
    List<String> events = new ArrayList<>();
    make(
        request(folder, folder, false),
        new SyncListener() {
          @Override
          public void began(Path repository) {
            events.add("began " + commands.size());
          }

          @Override
          public void ended(Path repository) {
            events.add("ended " + commands.size());
          }
        });

    assertEquals(List.of("began 0", "ended " + commands.size()), events);
    assertTrue(commands.size() > 3);
  }
}
