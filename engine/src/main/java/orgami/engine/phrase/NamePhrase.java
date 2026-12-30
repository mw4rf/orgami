package orgami.engine.phrase;

import orgami.engine.phrase.Phrase.Kind;
import orgami.store.PortableName;

/** Says why a new file cannot have a name, with the character or the word that is in the way. */
public final class NamePhrase {
  private NamePhrase() {}

  public static Phrase of(PortableName.Problem problem) {
    return switch (problem.reason()) {
      case CHARACTER -> Phrase.of(Kind.NAME_WITH_CHARACTER, problem.what());
      case CONTROL_CHARACTER -> Phrase.of(Kind.NAME_WITH_CONTROL_CHARACTER);
      case RESERVED -> Phrase.of(Kind.NAME_OF_DEVICE, problem.what());
      case END -> Phrase.of(Kind.NAME_WITH_END);
      case TOO_LONG -> Phrase.of(Kind.NAME_TOO_LONG, PortableName.LONGEST);
    };
  }
}
