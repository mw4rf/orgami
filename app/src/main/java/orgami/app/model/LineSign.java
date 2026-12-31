package orgami.app.model;

/**
 * What a line of a day says besides its title: why it is there, and since when.
 *
 * @param text short; empty where the glyph says it all
 * @param description the whole of it, for a screen reader
 * @param under whether it is under the title, being too long for the end of the line
 */
public record LineSign(
    String text, String description, DateMark.Tone tone, Glyph glyph, boolean under) {
  /** What is drawn before the text. */
  public enum Glyph {
    NONE,
    /** Of a deadline. */
    FLAG,
    /** Of time that is measured. */
    CLOCK
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LineSign[" + tone + ", " + glyph + "]";
  }
}
