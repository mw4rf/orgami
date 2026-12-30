package orgami.app.session;

import java.util.List;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesDocument;

/** What became of a change of the preferences asked for with {@link Session#edit}. */
public sealed interface EditOutcome {
  /** The file says it, and the application follows. */
  record Written(PreferencesDocument document) implements EditOutcome {}

  /**
   * The change makes no valid file. Nothing was written.
   *
   * @param problems what the reader has to say of the file as it would be; may be empty
   */
  record Refused(Phrase reason, List<PreferenceProblem> problems) implements EditOutcome {
    public Refused {
      problems = List.copyOf(problems);
    }
  }

  /**
   * Another program has changed the file since it was shown. It has been read again, and the change
   * was not made.
   */
  record Outdated(PreferencesDocument document) implements EditOutcome {}

  /**
   * The file could not be read or written.
   *
   * @param reason paths and causes, never content
   */
  record Failed(Phrase reason) implements EditOutcome {}
}
