package orgami.store;

import java.nio.file.Path;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import orgami.store.JournalRecord.Abort;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.Commit;

/**
 * What was done to the Org files, and what was under way when the program stopped (plan/SAFETY.md
 * §8).
 *
 * <p>Layout: segments {@code journal/<number>.journal}, in the format of {@link JournalFormat}. A
 * segment only grows. A new one is started by the first record of each session and after {@code
 * segmentLimit} bytes; nothing is ever added after a record whose writing failed or was cut short,
 * since what follows a damaged record cannot be read.
 *
 * <p>Every record is flushed before the call returns. The journal holds text of the Org files, and
 * no message ever does.
 */
final class Journal {
  /** The size from which a segment is no longer extended. */
  static final int SEGMENT_LIMIT = 1 << 20;

  private static final Pattern NAME = Pattern.compile("[0-9]{10}\\.journal");

  /** The result of {@link #begin}: {@link Started}, or why the workspace is read-only. */
  sealed interface Begun permits Started, ReadOnly {}

  /** The transaction is on record; its file may be replaced. */
  record Started(UUID transaction) implements Begun {}

  /**
   * A place where a segment cannot be read further. After a crash or a power loss, this is a record
   * that was being written, and nothing depended on it yet.
   *
   * @param segment the segment
   * @param offset where the unreadable part starts
   * @param length its size in bytes
   */
  record Damage(Path segment, int offset, int length) {}

  /**
   * A transaction read from the journal.
   *
   * @param begin how it started
   * @param completion how it ended; empty if that is not on record
   */
  record Transaction(Begin begin, Optional<JournalRecord> completion) {
    boolean committed() {
      return completion.orElse(null) instanceof Commit;
    }
  }

  /**
   * What the journal holds.
   *
   * @param transactions in the order they started
   * @param damage what could not be read
   */
  record History(List<Transaction> transactions, List<Damage> damage) {}

  private final SafetyDirectory directory;
  private final FileOps ops;
  private final Path root;
  private final InstantSource clock;
  private final int segmentLimit;
  private final SequencedMap<UUID, Begin> unfinished = new LinkedHashMap<>();
  private final Set<UUID> leftOpen = new HashSet<>();
  private final List<Damage> damage = new ArrayList<>();
  private long lastNumber;
  private Path segment;
  private int segmentSize;

  private Journal(SafetyDirectory directory, InstantSource clock, int segmentLimit) {
    this.directory = directory;
    this.ops = directory.ops();
    this.root = directory.resolve("journal");
    this.clock = clock;
    this.segmentLimit = segmentLimit;
  }

  /**
   * Opens the journal, created if needed, and reads it. If it cannot be read or written, the
   * directory says it is read-only.
   */
  static Journal open(SafetyDirectory directory, InstantSource clock) {
    return open(directory, clock, SEGMENT_LIMIT);
  }

  static Journal open(SafetyDirectory directory, InstantSource clock, int segmentLimit) {
    Journal journal = new Journal(directory, clock, segmentLimit);
    try {
      directory.ensure(journal.root);
      List<Path> segments = journal.segments();
      if (!segments.isEmpty()) {
        Path last = segments.getLast();
        journal.lastNumber = Long.parseLong(last.getFileName().toString().substring(0, 10));
        // What was read must not vanish later: the program may have stopped before it flushed.
        journal.ops.force(last);
        journal.ops.forceDirectory(journal.root);
      }
      directory.requireWritable(journal.root);
    } catch (FileOpsException e) {
      directory.refuse(ReadOnly.Part.JOURNAL, e.getMessage());
    }
    try {
      History history = journal.read();
      journal.damage.addAll(history.damage());
      for (Transaction transaction : history.transactions()) {
        if (transaction.completion().isEmpty()) {
          journal.unfinished.put(transaction.begin().transaction(), transaction.begin());
        }
      }
    } catch (FileOpsException e) {
      directory.refuse(ReadOnly.Part.JOURNAL, e.getMessage());
    }
    return journal;
  }

  /** The transactions without completion, in the order they started. */
  List<Begin> unfinished() {
    return List.copyOf(unfinished.values());
  }

  /** What could not be read when the journal was opened. */
  List<Damage> damage() {
    return List.copyOf(damage);
  }

  /** Reads the whole journal again. */
  History read() throws FileOpsException {
    SequencedMap<UUID, Begin> begins = new LinkedHashMap<>();
    Map<UUID, JournalRecord> completions = new LinkedHashMap<>();
    List<Damage> unreadable = new ArrayList<>();
    for (Path path : segments()) {
      byte[] bytes = ops.read(path);
      JournalFormat.Segment content = JournalFormat.decode(bytes);
      for (JournalRecord entry : content.records()) {
        if (entry instanceof Begin begin) {
          begins.putIfAbsent(begin.transaction(), begin);
        } else {
          completions.putIfAbsent(entry.transaction(), entry);
        }
      }
      content.damagedAt().ifPresent(at -> unreadable.add(new Damage(path, at, bytes.length - at)));
    }
    List<Transaction> transactions =
        begins.values().stream()
            .map(begin ->
                new Transaction(begin, Optional.ofNullable(completions.get(begin.transaction()))))
            .toList();
    return new History(transactions, List.copyOf(unreadable));
  }

  private List<Path> segments() throws FileOpsException {
    try {
      return ops.list(root).stream()
          .filter(path -> NAME.matcher(path.getFileName().toString()).matches())
          .toList();
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return List.of();
      }
      throw e;
    }
  }

  /**
   * Records that a file is about to be replaced. Needs the backup of its present content: no
   * backup, no write. If the result is not {@link Started}, the file must not be written.
   *
   * <p>If an earlier transaction of this file is still {@link #unfinished}, the {@link Recovery}
   * must have concluded on it, before the file was read: what the file shows may not be flushed,
   * and a new transaction must not start from a content that a power loss can take back. Without
   * such a conclusion, {@link Recovery.Finding.Undetermined} included, this call throws an {@link
   * IllegalStateException}.
   *
   * @param file absolute path with symbolic links resolved
   * @param after the content the file is meant to hold
   * @param inverse the edits that lead from {@code after} back to the backup; checked here
   */
  Begun begin(Path file, Backup backup, String operation, byte[] after, List<ByteEdit> inverse) {
    Begin begin =
        new Begin(
            UUID.randomUUID(),
            clock.instant(),
            operation,
            file,
            backup.fingerprint(),
            Fingerprint.of(after),
            inverse);
    if (directory.readOnly().isPresent()) {
      return directory.readOnly().get();
    }
    if (unfinished.values().stream()
        .anyMatch(
            earlier -> earlier.file().equals(file) && !leftOpen.contains(earlier.transaction()))) {
      throw new IllegalStateException("an earlier transaction is not settled: " + file);
    }
    if (!backup.isOf(file)) {
      throw new IllegalArgumentException("a backup of another file than " + file);
    }
    if (begin.contentBefore(after).isEmpty()) {
      throw new IllegalArgumentException("the inverse does not lead back to the backup of " + file);
    }
    Optional<ReadOnly> refused = append(begin);
    if (refused.isPresent()) {
      return refused.get();
    }
    unfinished.put(begin.transaction(), begin);
    return new Started(begin.transaction());
  }

  /**
   * Records that the file was replaced. To be called once this is confirmed, flushes included; when
   * it is not, the transaction is left without completion for the recovery. If a reason is
   * returned, the completion may not be on record and the workspace is read-only.
   */
  Optional<ReadOnly> commit(UUID transaction) {
    return complete(new Commit(transaction, clock.instant()));
  }

  /** Records that the file was not replaced. Same result as {@link #commit}. */
  Optional<ReadOnly> abort(UUID transaction) {
    return complete(new Abort(transaction, clock.instant()));
  }

  /**
   * Notes that a recovery has examined this transaction and leaves it open for the user, so that
   * its file can be written again. Holds for this session only; nothing is recorded.
   */
  void leaveOpen(UUID transaction) {
    leftOpen.add(transaction);
  }

  private Optional<ReadOnly> complete(JournalRecord completion) {
    if (!unfinished.containsKey(completion.transaction())) {
      throw new IllegalStateException("no such transaction under way");
    }
    Optional<ReadOnly> refused = append(completion);
    if (refused.isEmpty()) {
      unfinished.remove(completion.transaction());
    }
    return refused;
  }

  private Optional<ReadOnly> append(JournalRecord entry) {
    if (directory.readOnly().isPresent()) {
      return directory.readOnly();
    }
    byte[] bytes = JournalFormat.encode(entry);
    try {
      boolean started = segment == null || segmentSize >= segmentLimit;
      if (started) {
        segment = root.resolve(String.format(Locale.ROOT, "%010d.journal", ++lastNumber));
        segmentSize = 0;
        ops.create(segment);
      }
      ops.append(segment, bytes);
      ops.force(segment);
      if (started) {
        ops.forceDirectory(root);
      }
      segmentSize += bytes.length;
      return Optional.empty();
    } catch (FileOpsException e) {
      // Read-only from now on: nothing will follow what may be half a record.
      return Optional.of(directory.refuse(ReadOnly.Part.JOURNAL, e.getMessage()));
    }
  }
}
