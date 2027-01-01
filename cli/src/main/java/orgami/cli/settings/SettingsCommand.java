package orgami.cli.settings;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.settings.file.Arrangement;
import orgami.engine.settings.file.ImportOutcome;
import orgami.engine.settings.file.ImportOutcome.Reason;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsFile.Head;
import orgami.engine.settings.file.SettingsFolder;
import orgami.engine.settings.file.SettingsPart;
import orgami.engine.settings.file.SettingsReader;
import orgami.engine.settings.file.SettingsWriter;
import orgami.store.ExportFile;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;

/**
 * {@code settings check|export|import}: checks a settings file, writes one from the settings of an
 * application directory, or replaces these settings by those of a file (plan/CONFIG.md §20).
 *
 * <p>Settings name the folders, the projects and the calendars of the user. It prints counts, line
 * and column positions and the names of orgami's own files, and never a value, a path, the name of
 * a palette or a text, not even one of its arguments.
 */
public final class SettingsCommand {
  public static final String USAGE =
      """
      usage: settings check <FILE>
             settings export --data DIR <FILE> [--home HOME] [--replace]
             settings import <FILE> --data DIR [--home HOME]
                 [--only preferences,palettes,stylesheet,pinned,arrangement]
                 [--root 'OLD=NEW']... [--write]
      DIR is an application directory. Do not import into one while orgami runs on it.
      HOME is the directory that ~ stands for in the settings: your own, if it is not given.\
      """;

  private static final int DONE = 0;

  /** Refused, or stopped on the way. */
  private static final int REFUSED = 1;

  private static final int WRONG_ARGUMENTS = 2;

  /** What is written as the version: that of a checkout has no number. */
  private static final String VERSION = "dev";

  /**
   * What the command takes from the machine.
   *
   * @param directory where relative paths start
   * @param home what {@code ~} stands for unless the arguments say it, absolute
   */
  public record Surroundings(Path directory, Path home, InstantSource clock) {}

  /** Ends the command with a status other than that of success. It never leaves this class. */
  private static final class Stopped extends Exception {
    private static final long serialVersionUID = 1L;

    private final int status;
    private final transient List<PreferenceProblem> problems;

    /**
     * @param message printed as it is, so without anything of the user
     */
    Stopped(int status, String message, List<PreferenceProblem> problems) {
      super(message);
      this.status = status;
      this.problems = problems;
    }

    Stopped(Phrase phrase, List<PreferenceProblem> problems) {
      this(REFUSED, phrase.english(), problems);
    }
  }

  private final Surroundings surroundings;
  private final SettingsArguments asked;
  private final PrintStream out;
  private final SettingsReport report;

  private SettingsCommand(Surroundings surroundings, SettingsArguments asked, PrintStream out) {
    this.surroundings = surroundings;
    this.asked = asked;
    this.out = out;
    this.report = new SettingsReport(out);
  }

  /** Returns the exit status: 1 for what is refused or stopped, 2 for wrong arguments. */
  public static int run(
      List<String> arguments, Surroundings surroundings, PrintStream out, PrintStream err) {
    if (arguments.equals(List.of("--help"))) {
      out.println(USAGE);
      return DONE;
    }
    try {
      SettingsArguments asked;
      try {
        asked = SettingsArguments.read(arguments, surroundings.directory());
      } catch (IllegalArgumentException e) {
        throw new Stopped(WRONG_ARGUMENTS, e.getMessage(), List.of());
      }
      SettingsCommand command = new SettingsCommand(surroundings, asked, out);
      switch (asked.action()) {
        case CHECK -> command.check();
        case EXPORT -> command.export();
        case IMPORT -> command.importFile();
      }
      return DONE;
    } catch (Stopped e) {
      err.println("settings: " + e.getMessage());
      SettingsReport.places(e.problems, err);
      if (e.status == WRONG_ARGUMENTS) {
        err.println(USAGE);
      }
      return e.status;
    } catch (RuntimeException e) {
      // Its message may hold content or a path.
      err.println("settings: exception " + e.getClass().getName());
      return REFUSED;
    }
  }

  // --- check ------------------------------------------------------------------------

  private void check() throws Stopped {
    SettingsReader.Read read = read();
    SettingsFile nothing =
        new SettingsFile(
            read.file().head(),
            Optional.empty(),
            List.of(),
            Optional.empty(),
            Optional.empty(),
            Map.of());
    // An import into an empty directory: it judges the preferences. This computer is not looked at.
    ImportPlan.Result result =
        ImportPlan.of(
            nothing, read, SettingsPart.ALL, Map.of(), surroundings.home().toString(), _ -> true);
    report.head(read.file().head());
    report.parts(read.file());
    report.unknown(
        result instanceof ImportPlan.Planned(ImportPlan plan) ? plan.unknown() : read.unknown());
    report.problems(read.file());
    switch (result) {
      case ImportPlan.Refused refused -> throw new Stopped(refused.phrase(), refused.problems());
      case ImportPlan.Planned(ImportPlan plan) -> {
        if (!plan.isReady()) {
          out.println(
              "folders with the path of another system: "
                  + plan.mustChoose().size()
                  + "; here, an import needs --root for each");
        }
      }
    }
  }

  private SettingsReader.Read read() throws Stopped {
    if (!Files.isRegularFile(asked.file())) {
      throw new Stopped(
          WRONG_ARGUMENTS, "the settings file is not there, or is no file", List.of());
    }
    byte[] content;
    try (InputStream in = Files.newInputStream(asked.file())) {
      content = in.readNBytes(SettingsReader.LARGEST + 1);
    } catch (IOException e) {
      throw new Stopped(
          REFUSED, "the file cannot be read: " + e.getClass().getSimpleName(), List.of());
    }
    return switch (SettingsReader.read(content, Arrangement.PATHS)) {
      case SettingsReader.Read read -> read;
      case SettingsReader.Refused refused -> throw new Stopped(refused.phrase(), List.of());
    };
  }

  // --- export -----------------------------------------------------------------------

  private void export() throws Stopped {
    SettingsFolder.Found found = collected(folder());
    SettingsFile file = found.file();
    if (isInApplicationDirectory()) {
      throw new Stopped(REFUSED, "the file would be in the application directory", List.of());
    }
    byte[] content = SettingsWriter.write(file).getBytes(StandardCharsets.UTF_8);
    // No file of the workspace is read: its names alone are kept from being written.
    WorkspaceSettings settings = workspace(file);
    Workspace workspace =
        Workspace.open(
            settings,
            new orgami.engine.settings.SettingsReader(Preferences.DEFAULTS)::syntax,
            Runnable::run);
    switch (ExportFile.chosen(asked.file(), asked.replace(), settings)
        .write(content, workspace.current())) {
      case ExportFile.Outcome.Written() -> {}
      case ExportFile.Outcome.Refused(ExportFile.Reason reason) ->
          throw new Stopped(REFUSED, "not written: " + words(reason), List.of());
      // Their messages hold the path.
      case ExportFile.Outcome.NotWritten _ ->
          throw new Stopped(REFUSED, "the file could not be written", List.of());
      case ExportFile.Outcome.NotConfirmed _ ->
          throw new Stopped(
              REFUSED, "the file was written, but that could not be confirmed", List.of());
    }
    report.head(file.head());
    report.parts(file);
    report.problems(file);
    out.println("palettes left out: " + found.palettes());
    found
        .stylesheet()
        .ifPresent(why ->
            out.println(
                "stylesheet left out: "
                    + switch (why) {
                      case MISSING -> "it is not there";
                      case UNREADABLE -> "it cannot be read";
                      case TOO_LARGE -> "it is too large";
                      case NAME -> "not every system takes its name";
                    }));
    out.println("written: the settings file, bytes " + content.length);
  }

  private SettingsFolder folder() {
    return new SettingsFolder(asked.data().orElseThrow(), home());
  }

  private Path home() {
    return asked.home().orElse(surroundings.home());
  }

  /** Leaves the system out: only the application asks which one it runs on (DEC-003). */
  private Head head() {
    return new Head(
        Optional.of(VERSION),
        Optional.of(surroundings.clock().instant().truncatedTo(ChronoUnit.SECONDS)),
        Optional.empty());
  }

  private SettingsFolder.Found collected(SettingsFolder folder) throws Stopped {
    return switch (folder.collect(head())) {
      case SettingsFolder.Found found -> found;
      case SettingsFolder.NotCollected not -> throw new Stopped(not.phrase(), not.problems());
    };
  }

  /** There, the file could take the place of the preferences themselves. */
  private boolean isInApplicationDirectory() {
    try {
      return asked.file().getParent().toRealPath().startsWith(asked.data().orElseThrow());
    } catch (IOException e) {
      // The write tells that the directory of the file is not there.
      return false;
    }
  }

  private WorkspaceSettings workspace(SettingsFile file) {
    WorkspacePreferences wanted =
        PreferencesDocument.of(file.preferences().orElse("").getBytes(StandardCharsets.UTF_8))
            .result()
            .preferences()
            .workspace();
    return new WorkspaceSettings(
        wanted.roots().stream().map(this::expanded).toList(),
        wanted.include(),
        wanted.exclude(),
        wanted.archives(),
        wanted.maxFileSizeKb() * 1024L);
  }

  private Path expanded(String root) {
    return root.equals("~")
        ? home()
        : root.startsWith("~/") ? home().resolve(root.substring(2)) : Path.of(root);
  }

  private String words(ExportFile.Reason reason) {
    return switch (reason) {
      case ORG_NAME -> "the name is that of an Org file";
      case FILE_NAME -> "not every system takes the name of the file";
      case PATH_TOO_LONG -> "the path of the file is too long";
      case WORKSPACE_FILE -> "the file is one of the workspace";
      case FOREIGN_FILE, NOT_A_FILE -> "what is there is not a file to replace";
      case SYMBOLIC_LINK -> "a symbolic link is there";
      case DIRECTORY -> "a directory is there";
      case DIRECTORY_NOT_FOUND -> "the directory of the file is not there";
      case CHANGED_MEANWHILE ->
          asked.replace()
              ? "the file was changed by another program in the meantime"
              : "the file is there already; " + SettingsArguments.REPLACE + " replaces it";
    };
  }

  // --- import -----------------------------------------------------------------------

  private void importFile() throws Stopped {
    SettingsReader.Read read = read();
    SettingsFolder folder = folder();
    SettingsFile current = collected(folder).file();
    ImportPlan plan =
        switch (ImportPlan.of(
            current,
            read,
            asked.parts().orElse(SettingsPart.ALL),
            asked.roots(),
            folder.home(),
            folder.exists())) {
          case ImportPlan.Planned(ImportPlan made) -> made;
          case ImportPlan.Refused refused
              when refused.reason() == ImportPlan.Reason.NO_SUCH_FOLDER ->
              throw new Stopped(WRONG_ARGUMENTS, refused.phrase().english(), List.of());
          case ImportPlan.Refused refused ->
              throw new Stopped(refused.phrase(), refused.problems());
        };
    report.head(plan.head());
    report.unknown(plan.unknown());
    if (plan.chosen().isEmpty()) {
      throw new Stopped(
          REFUSED, "the file has none of the parts to import: nothing was written", List.of());
    }
    report.plan(plan);
    if (!asked.write()) {
      if (!plan.isReady()) {
        out.println("not ready: " + Reason.FOLDER_TO_CHOOSE.phrase().english());
      }
      out.println("nothing was written; " + SettingsArguments.WRITE + " does it");
      return;
    }
    if (!plan.isReady()) {
      throw new Stopped(
          REFUSED, "nothing was written: " + Reason.FOLDER_TO_CHOOSE.phrase().english(), List.of());
    }
    write(folder, plan);
  }

  private void write(SettingsFolder folder, ImportPlan plan) throws Stopped {
    ImportOutcome outcome = folder.apply(plan, folder.files(), head());
    outcome.written().forEach(report::written);
    if (outcome.stop().isPresent()) {
      ImportOutcome.Stop stop = outcome.stop().get();
      throw new Stopped(
          REFUSED,
          "stopped at "
              + stop.at().place()
              + ": "
              + stop.reason().phrase().english()
              + (outcome.written().isEmpty()
                  ? "; no setting was changed"
                  : "; the settings of before are in the newest file of imports/"),
          List.of());
    }
  }
}
