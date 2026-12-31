package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.Repository;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.Repositories;
import orgami.store.SyntaxResolver;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WorkspaceSnapshot;

/**
 * A folder of notes with a known past: twelve commits made on two clones, each at a time that does
 * not depend on when the test runs (UTC).
 *
 * <pre>
 *  1  2 March 08:00  there  all the files are made
 *  2  2 March 10:00  there  agenda.org: "Water the plants" is done
 *  3  3 March 08:00  here   garden.org: a paragraph with "wheelbarrow"
 *  4  3 March 09:00  here   plan.org is renamed to project.org, and a line added
 *  5  3 March 10:00  there  lost.org is made
 *  6  3 March 11:00  there  again.org is deleted
 *     4 March               nothing
 *  7  5 March 08:00  here   again.org is made again, with another text
 *  8  5 March 09:00  there  lost.org is deleted
 *  9  5 March 10:00  there  garden.org: the paragraph is taken out
 * 10  5 March 11:00  here   merge of 7 and 9
 * 11  6 March 08:00  here   agenda.org: "Call the plumber" is done, "Buy seeds" is added
 * 12  6 March 09:00  here   old.org_archive has one more entry; readme.txt, which is no note, too
 * </pre>
 *
 * <p>In the end {@code here} and the remote are at 12, and {@code there} is still at 9. All notes
 * but the agenda and the archive are in {@code notes/}.
 */
final class VersionsStory {
  static final LocalDate FIRST_DAY = LocalDate.of(2026, 3, 2);

  static final String WORD = "wheelbarrow";

  static final String PASSAGE = "The wheelbarrow is in the shed.";

  static final String GARDEN = "#+TITLE: Garden\n\nTwo beds and a hedge.\n";

  static final String GARDEN_WITH_PASSAGE = GARDEN + "\n" + PASSAGE + "\n";

  static final String LOST = "#+TITLE: Lost\n\nA note that will not stay.\n";

  static final String AGENDA =
      """
      * TODO Water the plants
      * TODO Call the plumber
      """;

  private static final String PLAN = "#+TITLE: Plan\n\nFirst the fence.\nThen the gate.\n";

  private final Repositories repositories;
  final Path remote;
  final Path here;
  final Path there;
  private final List<String> commits = new ArrayList<>();
  private final List<Repository> opened = new ArrayList<>();

  /**
   * @param temporary an empty directory
   */
  VersionsStory(Path temporary) throws IOException {
    repositories = new Repositories(temporary);
    // Those of Repositories begin with a commit of today.
    remote = repositories.directory.resolve("story.git");
    here = repositories.directory.resolve("story-here");
    there = repositories.directory.resolve("story-there");
    git(
        repositories.directory,
        "init",
        "--quiet",
        "--bare",
        "--initial-branch=main",
        remote.toString());
    cloneTo(there);
    write(there, "agenda.org", AGENDA);
    write(there, "old.org_archive", "* DONE Paint the door\n");
    write(there, "readme.txt", "one\n");
    write(there, "notes/garden.org", GARDEN);
    write(there, "notes/plan.org", PLAN);
    write(there, "notes/again.org", "#+TITLE: Again\n\nThe first time.\n");
    tell(there, at(0, 8), "the files");
    write(there, "agenda.org", AGENDA.replace("TODO Water", "DONE Water"));
    tell(there, at(0, 10), "watered");
    git(there, "push", "--quiet", "-u", "origin", "main");
    cloneTo(here);

    write(here, "notes/garden.org", GARDEN_WITH_PASSAGE);
    tell(here, at(1, 8), "the shed");
    Files.delete(here.resolve("notes/plan.org"));
    write(here, "notes/project.org", PLAN + "Then the path.\n");
    tell(here, at(1, 9), "a better name");
    git(here, "push", "--quiet");

    git(there, "pull", "--quiet", "--ff-only");
    write(there, "notes/lost.org", LOST);
    tell(there, at(1, 10), "one more");
    Files.delete(there.resolve("notes/again.org"));
    tell(there, at(1, 11), "one less");
    git(there, "push", "--quiet");
    git(here, "pull", "--quiet", "--ff-only");

    write(here, "notes/again.org", "* Something else altogether\nWith its own words.\n");
    tell(here, at(3, 8), "again");
    Files.delete(there.resolve("notes/lost.org"));
    tell(there, at(3, 9), "not needed");
    write(there, "notes/garden.org", GARDEN);
    tell(there, at(3, 10), "sold");
    git(there, "push", "--quiet");
    git(here, "fetch", "--quiet");
    dated(here, at(3, 11), "merge", "--quiet", "--no-edit", "origin/main");
    commits.add(git(here, "rev-parse", "HEAD"));

    write(
        here,
        "agenda.org",
        AGENDA.replace("TODO Water", "DONE Water").replace("TODO Call", "DONE Call")
            + "* TODO Buy seeds\n");
    tell(here, at(4, 8), "called");
    write(here, "old.org_archive", "* DONE Paint the door\n* DONE Mend the roof\n");
    write(here, "readme.txt", "two\n");
    tell(here, at(4, 9), "put away");
    git(here, "push", "--quiet");
  }

  private void cloneTo(Path clone) throws IOException {
    git(repositories.directory, "clone", "--quiet", remote.toString(), clone.toString());
    git(clone, "config", "user.name", clone.equals(here) ? "Here" : "There");
    git(clone, "config", "user.email", "test@example.invalid");
    git(clone, "config", "commit.gpgSign", "false");
  }

  private void tell(Path clone, Instant instant, String subject) throws IOException {
    commits.add(commit(clone, instant, subject));
  }

  /**
   * @param day 0 for {@link #FIRST_DAY}
   */
  static Instant at(int day, int hour) {
    return Instant.parse(FIRST_DAY.plusDays(day) + "T00:00:00Z").plusSeconds(hour * 3600L);
  }

  /** The identifier of a commit, by its number in the story, from 1. */
  String id(int number) {
    return commits.get(number - 1);
  }

  /** Commits all that changed in a clone, and gives the identifier. */
  String commit(Path clone, Instant instant, String subject) throws IOException {
    git(clone, "add", "--all");
    dated(clone, instant, "commit", "--quiet", "-m", subject);
    return git(clone, "rev-parse", "HEAD");
  }

  /** Runs a git that makes a commit, as if it was that time. */
  void dated(Path clone, Instant instant, String... arguments) throws IOException {
    List<String> command = new ArrayList<>(List.of("git"));
    command.addAll(List.of(arguments));
    ProcessBuilder builder =
        new ProcessBuilder(command).directory(clone.toFile()).redirectErrorStream(true);
    String date = "@" + instant.getEpochSecond() + " +0000";
    builder.environment().put("GIT_AUTHOR_DATE", date);
    builder.environment().put("GIT_COMMITTER_DATE", date);
    Process process = repositories.startAny(builder);
    process.getOutputStream().close();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    try {
      assertEquals(0, process.waitFor(), output);
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  String git(Path where, String... arguments) throws IOException {
    return repositories.git(where, arguments);
  }

  static void write(Path clone, String file, String text) throws IOException {
    Repositories.write(clone, file, text);
  }

  /** Reads a clone; {@link #close} closes it. */
  Repository open(Path clone) throws GitException {
    Repository repository =
        assertInstanceOf(
                Repository.Search.Found.class,
                Repository.find(where -> new GitProcess(repositories::startAny, where), clone))
            .repository();
    opened.add(repository);
    return repository;
  }

  void close() {
    opened.forEach(Repository::close);
  }

  /** The workspace that a clone is: its Org files and its archives. */
  static WorkspaceSettings workspace(Path clone) {
    return new WorkspaceSettings(
        List.of(clone),
        List.of("**/*.org"),
        List.of("**/.*", "private/**"),
        List.of("**/*.org_archive"),
        1 << 20);
  }

  /** The files of a clone as they are now. */
  static WorkspaceSnapshot files(Path clone) {
    return Workspace.open(workspace(clone), SyntaxResolver.DEFAULTS, Runnable::run)
        .refresh()
        .join();
  }

  static SettingsReader settings() {
    return new SettingsReader(Preferences.DEFAULTS);
  }
}
