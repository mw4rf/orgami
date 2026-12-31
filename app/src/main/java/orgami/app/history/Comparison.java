package orgami.app.history;

import orgami.engine.history.NoteChanges;
import orgami.engine.settings.OrgFile;

/**
 * Two texts of one note and what changed from one to the other. In memory only.
 *
 * @param changes from the earlier one to the later one
 */
record Comparison(OrgFile earlier, OrgFile later, NoteChanges changes) {
  /** Compares two texts. Not for the JavaFX thread. */
  static Comparison between(OrgFile earlier, OrgFile later) {
    return new Comparison(earlier, later, NoteChanges.between(earlier, later));
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "Comparison[" + changes + "]";
  }
}
