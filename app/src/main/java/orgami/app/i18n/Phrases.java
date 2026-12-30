package orgami.app.i18n;

import java.nio.file.Path;
import java.util.Optional;
import orgami.engine.phrase.NamePhrase;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferenceProblem;
import orgami.store.PortableName;

/**
 * Says in the language of the interface what the engine has to say of a preferences file or of a
 * name.
 */
public final class Phrases {
  static final String PREFIX = "preferences.problem.";

  private Phrases() {}

  public static String text(Phrase phrase, Messages messages) {
    return phrase.in(kind -> messages.text(PREFIX + kind.key()));
  }

  /** Returns why Windows, macOS and Linux do not all take the name of a file, if so. */
  public static Optional<String> ofName(Path file, Messages messages) {
    return PortableName.problem(file.getFileName().toString())
        .map(problem -> text(NamePhrase.of(problem), messages));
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
