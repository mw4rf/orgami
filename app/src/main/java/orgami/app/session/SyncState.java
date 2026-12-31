package orgami.app.session;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.sync.SyncStep;

/**
 * Where the synchronisations of a session are.
 *
 * @param running the step of the one that runs
 * @param records those that are over, the latest first
 */
public record SyncState(Optional<SyncStep> running, List<SyncRecord> records) {
  /** Before the first one. */
  public static final SyncState NONE = new SyncState(Optional.empty(), List.of());

  private static final int MAX_RECORDS = 20;

  public SyncState {
    records = List.copyOf(records);
  }

  SyncState at(SyncStep step) {
    return new SyncState(Optional.of(step), records);
  }

  /** After something else of git, which leaves no record here. */
  SyncState idle() {
    return new SyncState(Optional.empty(), records);
  }

  SyncState after(SyncRecord record) {
    return new SyncState(
        Optional.empty(),
        Stream.concat(Stream.of(record), records.stream()).limit(MAX_RECORDS).toList());
  }
}
