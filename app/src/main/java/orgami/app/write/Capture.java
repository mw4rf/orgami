package orgami.app.write;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.operations.CaptureEntry;
import orgami.store.WriteRequest;

/**
 * A new entry that the user asks for. The {@link Writer} rehearses it, which gives what the user is
 * shown, then writes it with the very request of the rehearsal.
 *
 * @param file where the entry goes, an absolute path
 * @param under the entry that it goes under; empty if the operation finds its place in the file
 * @param creates whether the file does not exist
 */
public record Capture(
    Path file, Optional<SelectedEntry> under, boolean creates, CaptureEntry operation) {
  public Capture {
    Objects.requireNonNull(operation);
    if (under.isPresent() != operation.target() instanceof CaptureEntry.Target.UnderSelected) {
      throw new IllegalArgumentException("an entry is needed to be under it, and only then");
    }
    if (under.isPresent() && creates) {
      throw new IllegalArgumentException("a file that does not exist has no entry");
    }
  }

  /**
   * What became of a rehearsal.
   *
   * @param outcome {@link Outcome.Rehearsed}, or why nothing can be written
   * @param ready what writes the entry; empty if it could not even be rehearsed
   */
  public record Rehearsal(Outcome outcome, Optional<Ready> ready) {}

  /** A request that was rehearsed. It is good for the preferences it was made with only. */
  public static final class Ready {
    private final WriteRequest request;
    private final Object origin;

    Ready(WriteRequest request, Object origin) {
      this.request = request;
      this.origin = origin;
    }

    WriteRequest request() {
      return request;
    }

    /** Returns the file that it writes, or creates. */
    public Path file() {
      return request.file();
    }

    /** Returns whether it was made with these preferences and folders. */
    boolean isFrom(Object current) {
      return origin == current;
    }

    /** Returns the same change, to be written against the advice of the policy. */
    public Ready overridingPolicy() {
      return new Ready(request.overridingPolicy(), origin);
    }
  }
}
