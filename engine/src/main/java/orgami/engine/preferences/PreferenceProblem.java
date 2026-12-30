package orgami.engine.preferences;

/**
 * Something wrong, or worth knowing, about a preferences file.
 *
 * @param line from 1
 * @param column from 1, counted in code points
 * @param path the value concerned; empty for a problem of syntax or encoding
 * @param message what was expected and what was found
 */
public record PreferenceProblem(
    Severity severity, int line, int column, String path, String message) {
  /** What a problem does to the file it is in. */
  public enum Severity {
    /** The whole file is set aside: the defaults apply, and it must not be written. */
    ERROR,
    /** The file applies. */
    WARNING,
    /** The file applies, and has something that this version does not use. Nothing is wrong. */
    NOTE
  }

  /** Returns the message with the place in front. */
  @Override
  public String toString() {
    String subject = path.isEmpty() ? "" : path + ": ";
    return "line " + line + ", column " + column + ": " + subject + message;
  }
}
