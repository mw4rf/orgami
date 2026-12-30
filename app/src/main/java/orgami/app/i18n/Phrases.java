package orgami.app.i18n;

import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;

/** Says in the language of the interface what the engine has to say of a preferences file. */
public final class Phrases {
  static final String PREFIX = "preferences.problem.";

  private Phrases() {}

  public static String text(Phrase phrase, Messages messages) {
    return phrase.in(kind -> messages.text(PREFIX + kind.key()));
  }

  /** Returns what a problem is, without its place. */
  public static String text(PreferenceProblem problem, Messages messages) {
    return text(problem.what(), messages);
  }

  /** Returns what a problem is, with the value it is about. */
  public static String withPath(PreferenceProblem problem, Messages messages) {
    String text = text(problem, messages);
    return problem.path().isEmpty()
        ? text
        : messages.text("problems.preferences.value", problem.path(), text);
  }
}
