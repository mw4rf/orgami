package orgami.engine.operations;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import orgami.engine.index.WrittenPath;
import orgami.engine.operations.FeatureCases.FilesTranslation;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;

/** Replays the steps of a case with the operations of orgami. */
final class Replay {
  private Replay() {}

  /** The home directory of the oracle, as its files name it. */
  static final String ORACLE_HOME = "/home/oracle";

  /** Where Emacs saw the files; it writes these paths in some texts (oracle/README.md). */
  static final Path HOME = Path.of(ORACLE_HOME).toAbsolutePath();

  /**
   * What remains at the end.
   *
   * @param files every file, by name
   * @param last what the last step answered, if it wrote nothing
   */
  record End(Map<String, String> files, Optional<Outcome> last) {
    /** Returns the text of the file that every case has. */
    String text() {
      return files.get(OperationCase.INPUT);
    }
  }

  static End run(OperationCase one, String profile, String input) {
    return run(one, profile, input, 0);
  }

  /**
   * @param shift how many entries were put before those of the case
   */
  static End run(OperationCase one, String profile, String input, int shift) {
    Map<String, String> files = one.files();
    files.put(OperationCase.INPUT, input);
    return run(one, profile, files, shift, OperationRegistry.COMMANDS);
  }

  /**
   * Makes the changes of every step, on texts in memory.
   *
   * @param shift how many entries were put before those of the case in {@code input.org}
   */
  static End run(
      OperationCase one,
      String profile,
      Map<String, String> files,
      int shift,
      Map<String, FilesTranslation> commands) {
    Preferences preferences = Profiles.preferences(profile, one.settings());
    Map<String, String> texts = new TreeMap<>(files);
    Optional<Outcome> last = Optional.empty();
    for (Step step : one.steps()) {
      CaseFiles now = new CaseFiles(one, step, preferences, HOME, texts, shift);
      Map<String, String> changed = new TreeMap<>();
      last = Optional.empty();
      for (FileChange change : changes(step, now, commands)) {
        OrgFile file = now.fileOrEmpty(change.file());
        switch (Harness.run(change.operation(), file, change.entry(), preferences, step.time())) {
          case Harness.Result.Written(var after, var plan) -> {
            if (!Harness.keepsTheRest(file.document().source(), after, plan)) {
              throw new AssertionError(one + ": text outside the regions has changed");
            }
            changed.put(change.file(), after.text());
          }
          case Harness.Result.Unwritten(Outcome outcome) ->
              last = last.isPresent() ? last : Optional.of(outcome);
          case Harness.Result.Stopped(var failures) ->
              throw new AssertionError(
                  one + ", " + profile + ", " + change.file() + ": the gate refuses " + failures);
        }
      }
      if (last.isEmpty()) {
        // Two changes that go together are both made, or none is.
        texts.putAll(changed);
      }
    }
    // On Windows, the home directory of the replay has a drive.
    texts.replaceAll((_, text) -> text.replace(WrittenPath.of(HOME), ORACLE_HOME));
    return new End(texts, last);
  }

  /** Returns the changes of a step, which the coordinator would take: one, or two files. */
  static List<FileChange> changes(
      Step step, CaseFiles files, Map<String, FilesTranslation> commands) {
    List<FileChange> changes = commands.get(step.command()).of(step, files);
    long different = changes.stream().map(FileChange::file).distinct().count();
    if (changes.isEmpty() || changes.size() > 2 || different < changes.size()) {
      throw new AssertionError(step.command() + ": neither one change nor two files");
    }
    return changes;
  }

  /** Runs one operation, which must pass the gate. */
  static SourceText after(
      Operation operation, OrgFile file, int entry, Preferences preferences, LocalDateTime now) {
    return switch (Harness.run(operation, file, entry, preferences, now)) {
      case Harness.Result.Written(SourceText after, var plan) -> {
        if (!Harness.keepsTheRest(file.document().source(), after, plan)) {
          throw new AssertionError("text outside the regions has changed");
        }
        yield after;
      }
      case Harness.Result.Unwritten(Outcome.NoChange _) -> file.document().source();
      case Harness.Result other -> throw new AssertionError(other.toString());
    };
  }

  /** The first entry with that title, among those of the case. */
  static int locate(OrgFile file, String title, int shift) {
    List<Entry> entries = file.document().allEntries();
    for (int i = shift; i < entries.size(); i++) {
      if (isTitled(file, entries.get(i), title)) {
        return i;
      }
    }
    throw new AssertionError("no entry with the title of the case");
  }

  /** Org has a cookie that it does not read as a priority, such as {@code [#a]}, in the title. */
  static boolean isTitled(OrgFile file, Entry entry, String written) {
    // A tab before the title is a part of it for Org (oracle title-tab-before).
    String title = PropertyDrawer.trimmed(written);
    SourceText source = file.document().source();
    HeadlineLine line = entry.headline();
    int end = line.title().or(line::priority).map(Span::end).orElse(0);
    Stream<Span> starts = Stream.concat(line.title().stream(), line.priority().stream());
    // In a file with mixed line endings the title has the carriage return.
    return end == 0
        ? title.isEmpty()
        : starts
                .filter(span -> span.start() < end)
                .map(span -> source.text(new Span(span.start(), end)))
                .anyMatch(text -> text.equals(title) || text.equals(title + "\r"))
            || line.title().isEmpty() && title.isEmpty();
  }
}
