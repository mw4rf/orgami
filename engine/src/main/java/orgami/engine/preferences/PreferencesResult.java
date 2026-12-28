package orgami.engine.preferences;

import java.util.List;

/**
 * What came out of a preferences file.
 *
 * @param preferences {@link Preferences#DEFAULTS} if there is an error
 * @param problems errors and warnings, in the order of the text
 */
public record PreferencesResult(Preferences preferences, List<PreferenceProblem> problems) {
  public PreferencesResult {
    problems = List.copyOf(problems);
  }

  /** Tells whether the file is invalid. An invalid file is never overwritten. */
  public boolean hasErrors() {
    return !errors().isEmpty();
  }

  /** Returns the problems that make the file invalid, in the order of the text. */
  public List<PreferenceProblem> errors() {
    return problems.stream()
        .filter(problem -> problem.severity() == PreferenceProblem.Severity.ERROR)
        .toList();
  }
}
