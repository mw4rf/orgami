package orgami.app.journal;

import java.nio.file.Path;
import java.util.Optional;
import orgami.engine.index.EntryInfo;

/** What a {@link PagePane} shows the text of. */
public sealed interface PageSubject {
  /** An entry with those below it, of any state of the files. */
  record OfEntry(EntryInfo entry) implements PageSubject {
    /** Describes the kind only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "OfEntry";
    }
  }

  /** A whole file. */
  record OfFile(Path path) implements PageSubject {}

  default Path file() {
    return switch (this) {
      case OfEntry(EntryInfo entry) -> entry.file().path();
      case OfFile(Path path) -> path;
    };
  }

  /** Returns the entry, if it is one. */
  default Optional<EntryInfo> ofEntry() {
    return this instanceof OfEntry(EntryInfo entry) ? Optional.of(entry) : Optional.empty();
  }
}
