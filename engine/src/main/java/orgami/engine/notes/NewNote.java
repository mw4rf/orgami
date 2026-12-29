package orgami.engine.notes;

import java.nio.file.Path;
import java.util.Objects;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.Refusal;

/** What {@link NoteWriter#note} answers. */
public sealed interface NewNote {
  /**
   * The note to create, with {@code OperationRequests.creating(operation, file)}.
   *
   * @param file no file that the caller knows has this name, but the disk decides: the store
   *     refuses with {@code FILE_EXISTS}, and never writes over a file
   * @param operation has the whole text
   */
  record Planned(Path file, CreateFile operation) implements NewNote {
    public Planned {
      Objects.requireNonNull(file);
      Objects.requireNonNull(operation);
    }

    /** Describes the size only: the name of the file is made of the title. */
    @Override
    public String toString() {
      return "Planned[operation=" + operation + "]";
    }
  }

  /** No note can be made of this title, or with these preferences. */
  record Refused(Refusal reason) implements NewNote {}
}
