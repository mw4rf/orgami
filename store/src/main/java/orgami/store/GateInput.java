package orgami.store;

import java.util.Objects;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

/**
 * What the {@link Gate} looks at.
 *
 * @param before the document read from disk in this transaction, on which the plan was made
 * @param settings those that {@code before} was parsed with
 * @param plan what the operation returned
 * @param after the new text, as it would be written
 * @param target what was located in {@code before}, by the caller and not by the operation
 */
public record GateInput(
    Document before, SyntaxSettings settings, EditPlan plan, SourceText after, GateTarget target) {
  public GateInput {
    Objects.requireNonNull(before);
    Objects.requireNonNull(settings);
    Objects.requireNonNull(plan);
    Objects.requireNonNull(after);
    Objects.requireNonNull(target);
  }
}
