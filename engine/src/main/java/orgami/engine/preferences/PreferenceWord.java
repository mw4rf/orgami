package orgami.engine.preferences;

/** A value that the preferences file spells as one of a few words. */
public interface PreferenceWord {
  /** Returns the word, exactly as the file writes it. */
  String word();
}
