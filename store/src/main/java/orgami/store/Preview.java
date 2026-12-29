package orgami.store;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.edit.LineDiff;

/** What a request would do. Nothing was written, not even in the application directory. */
public sealed interface Preview {
  /**
   * The file would change.
   *
   * @param diff holds text of the file, for display only
   * @param verdict of the gate; the change is not made if it refuses
   * @param policy whether the file may be written now; empty if the gate refuses
   */
  record Change(LineDiff diff, GateVerdict verdict, Optional<WritePolicy.Answer> policy)
      implements Preview {
    public Change {
      Objects.requireNonNull(diff);
      Objects.requireNonNull(verdict);
      Objects.requireNonNull(policy);
    }
  }

  /** There is nothing to change. */
  record NoChange() implements Preview {}

  /** The request is refused before there is anything to show. */
  record Refused(List<Refusal> reasons) implements Preview {
    public Refused {
      reasons = List.copyOf(reasons);
    }
  }
}
