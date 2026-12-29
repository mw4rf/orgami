package orgami.cli;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import orgami.cli.corpus.CorpusCommand;

/** The command-line tool: {@code corpus <dir>}. */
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
    if (arguments.isEmpty() || !arguments.getFirst().equals("corpus")) {
      err.println("orgami: the only command is corpus");
      err.println(CorpusCommand.USAGE);
      return 2;
    }
    return CorpusCommand.run(arguments.subList(1, arguments.size()), out, err);
  }
}
