package orgami.engine.notes;

import java.nio.file.Path;
import java.util.Objects;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Refusal;

/**
 * Where the note of a day, a week, a month or a year is; {@link NoteWriter#daily} and {@link
 * NoteWriter#periodic} say so.
 */
public sealed interface DailyNote {
  /** It has a file of its own. */
  record InFile(Path file) implements DailyNote {
    /** Describes nothing: a path may have words of the user. */
    @Override
    public String toString() {
      return "InFile[]";
    }
  }

  /** It has a heading in a date tree. */
  record AtHeading(EntryInfo day) implements DailyNote {}

  /**
   * There is none yet.
   *
   * @param operation makes it; the note is then found by asking again with the new index
   * @param newFile whether to submit it with {@code OperationRequests.creating}, or with {@code
   *     onFile}
   */
  record Missing(Path file, Operation operation, boolean newFile) implements DailyNote {
    public Missing {
      Objects.requireNonNull(file);
      Objects.requireNonNull(operation);
    }

    /** Describes nothing of the path nor of the text. */
    @Override
    public String toString() {
      return "Missing[operation=" + operation.name() + ", newFile=" + newFile + "]";
    }
  }

  /** There is none, and none can be made with these preferences or in this file. */
  record Refused(Refusal reason) implements DailyNote {}
}
