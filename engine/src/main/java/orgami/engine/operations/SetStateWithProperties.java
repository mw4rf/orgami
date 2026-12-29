package orgami.engine.operations;

import java.util.List;
import java.util.Objects;

/**
 * Gives an entry properties, then a state: one change, for a state that wants some values
 * (plan/CONFIG.md §3). The file has the bytes that {@code org-set-property}, once for each, and
 * {@code org-todo} leave one after the other (oracle {@code state-with-properties-*}).
 *
 * <p>The properties come first, because the change of state reads them: {@code LOGGING}, {@code
 * REPEAT_TO_STATE} and others say what it writes.
 *
 * @param properties in the order in which they are written; those of an entry
 * @param change what follows them; what it asks is asked for the whole
 */
public record SetStateWithProperties(List<SetProperty> properties, SetState change)
    implements Operation {
  public static final String NAME = "set-state-with-properties";

  /**
   * @throws IllegalArgumentException if a property is not for an entry
   */
  public SetStateWithProperties {
    properties = List.copyOf(properties);
    Objects.requireNonNull(change);
    if (properties.stream().anyMatch(one -> one.holder() != PropertyHolder.ENTRY)) {
      throw new IllegalArgumentException("a property of the file");
    }
  }

  @Override
  public String name() {
    return NAME;
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    int offset = situation.file().document().allEntries().get(target).span().start();
    PlanSequence sequence = new PlanSequence(situation);
    for (SetProperty property : properties) {
      sequence.add(property.plan(sequence.at(target)), offset);
    }
    if (sequence.isRefused()) {
      return sequence.build();
    }
    Outcome changed = change.plan(sequence.at(target));
    if (changed instanceof Outcome.NeedsInput) {
      return changed;
    }
    sequence.add(changed, offset);
    // One change may take back what another has written, such as a second value of the same key.
    return !sequence.isRefused()
            && sequence.document().source().equals(situation.file().document().source())
        ? new Outcome.NoChange()
        : sequence.build();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "SetStateWithProperties[properties=" + properties.size() + "]";
  }
}
