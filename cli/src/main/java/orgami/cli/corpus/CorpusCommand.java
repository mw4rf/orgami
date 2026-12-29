package orgami.cli.corpus;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * {@code corpus <dir>}: reads every Org file of a directory and reports whether the parser gives
 * them back unchanged, and what they contain (plan/TESTING.md §10).
 *
 * <p>It is meant for real files, which are confidential (DEC-017). It prints paths, places, counts
 * and words of Org's syntax or of its own arguments, and never anything read in a file. It only
 * reads: this package uses {@code org-core}, which does no I/O, and neither {@code store} nor
 * {@code engine}.
 */
public final class CorpusCommand {
  public static final String USAGE = "usage: corpus <dir> [--keywords ACTIVE,...|DONE,...]";

  private CorpusCommand() {}

  /**
   * Returns the exit status: 0 when every file that was read came back unchanged, 1 when one did
   * not, 2 when the arguments are wrong.
   */
  public static int run(List<String> arguments, PrintStream out, PrintStream err) {
    return run(arguments, out, err, OrgParser::parse);
  }

  /** Runs with another parser, to show that a wrong one is reported. */
  static int run(
      List<String> arguments,
      PrintStream out,
      PrintStream err,
      BiFunction<SourceText, SyntaxSettings, Document> parser) {
    Path root;
    Keywords keywords;
    try {
      if (arguments.size() != 1 && arguments.size() != 3) {
        throw new IllegalArgumentException("one directory is expected");
      }
      if (arguments.size() == 3 && !arguments.get(1).equals("--keywords")) {
        throw new IllegalArgumentException("unknown option " + arguments.get(1));
      }
      keywords = arguments.size() == 3 ? Keywords.parse(arguments.get(2)) : Keywords.DEFAULTS;
      root = directory(arguments.getFirst());
    } catch (IllegalArgumentException e) {
      err.println("corpus: " + e.getMessage());
      err.println(USAGE);
      return 2;
    }
    OrgFiles files;
    try {
      files = OrgFiles.under(root);
    } catch (IOException e) {
      err.println("corpus: the directory cannot be read: " + e.getClass().getSimpleName());
      return 2;
    }
    Corpus corpus = new Corpus(root, keywords, parser);
    files.files().forEach(corpus::add);
    new CorpusReport(out).print(files, corpus);
    return corpus.failures.isEmpty() ? 0 : 1;
  }

  /** The directory itself may be a symbolic link. */
  private static Path directory(String argument) {
    try {
      Path path = Path.of(argument);
      if (Files.isDirectory(path)) {
        return path.toRealPath();
      }
    } catch (InvalidPathException | IOException e) {
      // Reported below.
    }
    throw new IllegalArgumentException("not a directory: " + argument);
  }
}
