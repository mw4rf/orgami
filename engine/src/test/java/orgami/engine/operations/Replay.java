package orgami.engine.operations;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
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

  /**
   * What remains at the end.
   *
   * @param last what the last step answered, if it wrote nothing
   */
  record End(String text, Optional<Outcome> last) {}

  static End run(OperationCase one, String profile, String input) {
    return run(one, profile, input, 0);
  }

  /**
   * @param shift how many entries were put before those of the case
   */
  static End run(OperationCase one, String profile, String input, int shift) {
    Preferences preferences = Profiles.preferences(profile, one.settings());
    String text = input;
    Optional<Outcome> last = Optional.empty();
    for (Step step : one.steps()) {
      OrgFile file = Harness.file(preferences, text);
      int entry = step.target().map(title -> locate(file, title, shift)).orElse(-1);
      Operation operation = OperationRegistry.COMMANDS.get(step.command()).of(step, file, entry);
      switch (Harness.run(operation, file, entry, preferences, step.time())) {
        case Harness.Result.Written(var after, var plan) -> {
          if (!Harness.keepsTheRest(file.document().source(), after, plan)) {
            throw new AssertionError(one + ": text outside the regions has changed");
          }
          text = after.text();
          last = Optional.empty();
        }
        case Harness.Result.Unwritten(Outcome outcome) -> last = Optional.of(outcome);
        case Harness.Result.Stopped(var failures) ->
            throw new AssertionError(one + ", " + profile + ": the gate refuses " + failures);
      }
    }
    return new End(text, last);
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
  private static boolean isTitled(OrgFile file, Entry entry, String title) {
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
