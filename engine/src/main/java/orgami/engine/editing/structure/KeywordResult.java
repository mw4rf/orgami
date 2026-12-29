package orgami.engine.editing.structure;

import java.util.Objects;
import orgami.engine.operations.Outcome;

/** What the change of a keyword answers: it may have to ask first. */
public sealed interface KeywordResult {
  /** The answer, as that of any command. */
  record Answered(EditResult result) implements KeywordResult {
    public Answered {
      Objects.requireNonNull(result);
    }
  }

  /** The user has to answer; then the command is called again, with the same text. */
  record Asks(Outcome.Question question) implements KeywordResult {
    public Asks {
      Objects.requireNonNull(question);
    }
  }
}
