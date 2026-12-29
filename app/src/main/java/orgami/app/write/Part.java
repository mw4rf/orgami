package orgami.app.write;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.tree.Document;
import orgami.store.WriteRequest;

/**
 * A part of what the user asks for with one command, for {@link Writer#submitParts}: one change of
 * a file, or two of two files that go together.
 *
 * @param file that of the entries
 * @param entries how many the user has selected in it that this part is for
 * @param obstacle why nothing may be done with one of them, if that is known
 */
public record Part(Path file, int entries, Optional<Outcome.Finished> obstacle, Maker maker) {
  /** Makes the changes of a part. */
  @FunctionalInterface
  public interface Maker {
    /**
     * @param written the files that the parts before have written, as they are since
     * @return one, or two for {@link orgami.store.WriteCoordinator#submitPair}
     */
    List<WriteRequest> make(OperationRequests requests, Map<Path, Document> written);
  }

  public Part {
    Objects.requireNonNull(file);
    Objects.requireNonNull(obstacle);
    Objects.requireNonNull(maker);
  }

  /** Describes the place only. */
  @Override
  public String toString() {
    return "Part[" + file + ", entries=" + entries + "]";
  }
}
