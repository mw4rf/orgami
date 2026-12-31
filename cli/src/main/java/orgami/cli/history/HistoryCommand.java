package orgami.cli.history;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.cli.CommandFiles;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ProcessStarter;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.Timeline;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.store.BackupReader;
import orgami.store.Fingerprint;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;

/**
 * {@code history <dir> <FILE>}: lists the versions of a file, newest first, with what changed in
 * each in counts.
 *
 * <p>It is meant for real files, which are confidential (DEC-017). It prints instants, hashes and
 * counts, and never a line of text, the subject or the author of a commit, or a path. It only
 * reads.
 */
public final class HistoryCommand {
  public static final String USAGE =
      "usage: history <dir> <FILE> [--limit N] [--data DIR] [--preferences <file.toml>]";

  private static final int DONE = 0;

  /** Git or the backups could not be read to the end. */
  private static final int FAILED = 1;

  private static final int WRONG_ARGUMENTS = 2;

  private static final String LIMIT = "--limit";
  private static final String DATA = "--data";
  private static final String PREFERENCES = "--preferences";
  private static final int STANDARD_LIMIT = 100;
  private static final int MAX_LIMIT = 1_000_000;

  /** Enough digits to know a commit or a content again. */
  private static final int DIGITS = 12;

  /**
   * What the command takes from the machine.
   *
   * @param directory where relative paths start
   * @param git starts git
   */
  public record Surroundings(Path directory, ProcessStarter git, InstantSource clock) {}

  /**
   * @param file its real path, below {@code root}
   * @param data the application directory, if the backups are to be listed
   */
  private record Asked(
      Path root, Path file, int limit, Optional<Path> data, Preferences preferences) {}

  private final Surroundings surroundings;
  private final PrintStream out;

  private HistoryCommand(Surroundings surroundings, PrintStream out) {
    this.surroundings = surroundings;
    this.out = out;
  }

  /** Returns the exit status: 1 when something could not be read, 2 for wrong arguments. */
  public static int run(
      List<String> arguments, Surroundings surroundings, PrintStream out, PrintStream err) {
    Asked asked;
    try {
      asked = read(arguments, surroundings.directory());
    } catch (IllegalArgumentException e) {
      err.println("history: " + e.getMessage());
      err.println(USAGE);
      return WRONG_ARGUMENTS;
    }
    try {
      return new HistoryCommand(surroundings, out).list(asked) ? DONE : FAILED;
    } catch (GitException e) {
      err.println("history: git gave no answer: " + e.kind());
    } catch (RuntimeException e) {
      // Its message may hold content.
      err.println("history: exception " + e.getClass().getName());
    }
    return FAILED;
  }

  private static Asked read(List<String> arguments, Path base) {
    if (arguments.size() < 2) {
      throw new IllegalArgumentException("a directory and a file are expected");
    }
    Map<String, String> options = options(arguments.subList(2, arguments.size()));
    Path root = CommandFiles.directory(base, arguments.getFirst());
    Preferences preferences =
        Optional.ofNullable(options.get(PREFERENCES))
            .map(file -> CommandFiles.preferences(base, file))
            .orElse(Preferences.DEFAULTS);
    int limit =
        Optional.ofNullable(options.get(LIMIT)).map(HistoryCommand::limit).orElse(STANDARD_LIMIT);
    Optional<Path> data =
        Optional.ofNullable(options.get(DATA)).map(name -> CommandFiles.directory(base, name));
    Path file;
    try {
      file = root.resolve(arguments.get(1)).normalize();
    } catch (InvalidPathException e) {
      throw new IllegalArgumentException("not a path of a file");
    }
    file = reader(root, preferences, data).realPath(file);
    if (!file.startsWith(root) || Files.isDirectory(file)) {
      throw new IllegalArgumentException("not a file of the directory");
    }
    return new Asked(root, file, limit, data, preferences);
  }

  private static Map<String, String> options(List<String> arguments) {
    Map<String, String> options = new HashMap<>();
    for (int i = 0; i < arguments.size(); i += 2) {
      String name = arguments.get(i);
      if (!List.of(LIMIT, DATA, PREFERENCES).contains(name)) {
        throw new IllegalArgumentException("an unknown option, or one argument too many");
      }
      if (i + 1 == arguments.size()) {
        throw new IllegalArgumentException("a value is expected after " + name);
      }
      if (options.put(name, arguments.get(i + 1)) != null) {
        throw new IllegalArgumentException(name + " is there twice");
      }
    }
    return options;
  }

  private static int limit(String argument) {
    if (argument.matches("[0-9]{1,7}")) {
      int limit = Integer.parseInt(argument);
      if (limit >= 1 && limit <= MAX_LIMIT) {
        return limit;
      }
    }
    throw new IllegalArgumentException("a number from 1 is expected after " + LIMIT);
  }

  private static BackupReader reader(Path root, Preferences preferences, Optional<Path> data) {
    WorkspacePreferences wanted = preferences.workspace();
    WorkspaceSettings settings =
        new WorkspaceSettings(
            List.of(root),
            wanted.include(),
            wanted.exclude(),
            wanted.archives(),
            wanted.maxFileSizeKb() * 1024L);
    SettingsReader syntax = new SettingsReader(preferences);
    return new BackupReader(Workspace.open(settings, syntax::syntax, Runnable::run), data);
  }

  /** Returns whether everything could be read. */
  private boolean list(Asked asked) throws GitException {
    Path directory = asked.file().getParent();
    while (!Files.isDirectory(directory)) {
      directory = directory.getParent();
    }
    return switch (Repository.find(where -> new GitProcess(surroundings.git(), where), directory)) {
      case Repository.Search.Found(Repository repository) -> {
        try (repository) {
          out.println("repository: found");
          yield list(asked, Optional.of(repository));
        }
      }
      case Repository.Search.None(Repository.Reason reason) -> {
        out.println("repository: none, " + reason);
        yield list(asked, Optional.empty());
      }
    };
  }

  private boolean list(Asked asked, Optional<Repository> repository) throws GitException {
    HistoryPreferences history = asked.preferences().history();
    Timeline.Settings settings = new Timeline.Settings(_ -> true, history, surroundings.clock());
    BackupReader reader = reader(asked.root(), asked.preferences(), asked.data());
    try (Timeline timeline = Timeline.of(asked.file(), repository, reader, settings)) {
      // One more, which the last one is compared with.
      List<Version> versions = timeline.next(asked.limit() + 1);
      out.println("backups: " + backups(asked.data(), history, timeline));
      SettingsReader syntax = new SettingsReader(asked.preferences());
      int shown = Math.min(asked.limit(), versions.size());
      Optional<SourceText> text =
          versions.isEmpty() ? Optional.empty() : text(timeline, versions.getFirst());
      for (int i = 0; i < shown; i++) {
        String changes = "the first one";
        Optional<SourceText> before = Optional.empty();
        if (i + 1 < versions.size()) {
          before = text(timeline, versions.get(i + 1));
          changes =
              text.isPresent() && before.isPresent()
                  ? counts(
                      NoteChanges.between(
                              syntax.read(asked.file(), before.get()),
                              syntax.read(asked.file(), text.get()))
                          .summary())
                  : "not compared: not a text";
        }
        out.println(line(versions.get(i), timeline.content(versions.get(i))) + "  " + changes);
        text = before;
      }
      out.println("versions: " + shown + (shown < versions.size() ? ", and older ones" : ""));
      return !timeline.backupsUnreadable();
    }
  }

  private static String backups(
      Optional<Path> data, HistoryPreferences history, Timeline timeline) {
    if (!history.backups()) {
      return "left out by the preferences";
    }
    if (data.isEmpty()) {
      return "not looked for without " + DATA;
    }
    return timeline.backupsUnreadable() ? "CANNOT BE READ" : "looked for";
  }

  private static Optional<SourceText> text(Timeline timeline, Version version) throws GitException {
    return timeline.text(version.id()) instanceof TextContent.Found(SourceText source)
        ? Optional.of(source)
        : Optional.empty();
  }

  private static String line(Version version, Optional<Fingerprint> content) {
    String kind;
    String commit = "-".repeat(DIGITS);
    switch (version.id()) {
      case VersionId.Now _ -> kind = "now   ";
      case VersionId.Backup _ -> kind = "backup";
      case VersionId.Commit(String id, var _) -> {
        kind = "commit";
        commit = id.substring(0, DIGITS);
      }
    }
    String hash =
        content
            .map(Fingerprint::sha256)
            .map(digits -> digits.substring(0, DIGITS))
            .orElse("-".repeat(DIGITS));
    return kind
        + "  "
        + version.instant().truncatedTo(ChronoUnit.SECONDS)
        + "  "
        + commit
        + "  sha256 "
        + hash;
  }

  private static String counts(NoteChanges.Summary summary) {
    return "done "
        + summary.tasksDone()
        + ", added "
        + summary.entriesAdded()
        + ", removed "
        + summary.entriesRemoved()
        + ", moved "
        + summary.entriesMoved()
        + ", dates "
        + summary.datesChanged()
        + ", passages "
        + summary.passagesChanged();
  }
}
