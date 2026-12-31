package orgami.app.session;

import java.time.LocalDate;
import java.util.List;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;

/**
 * Everything that the interface shows, at one moment. Immutable; a change makes another one, which
 * shares with it whatever did not change.
 *
 * @param preferences those of the last valid file; the defaults if there was none
 * @param preferenceProblems errors, warnings and notes of the file
 * @param problems what else went wrong, outside the workspace
 * @param content empty until the files are read
 * @param today the day to which everything relative refers
 * @param firstLaunch whether the user has just chosen the first folder
 * @param palettes those of the user
 */
public record SessionState(
    Phase phase,
    Preferences preferences,
    List<PreferenceProblem> preferenceProblems,
    List<SessionProblem> problems,
    WorkspaceContent content,
    LocalDate today,
    boolean firstLaunch,
    Palettes palettes) {
  public SessionState {
    preferenceProblems = List.copyOf(preferenceProblems);
    problems = List.copyOf(problems);
  }

  /** How far the session is. */
  public sealed interface Phase {}

  /** The preferences are not read yet. */
  public record Starting() implements Phase {}

  /** No folder is known. */
  public record NoWorkspace() implements Phase {}

  /**
   * The files are being read for the first time.
   *
   * @param total 0 as long as it is not known
   */
  public record Loading(int read, int total) implements Phase {}

  /** The content is that of the files. It changes with them. */
  public record Ready() implements Phase {}

  /**
   * @param preferences those that apply as long as none are read
   */
  static SessionState starting(LocalDate today, Preferences preferences) {
    return new SessionState(
        new Starting(),
        preferences,
        List.of(),
        List.of(),
        WorkspaceContent.EMPTY,
        today,
        false,
        Palettes.NONE);
  }

  /** Whether the preferences file has an error, so that it does not apply. */
  public boolean hasInvalidPreferences() {
    return preferenceProblems.stream()
        .anyMatch(problem -> problem.severity() == PreferenceProblem.Severity.ERROR);
  }

  /** Returns how many errors and warnings the preferences file has. Notes are not counted. */
  public int preferenceProblemCount() {
    return (int)
        preferenceProblems.stream()
            .filter(problem -> problem.severity() != PreferenceProblem.Severity.NOTE)
            .count();
  }

  SessionState with(Phase phase) {
    return new SessionState(
        phase, preferences, preferenceProblems, problems, content, today, firstLaunch, palettes);
  }

  SessionState with(Phase phase, WorkspaceContent content) {
    return new SessionState(
        phase, preferences, preferenceProblems, problems, content, today, firstLaunch, palettes);
  }

  SessionState with(List<SessionProblem> problems) {
    return new SessionState(
        phase, preferences, preferenceProblems, problems, content, today, firstLaunch, palettes);
  }

  SessionState with(Preferences preferences, List<PreferenceProblem> preferenceProblems) {
    return new SessionState(
        phase, preferences, preferenceProblems, problems, content, today, firstLaunch, palettes);
  }

  SessionState with(LocalDate today) {
    return new SessionState(
        phase, preferences, preferenceProblems, problems, content, today, firstLaunch, palettes);
  }

  SessionState with(Palettes palettes) {
    return new SessionState(
        phase, preferences, preferenceProblems, problems, content, today, firstLaunch, palettes);
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "SessionState[" + phase + ", " + content + ", today=" + today + "]";
  }
}
