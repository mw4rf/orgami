package orgami.app.session;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.sync.SyncStep;

/**
 * Where the synchronisations of a session are.
 *
 * @param running the step of the one that runs
 * @param records those that are over, the latest first: those that the user asked for and those
 *     that ran by themselves, twenty at most
 * @param standing where the versions are between two of them
 */
public record SyncState(Optional<SyncStep> running, List<SyncRecord> records, Standing standing) {
  /** Before the first one. */
  public static final SyncState NONE = new SyncState(Optional.empty(), List.of());

  static final int MAX_RECORDS = 20;

  public SyncState {
    records = List.copyOf(records);
    Objects.requireNonNull(standing);
  }

  /** One of which nobody knows more than its runs. */
  public SyncState(Optional<SyncStep> running, List<SyncRecord> records) {
    this(running, records, Standing.UNKNOWN);
  }

  SyncState at(SyncStep step) {
    return new SyncState(Optional.of(step), records, standing);
  }

  /** Once nothing runs any more. */
  SyncState idle() {
    return new SyncState(Optional.empty(), records, standing);
  }

  SyncState with(Standing standing) {
    return new SyncState(running, records, standing);
  }

  SyncState after(SyncRecord record) {
    return new SyncState(
        Optional.empty(),
        Stream.concat(Stream.of(record), records.stream()).limit(MAX_RECORDS).toList(),
        standing);
  }
}
