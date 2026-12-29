package orgami.cli.corpus;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;

/**
 * Writes the report. The same files give the same text, so two reports can be compared, except for
 * the last line, which has the time taken.
 */
final class CorpusReport {
  private static final int LARGEST_FILES = 5;

  private final PrintStream out;

  CorpusReport(PrintStream out) {
    this.out = out;
  }

  /**
   * @param failure why the engine could not finish, a text that never comes from a file
   */
  void print(OrgFiles found, Corpus corpus, EngineInventory engine, Optional<String> failure) {
    Inventory inventory = corpus.inventory;
    title("Files");
    count("found", found.files().size());
    count("read", corpus.sizes.size());
    count("skipped, not UTF-8", corpus.notUtf8.size());
    count("skipped, unreadable", found.unreadable().size() + corpus.unreadable.size());
    count("skipped, symbolic links", found.symbolicLinks());
    count("hidden directories not entered", found.hiddenDirectories());
    count("bytes", corpus.bytes);
    count("characters", corpus.characters);
    count("lines", corpus.lines);
    count("entries", inventory.entries);

    title("Integrity");
    count("round-trip and tiling failures", corpus.failures.size());
    corpus.failures.forEach(this::problem);
    corpus.notUtf8.forEach(this::problem);
    corpus.unreadable.forEach(this::problem);
    found.unreadable().forEach(path -> problem(new Corpus.Problem(path, "cannot be opened")));

    title("Files by line ending");
    corpus.lineEndings.counts().forEach(this::count);
    count("with a byte order mark", corpus.byteOrderMarks);
    count("without final newline", corpus.withoutFinalNewline);
    count("with a carriage return alone", corpus.loneCarriageReturns);

    title("Entries by level");
    inventory.levels.counts().forEach(this::count);

    title("Entries by keyword (#+TODO lines of the files are not applied)");
    inventory.keywords.counts().forEach(this::count);
    inventory.headlines.counts().forEach(this::count);
    hidden("undeclared words in capitals, first in a title", inventory.undeclaredWords);

    title("Planning");
    inventory.planning.counts().forEach(this::count);

    title("Timestamps in planning, clock lines and text");
    inventory.timestamps.counts().forEach(this::count);
    inventory.timestampParts.counts().forEach(this::count);

    title("Properties");
    inventory.properties.counts().forEach(this::count);
    hidden("other names", inventory.otherProperties);

    title("Drawers");
    inventory.drawers.counts().forEach(this::count);
    hidden("other names", inventory.otherDrawers);

    title("Keyword lines");
    inventory.settings.counts().forEach((key, count) -> count("#+" + key, count));
    hidden("other names", inventory.otherKeywordLines);

    title("Links");
    inventory.links.counts().forEach(this::count);

    title("Nodes");
    inventory.nodes.counts().forEach(this::count);

    title("Largest files");
    corpus.sizes.stream()
        .sorted(
            Comparator.comparingLong(Corpus.Size::bytes).reversed().thenComparing(s -> s.file()))
        .limit(LARGEST_FILES)
        .forEach(size ->
            out.println(
                "  "
                    + size.bytes()
                    + " bytes, "
                    + size.lines()
                    + " lines: "
                    + printable(size.file())));
    print(corpus, engine, failure);
    out.printf(Locale.ROOT, "Decoded and parsed in %.0f ms%n", corpus.nanos / 1e6);
  }

  private void print(Corpus corpus, EngineInventory engine, Optional<String> failure) {
    title("Engine");
    count("files that it could not read", engine.failures.size());
    engine.failures.forEach(this::problem);
    failure.ifPresent(what -> out.println("  the files together: " + what));

    title("Files that would be read-only");
    count("not UTF-8", corpus.notUtf8.size());
    count("lines ended by a carriage return alone", engine.loneCarriageReturns);

    title("Files with settings of their own");
    engine.settings.counts().forEach(this::count);

    title("Files by option of #+STARTUP");
    engine.startup.counts().forEach(this::count);
    hidden("unknown options", engine.otherStartup);

    title("Entries by keyword, with the settings of the files");
    engine.keywords.counts().forEach(this::count);
    hidden("file-declared keywords", engine.otherKeywords);

    title("Entries by tag of their own");
    engine.tags.counts().forEach(this::count);
    hidden("other tags", engine.otherTags);

    title("Entries by category");
    count("distinct", engine.categories.distinct());

    title("Entries by priority");
    engine.priorities.counts().forEach(this::count);

    title("Repeaters where the agenda reads dates");
    engine.repeaters.counts().forEach(this::count);

    title("Diagnostics");
    engine.diagnostics.counts().forEach(this::count);

    title("Agenda");
    engine.agenda.counts().forEach(this::count);
  }

  private void title(String title) {
    out.println(title);
  }

  private void count(String label, long count) {
    out.printf(Locale.ROOT, "  %-56s %d%n", label, count);
  }

  private void hidden(String label, HiddenNames names) {
    count(label, names.occurrences());
    count(label + ", distinct", names.distinct());
  }

  private void problem(Corpus.Problem problem) {
    out.println("  " + printable(problem.file()) + ": " + problem.what());
  }

  /** Writes a path on one line, with {@code /} on every system. */
  static String printable(Path path) {
    StringBuilder text = new StringBuilder();
    for (Path name : path) {
      text.append(text.isEmpty() ? "" : "/");
      for (char c : name.toString().toCharArray()) {
        if (Character.isISOControl(c)) {
          text.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
        } else {
          text.append(c);
        }
      }
    }
    return text.toString();
  }
}
