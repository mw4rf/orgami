package orgami.store;

import java.util.List;
import orgami.orgcore.tree.Document;

/** What the {@link Gate} says of a change. */
public sealed interface GateVerdict {
  /**
   * Every check passed.
   *
   * @param after the new text, parsed
   * @param content the bytes that were checked and are to be written
   */
  record Passed(Document after, byte[] content) implements GateVerdict {
    public Passed {
      content = content.clone();
    }

    @Override
    public byte[] content() {
      return content.clone();
    }

    @Override
    public String toString() {
      return "Passed[bytes=" + content.length + "]";
    }
  }

  /**
   * The file must not be written.
   *
   * @param failures what is wrong, in the order of the checks; at least one
   */
  record Refused(List<GateFailure> failures) implements GateVerdict {
    public Refused {
      failures = List.copyOf(failures);
      if (failures.isEmpty()) {
        throw new IllegalArgumentException("a refusal without reason");
      }
    }
  }
}
