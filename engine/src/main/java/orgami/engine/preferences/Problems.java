package orgami.engine.preferences;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem.Severity;
import orgami.engine.toml.SourcePosition;

/** Collects the problems found while a file is decoded. */
final class Problems {
  private final List<PreferenceProblem> found = new ArrayList<>();

  void error(SourcePosition position, PreferencePath path, Phrase message) {
    add(Severity.ERROR, position, path, message);
  }

  void warning(SourcePosition position, PreferencePath path, Phrase message) {
    add(Severity.WARNING, position, path, message);
  }

  void note(SourcePosition position, PreferencePath path, Phrase message) {
    add(Severity.NOTE, position, path, message);
  }

  private void add(Severity severity, SourcePosition at, PreferencePath path, Phrase message) {
    found.add(new PreferenceProblem(severity, at.line(), at.column(), path.toString(), message));
  }

  boolean hasErrors() {
    return found.stream().anyMatch(problem -> problem.severity() == Severity.ERROR);
  }

  /** Returns the problems in the order of the text. */
  List<PreferenceProblem> sorted() {
    return found.stream()
        .sorted(
            Comparator.comparingInt(PreferenceProblem::line)
                .thenComparingInt(PreferenceProblem::column))
        .toList();
  }
}
