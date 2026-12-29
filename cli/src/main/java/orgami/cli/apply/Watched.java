package orgami.cli.apply;

import java.util.Optional;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.orgcore.text.SourceText;

/**
 * An operation that keeps what it answered last, and on which text. The store passes on a key only:
 * the place of a refusal, the question and the edits would be lost. The answer itself is unchanged.
 *
 * <p>For one request, which is planned and looked at by one thread.
 */
final class Watched implements Operation {
  /** What the operation answered to a text. */
  record Answer(SourceText text, Outcome outcome) {}

  private final Operation operation;
  private Optional<Answer> last = Optional.empty();

  Watched(Operation operation) {
    this.operation = operation;
  }

  /** Empty if the operation was not asked: the file or the entry was the obstacle. */
  Optional<Answer> last() {
    return last;
  }

  @Override
  public String name() {
    return operation.name();
  }

  @Override
  public Reach reach() {
    return operation.reach();
  }

  @Override
  public boolean writesArchives() {
    return operation.writesArchives();
  }

  @Override
  public Outcome plan(Situation situation) {
    Outcome outcome = operation.plan(situation);
    last = Optional.of(new Answer(situation.file().document().source(), outcome));
    return outcome;
  }
}
