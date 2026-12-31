package orgami.cli.apply;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.cli.CommandFiles;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.SafetyPreferences;
import orgami.engine.write.OperationRequests;
import orgami.store.DryRun;
import orgami.store.EmacsPolicy;
import orgami.store.FileCommand;
import orgami.store.PairResult;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.Retention;
import orgami.store.WhenLocked;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * The command {@code apply}: plans an operation on an entry of a directory as the application does
 * and says what it would change, or with {@code --write} makes the change, through the coordinator
 * of the application with its gate, its journal and its backups.
 *
 * <p>Without {@code --write} it only reads, and creates nothing anywhere.
 */
public final class ApplyCommand {
  /** Planned or written, or nothing to change. */
  static final int DONE = 0;

  /** Refused, or an answer is missing. */
  static final int REFUSED = 1;

  static final int WRONG_ARGUMENTS = 2;

  public static final String USAGE =
      """
      usage: apply <dir> <operation> <reference> [arguments] [options]
        A dry run: says what the operation would change, and writes nothing.
        reference: FILE:LINE    the entry whose headline is this line, from 1
                   id:ID        the entry or the file with this identifier
                   FILE         the file; paths start at <dir>
        --preferences FILE      TOML file of preferences (default: the defaults of Org)
        --now YYYY-MM-DDTHH:MM  the time to record (default: the clock)
        --write --data DIR      write, with the journal and the backups in DIR, outside <dir>
        --despite-lock          even if the preferences refuse a file that Emacs holds
        --diff                  also print the difference. THIS IS TEXT OF YOUR FILES, for your
                                own terminal: never paste it into a report
        apply --help            the arguments of each operation
      exit status: 0 planned, written or nothing to change; 1 refused or an answer is missing;
        2 wrong arguments\
      """;

  /**
   * What the command takes from the machine.
   *
   * @param directory where relative paths start
   * @param home what {@code ~} stands for in the location of an archive
   * @param clock gives the time to record, in the time zone of the user
   */
  public record Surroundings(Path directory, Path home, Clock clock) {}

  private final Arguments arguments;
  private final Surroundings surroundings;
  private final PrintStream out;

  private ApplyCommand(Arguments arguments, Surroundings surroundings, PrintStream out) {
    this.arguments = arguments;
    this.surroundings = surroundings;
    this.out = out;
  }

  /** Returns the exit status. */
  public static int run(
      List<String> words, Surroundings surroundings, PrintStream out, PrintStream err) {
    if (words.equals(List.of("--help"))) {
      help(out);
      return DONE;
    }
    try {
      return new ApplyCommand(new Arguments(words, surroundings.directory()), surroundings, out)
          .run();
    } catch (Stopped e) {
      err.println("orgami: " + e.getMessage());
      if (e.status() == WRONG_ARGUMENTS) {
        err.println("usage: apply <dir> <operation> <reference> [arguments]; see apply --help");
      }
      return e.status();
    } catch (RuntimeException e) {
      // Its message may hold content.
      err.println("orgami: exception " + e.getClass().getName());
      return REFUSED;
    }
  }

  private static void help(PrintStream out) {
    out.println(USAGE);
    out.println("operations:");
    for (OperationTable.Command command : OperationTable.COMMANDS) {
      out.println("  " + String.join(" | ", command.names()));
      out.println("      " + command.usage());
    }
    for (FileChange.Kind kind : FileChange.Kind.values()) {
      out.println("  " + kind.word());
      out.println("      " + kind.usage());
    }
    for (VersionChange.Kind kind : VersionChange.Kind.values()) {
      out.println("  " + kind.word());
      out.println("      " + kind.usage());
    }
    out.println("  " + EarlierTasks.WORD);
    out.println("      " + EarlierTasks.USAGE);
  }

  private int run() {
    Path root;
    Preferences preferences;
    String directory = arguments.word("a directory");
    String name = arguments.word("an operation");
    try {
      root = CommandFiles.directory(arguments.base(), directory);
      preferences =
          arguments
              .option("--preferences")
              .map(file -> CommandFiles.preferences(arguments.base(), file))
              .orElse(Preferences.DEFAULTS);
    } catch (IllegalArgumentException e) {
      throw Stopped.wrong(e.getMessage());
    }
    OperationTable.Command command = OperationTable.BY_NAME.get(name);
    Optional<FileChange.Kind> ofFile = FileChange.Kind.of(name);
    Optional<VersionChange.Kind> ofVersion = VersionChange.Kind.of(name);
    boolean earlierTasks = name.equals(EarlierTasks.WORD);
    if (command == null && ofFile.isEmpty() && ofVersion.isEmpty() && !earlierTasks) {
      throw Stopped.wrong("unknown operation");
    }
    LocalDateTime now =
        arguments
            .option("--now", Values::time)
            .orElseGet(() -> LocalDateTime.now(surroundings.clock()));
    boolean write = arguments.flag("--write");
    boolean despiteLock = arguments.flag("--despite-lock");
    boolean diff = arguments.flag("--diff");
    Optional<Path> data = arguments.path("--data");
    if (write != data.isPresent()) {
      throw Stopped.wrong("--write and --data go together");
    }
    if (write && preferences.safety().dryRun()) {
      throw Stopped.wrong("the preferences want a dry run only: --write is not possible");
    }
    data.ifPresent(application -> requireOutside(application, root));

    OrgDirectory files = new OrgDirectory(root, preferences);
    if (ofFile.isPresent()) {
      return fileChange(ofFile.get(), files, preferences, now, data, despiteLock, diff)
          ? DONE
          : REFUSED;
    }
    if (ofVersion.isPresent()) {
      return versionChange(ofVersion.get(), files, preferences, data, despiteLock, diff)
          ? DONE
          : REFUSED;
    }
    if (earlierTasks) {
      return earlierTasks(files, preferences, now, data, despiteLock, diff) ? DONE : REFUSED;
    }
    List<Change> changes = changes(command, files, preferences, now);
    arguments.requireNone();

    // One time for the whole change, whatever the time zone does.
    Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    OperationRequests requests = new OperationRequests(preferences, clock);
    List<Watched> watched =
        changes.stream().map(change -> new Watched(change.operation())).toList();
    List<WriteRequest> wanted = new ArrayList<>();
    for (int i = 0; i < changes.size(); i++) {
      WriteRequest request = changes.get(i).with(watched.get(i)).request(requests);
      wanted.add(despiteLock ? request.overridingPolicy() : request);
    }
    WritePolicy policy = policy(preferences);

    ApplyReport report = new ApplyReport(out, root, diff);
    if (files.unread() > 0) {
      report.line("files or directories that could not be read: " + files.unread());
    }
    boolean done =
        data.map(application ->
                write(files, application, preferences, changes, wanted, watched, report))
            .orElseGet(() ->
                preview(
                    new DryRun(files.workspace(), policy),
                    changes,
                    wanted,
                    watched,
                    despiteLock,
                    report));
    return done ? DONE : REFUSED;
  }

  private static WritePolicy policy(Preferences preferences) {
    return EmacsPolicy.of(WhenLocked.valueOf(preferences.emacs().lockFiles().name()));
  }

  private boolean fileChange(
      FileChange.Kind kind,
      OrgDirectory files,
      Preferences preferences,
      LocalDateTime now,
      Optional<Path> data,
      boolean despiteLock,
      boolean diff) {
    Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    FileChange.Asked read =
        FileChange.read(
            kind, arguments, files, surroundings.home(), new OperationRequests(preferences, clock));
    FileCommand asked = read.command();
    arguments.requireNone();
    if (diff) {
      throw Stopped.wrong("--diff has nothing to show for an operation on a file as a whole");
    }
    FileCommand command = despiteLock ? asked.overridingPolicy() : asked;
    ApplyReport report = new ApplyReport(out, files.root(), false);
    read.links().ifPresent(report::links);
    if (data.isEmpty()) {
      report.line("dry run: nothing is written");
      return report.files(command, new DryRun(files.workspace(), policy(preferences)).of(command));
    }
    WriteCoordinator coordinator = coordinator(files, data.get(), preferences);
    try {
      report.startUp(coordinator.started().join());
      return report.files(command, coordinator.submit(command).join());
    } finally {
      coordinator.shutDown().join();
    }
  }

  private boolean versionChange(
      VersionChange.Kind kind,
      OrgDirectory files,
      Preferences preferences,
      Optional<Path> data,
      boolean despiteLock,
      boolean diff) {
    VersionChange change = VersionChange.read(kind, arguments, files);
    arguments.requireNone();
    WriteRequest request = despiteLock ? change.request().overridingPolicy() : change.request();
    ApplyReport report = new ApplyReport(out, files.root(), diff);
    if (data.isEmpty()) {
      report.line("dry run: nothing is written");
      report.file(kind.word(), request.file());
      Preview preview = new DryRun(files.workspace(), policy(preferences)).of(request);
      return report.preview(preview, change, despiteLock) || preview instanceof Preview.NoChange;
    }
    WriteCoordinator coordinator = coordinator(files, data.get(), preferences);
    try {
      report.startUp(coordinator.started().join());
      WriteResult result = coordinator.submit(request).join();
      report.file(kind.word(), request.file());
      report.result(result, change);
      return result instanceof WriteResult.Written || result instanceof WriteResult.NoChange;
    } finally {
      coordinator.shutDown().join();
    }
  }

  private boolean earlierTasks(
      OrgDirectory files,
      Preferences preferences,
      LocalDateTime now,
      Optional<Path> data,
      boolean despiteLock,
      boolean diff) {
    ApplyReport report = new ApplyReport(out, files.root(), diff);
    if (files.unread() > 0) {
      report.line("files or directories that could not be read: " + files.unread());
    }
    Optional<EarlierTasks> tasks =
        EarlierTasks.read(arguments, files, preferences, now, despiteLock, report);
    if (tasks.isEmpty()) {
      return true;
    }
    if (data.isEmpty()) {
      return tasks.get().preview(new DryRun(files.workspace(), policy(preferences)));
    }
    WriteCoordinator coordinator = coordinator(files, data.get(), preferences);
    try {
      report.startUp(coordinator.started().join());
      return tasks.get().write(coordinator);
    } finally {
      coordinator.shutDown().join();
    }
  }

  private static WriteCoordinator coordinator(
      OrgDirectory files, Path application, Preferences preferences) {
    SafetyPreferences safety = preferences.safety();
    return WriteCoordinator.open(
        files.workspace(),
        application,
        new Retention(safety.backupKeepDays(), safety.backupKeepCount()),
        policy(preferences),
        Runnable::run);
  }

  private List<Change> changes(
      OperationTable.Command command,
      OrgDirectory files,
      Preferences preferences,
      LocalDateTime now) {
    try {
      return command
          .reader()
          .read(
              arguments, new OperationTable.Context(files, preferences, now, surroundings.home()));
    } catch (IllegalArgumentException e) {
      // Its message may hold a value.
      throw Stopped.wrong("these arguments do not go together");
    }
  }

  /** The journal and the backups hold text of the files, and must not become files of these. */
  private static void requireOutside(Path application, Path root) {
    Path existing = application;
    while (existing != null && !Files.exists(existing)) {
      existing = existing.getParent();
    }
    try {
      if (existing != null && !existing.toRealPath().startsWith(root)) {
        return;
      }
    } catch (IOException e) {
      throw Stopped.wrong("the directory of --data cannot be read");
    }
    throw Stopped.wrong("the directory of --data must be outside the directory of the files");
  }

  private static boolean preview(
      DryRun dryRun,
      List<Change> changes,
      List<WriteRequest> requests,
      List<Watched> watched,
      boolean despiteLock,
      ApplyReport report) {
    report.line("dry run: nothing is written");
    if (changes.size() == 2
        && OperationTable.isSameFile(
            changes.getFirst().place().path(), changes.getLast().place().path())) {
      report.file(changes.getFirst());
      report.outcome("refused " + Refusal.Plain.PAIR_ON_ONE_FILE);
      return false;
    }
    boolean all = true;
    boolean nothing = false;
    for (int i = 0; i < changes.size(); i++) {
      report.file(changes.get(i));
      Preview preview = dryRun.of(requests.get(i));
      boolean one = report.preview(preview, watched.get(i), despiteLock);
      nothing |= changes.size() == 1 && preview instanceof Preview.NoChange;
      all &= one;
    }
    if (changes.size() > 1) {
      report.line(
          all
              ? "both files would be written, in this order"
              : "neither file would be written: they go together");
    }
    return all || nothing;
  }

  private static boolean write(
      OrgDirectory files,
      Path application,
      Preferences preferences,
      List<Change> changes,
      List<WriteRequest> requests,
      List<Watched> watched,
      ApplyReport report) {
    WriteCoordinator coordinator = coordinator(files, application, preferences);
    try {
      report.startUp(coordinator.started().join());
      if (changes.size() == 1) {
        WriteResult result = coordinator.submit(requests.getFirst()).join();
        report.file(changes.getFirst());
        report.result(result, watched.getFirst());
        return result instanceof WriteResult.Written || result instanceof WriteResult.NoChange;
      }
      return pair(
          coordinator.submitPair(requests.getFirst(), requests.getLast()).join(),
          changes,
          watched,
          report);
    } finally {
      coordinator.shutDown().join();
    }
  }

  static boolean pair(
      PairResult result, List<Change> changes, List<Watched> watched, ApplyReport report) {
    switch (result) {
      case PairResult.Done(var first, var second) -> {
        part(changes, watched, 0, first, report);
        part(changes, watched, 1, second, report);
        return true;
      }
      case PairResult.NothingDone(var cause, var why) -> {
        part(changes, watched, cause.ordinal(), why, report);
        report.line("neither file was written: they go together");
        return false;
      }
      case PairResult.HalfDone(var pair, var first, var second) -> {
        part(changes, watched, 0, first, report);
        second.ifPresent(end -> part(changes, watched, 1, end, report));
        report.line("HALF DONE " + pair + ": the text may be in both files");
        return false;
      }
    }
  }

  private static void part(
      List<Change> changes, List<Watched> watched, int index, WriteResult result, ApplyReport to) {
    to.file(changes.get(index));
    to.result(result, watched.get(index));
  }
}
