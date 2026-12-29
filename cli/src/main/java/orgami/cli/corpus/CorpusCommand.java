package orgami.cli.corpus;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * {@code corpus <dir>}: reads every Org file of a directory and reports whether the parser gives
 * them back unchanged, what they contain, and what the engine makes of them under some preferences
 * (plan/TESTING.md §10).
 *
 * <p>It is meant for real files, which are confidential (DEC-017). It prints paths, places, counts
 * and words of Org's syntax, of its own arguments or of the preferences given, and never anything
 * else read in a file. It only reads: this package uses {@code org-core} and {@code engine}, and no
 * class from which one that writes files can be reached. It has no clock: the agenda starts on the
 * day given.
 */
public final class CorpusCommand {
  public static final String USAGE =
      "usage: corpus <dir> [--keywords ACTIVE,...|DONE,...]"
          + " [--preferences <file.toml>] [--today YYYY-MM-DD]";

  private static final String KEYWORDS = "--keywords";
  private static final String PREFERENCES = "--preferences";
  private static final String TODAY = "--today";

  private CorpusCommand() {}

  /**
   * Returns the exit status: 0 when every file that was read came back unchanged and the engine
   * could read it, 1 when not, 2 when the arguments are wrong.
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
    Preferences preferences;
    Optional<LocalDate> today;
    try {
      if (arguments.isEmpty()) {
        throw new IllegalArgumentException("one directory is expected");
      }
      Map<String, String> options = options(arguments.subList(1, arguments.size()));
      keywords =
          Optional.ofNullable(options.get(KEYWORDS)).map(Keywords::parse).orElse(Keywords.DEFAULTS);
      preferences =
          Optional.ofNullable(options.get(PREFERENCES))
              .map(CorpusCommand::preferences)
              .orElse(Preferences.DEFAULTS);
      today = Optional.ofNullable(options.get(TODAY)).map(CorpusCommand::day);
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
    EngineInventory engine = new EngineInventory(preferences, today);
    Corpus corpus = new Corpus(root, keywords, parser, engine);
    files.files().forEach(corpus::add);
    Optional<String> failure = engine.finish();
    new CorpusReport(out).print(files, corpus, engine, failure);
    return corpus.failures.isEmpty() && engine.failures.isEmpty() && failure.isEmpty() ? 0 : 1;
  }

  private static Map<String, String> options(List<String> arguments) {
    Map<String, String> options = new HashMap<>();
    for (int i = 0; i < arguments.size(); i += 2) {
      String name = arguments.get(i);
      if (!List.of(KEYWORDS, PREFERENCES, TODAY).contains(name)) {
        throw new IllegalArgumentException("unknown option " + name);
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

  /** Says where the first error is and not what it is, since the message quotes the file. */
  private static Preferences preferences(String argument) {
    PreferencesResult result;
    try {
      result = new PreferencesReader().read(Files.readAllBytes(Path.of(argument)));
    } catch (InvalidPathException | IOException e) {
      throw new IllegalArgumentException(
          "the preferences cannot be read: " + e.getClass().getSimpleName());
    }
    if (result.hasErrors()) {
      PreferenceProblem first = result.errors().getFirst();
      throw new IllegalArgumentException(
          "the preferences are invalid at line " + first.line() + ", column " + first.column());
    }
    return result.preferences();
  }

  private static LocalDate day(String argument) {
    try {
      return LocalDate.parse(argument);
    } catch (DateTimeParseException e) {
      throw new IllegalArgumentException("not a day: " + argument);
    }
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
