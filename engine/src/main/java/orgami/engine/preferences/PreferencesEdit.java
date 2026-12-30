package orgami.engine.preferences;

import java.util.List;
import orgami.engine.phrase.Phrase;

/** The outcome of a change requested from {@link PreferencesEditor}. */
public sealed interface PreferencesEdit {
  /**
   * The change is done.
   *
   * @param text the whole new content of the file, to be encoded in UTF-8
   * @param result what the new content says; without error
   */
  record Done(String text, PreferencesResult result) implements PreferencesEdit {}

  /**
   * Nothing must be written.
   *
   * @param reason what is wrong with the request
   * @param problems the errors in the file as it is, or those the change would bring; may be empty
   */
  record Refused(Phrase reason, List<PreferenceProblem> problems) implements PreferencesEdit {
    public Refused {
      problems = List.copyOf(problems);
    }
  }
}
