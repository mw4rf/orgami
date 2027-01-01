package orgami.cli;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import orgami.cli.apply.ApplyCommand;
import orgami.cli.corpus.CorpusCommand;
import orgami.cli.history.HistoryCommand;
import orgami.cli.settings.SettingsCommand;
import orgami.engine.git.ProcessStarter;

/**
 * The command-line tool: {@code corpus <dir>}, {@code apply <dir> <operation> …}, {@code history
 * <dir> <FILE>} and {@code settings check|export|import …}.
 */
public final class Main {
  private Main() {}

  public static void main(String[] arguments) {
    // The names of files are printed whatever the encoding of the terminal says.
    PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
    PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
    System.exit(run(List.of(arguments), out, err));
  }

  /** Returns the exit status: 2 when the arguments are wrong. */
  static int run(List<String> arguments, PrintStream out, PrintStream err) {
    String command = arguments.isEmpty() ? "" : arguments.getFirst();
    List<String> rest = arguments.isEmpty() ? List.of() : arguments.subList(1, arguments.size());
    return switch (command) {
      case "corpus" -> CorpusCommand.run(rest, out, err);
      case "apply" ->
          ApplyCommand.run(
              rest,
              new ApplyCommand.Surroundings(
                  Path.of("").toAbsolutePath(),
                  Path.of(System.getProperty("user.home")),
                  Clock.systemDefaultZone()),
              out,
              err);
      case "history" ->
          HistoryCommand.run(
              rest,
              new HistoryCommand.Surroundings(
                  Path.of("").toAbsolutePath(), ProcessStarter.SYSTEM, Clock.systemUTC()),
              out,
              err);
      case "settings" ->
          SettingsCommand.run(
              rest,
              new SettingsCommand.Surroundings(
                  Path.of("").toAbsolutePath(),
                  Path.of(System.getProperty("user.home")),
                  Clock.systemUTC()),
              out,
              err);
      default -> {
        err.println("orgami: the commands are corpus, apply, history and settings");
        err.println(CorpusCommand.USAGE);
        err.println(ApplyCommand.USAGE);
        err.println(HistoryCommand.USAGE);
        err.println(SettingsCommand.USAGE);
        yield 2;
      }
    };
  }
}
