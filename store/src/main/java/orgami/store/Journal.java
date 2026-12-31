package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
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
import java.util.function.Supplier;
import java.util.regex.Pattern;
import orgami.store.JournalRecord.Abort;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.Commit;
import orgami.store.JournalRecord.PairMember;
import orgami.store.JournalRecord.PairSettled;
import orgami.store.JournalRecord.Relocation;
import orgami.store.JournalRecord.Unconfirmed;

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

  /**
   * The size beyond which old segments go even if the settings would keep them. A record holds the
   * replaced text of one change and little else, so this is a great many changes.
   */
  static final long MAX_BYTES = 64L << 20;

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
   * @param unconfirmed whether its file was replaced, or may have been, without confirmation; it
   *     may have a completion since
   */
  record Transaction(Begin begin, Optional<JournalRecord> completion, boolean unconfirmed) {
    boolean committed() {
      return completion.orElse(null) instanceof Commit;
    }
  }

  /**
   * What the journal holds.
   *
   * @param transactions in the order they started
   * @param damage what could not be read
   * @param settledPairs the pairs that the user has dealt with
   */
  record History(List<Transaction> transactions, List<Damage> damage, Set<UUID> settledPairs) {
    Optional<Transaction> find(UUID transaction) {
      return transactions.stream()
          .filter(one -> one.begin().transaction().equals(transaction))
          .findFirst();
    }

    /**
     * The first transaction of each pair of which the second is not committed, unless the user has
     * dealt with it: the text is in two files.
     */
    List<Begin> halfPairs() {
      Set<UUID> complete = new HashSet<>(settledPairs);
      for (Transaction one : transactions) {
        one.begin()
            .pair()
            .filter(member -> !member.first() && one.committed())
            .ifPresent(member -> complete.add(member.pair()));
      }
      return transactions.stream()
          .filter(Transaction::committed)
          .map(Transaction::begin)
          .filter(begin ->
              begin.pair().filter(PairMember::first).isPresent()
                  && !complete.contains(begin.pair().get().pair()))
          .toList();
    }
  }

  /**
   * What a removal of old segments did.
   *
   * @param removed how many segments were removed
   * @param failures why it stopped before the last that could go, if it did; paths only
   */
  record Pruned(int removed, List<String> failures) {}

  private final SafetyDirectory directory;
  private final FileOps ops;
  private final Path root;
  private final InstantSource clock;
  private final int segmentLimit;
  private final SequencedMap<UUID, Begin> unfinished = new LinkedHashMap<>();
  private final Set<UUID> leftOpen = new HashSet<>();
  private final List<Damage> damage = new ArrayList<>();
  private boolean cutShort;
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
    Path newest = null;
    try {
      directory.ensure(journal.root);
      List<Path> segments = journal.segments();
      if (!segments.isEmpty()) {
        Path last = segments.getLast();
        newest = last;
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
      // Damages are in the order of the segments.
      journal.cutShort =
          !history.damage().isEmpty() && history.damage().getLast().segment().equals(newest);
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

  /** The journal for {@link #read()} and {@link #readBackTo} only: nothing is created. */
  static Journal toRead(SafetyDirectory directory, InstantSource clock) {
    return new Journal(directory, clock, SEGMENT_LIMIT);
  }

  /** The transactions without completion, in the order they started. */
  List<Begin> unfinished() {
    return List.copyOf(unfinished.values());
  }

  /** What could not be read when the journal was opened. */
  List<Damage> damage() {
    return List.copyOf(damage);
  }

  /**
   * Whether the last thing that the session before has written could not be read: a transaction
   * that the journal does not have may then have been there.
   */
  boolean isCutShort() {
    return cutShort;
  }

  /** Reads the whole journal again. */
  History read() throws FileOpsException {
    return read(segments());
  }

  /**
   * Reads the newest segments, back to the first one that begins before an instant: they have every
   * transaction that started from then on, with its completion, and may have older ones.
   */
  History readBackTo(Instant since) throws FileOpsException {
    List<Path> segments = segments();
    int first = segments.size();
    boolean older = false;
    while (first > 0 && !older) {
      first--;
      List<JournalRecord> records = JournalFormat.decode(ops.read(segments.get(first))).records();
      older = !records.isEmpty() && records.getFirst().time().isBefore(since);
    }
    return read(segments.subList(first, segments.size()));
  }

  private History read(List<Path> segments) throws FileOpsException {
    SequencedMap<UUID, Begin> begins = new LinkedHashMap<>();
    Map<UUID, JournalRecord> completions = new LinkedHashMap<>();
    List<Damage> unreadable = new ArrayList<>();
    Set<UUID> unconfirmed = new HashSet<>();
    Set<UUID> settledPairs = new HashSet<>();
    for (Path path : segments) {
      byte[] bytes = ops.read(path);
      JournalFormat.Segment content = JournalFormat.decode(bytes);
      for (JournalRecord entry : content.records()) {
        switch (entry) {
          case Begin begin -> begins.putIfAbsent(begin.transaction(), begin);
          case Commit commit -> completions.putIfAbsent(commit.transaction(), commit);
          case Abort abort -> completions.putIfAbsent(abort.transaction(), abort);
          case Unconfirmed note -> unconfirmed.add(note.transaction());
          case PairSettled settled -> settledPairs.add(settled.transaction());
        }
      }
      content.damagedAt().ifPresent(at -> unreadable.add(new Damage(path, at, bytes.length - at)));
    }
    List<Transaction> transactions =
        begins.values().stream()
            .map(begin ->
                new Transaction(
                    begin,
                    Optional.ofNullable(completions.get(begin.transaction())),
                    unconfirmed.contains(begin.transaction())))
            .toList();
    return new History(transactions, List.copyOf(unreadable), Set.copyOf(settledPairs));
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
    return begin(
        file, backup, operation, after, inverse, false, Optional.empty(), UUID::randomUUID);
  }

  /**
   * Does the same for a creation, whose backup is that of an empty file, or for a member of a pair.
   *
   * @param identifiers gives that of the transaction, a new one each time it is asked
   */
  Begun begin(
      Path file,
      Backup backup,
      String operation,
      byte[] after,
      List<ByteEdit> inverse,
      boolean creation,
      Optional<PairMember> pair,
      Supplier<UUID> identifiers) {
    Begin begin =
        new Begin(
            identifiers.get(),
            clock.instant(),
            operation,
            file,
            backup.fingerprint(),
            Fingerprint.of(after),
            inverse,
            creation,
            pair);
    if (directory.readOnly().isPresent()) {
      return directory.readOnly().get();
    }
    requireSettled(file);
    if (!backup.isOf(file)) {
      throw new IllegalArgumentException("a backup of another file than " + file);
    }
    if (begin.contentBefore(after).isEmpty()) {
      throw new IllegalArgumentException("the inverse does not lead back to the backup of " + file);
    }
    return start(begin);
  }

  /**
   * Records that a file or a folder is about to get another place, with the conditions of {@link
   * #begin} for both places. A file needs a backup too: it is whole there, whatever a file system
   * makes of its names when power is lost.
   *
   * @param from absolute path with symbolic links resolved, as that of the relocation
   * @param backup empty for a folder only
   */
  Begun beginRelocation(
      Path from,
      Relocation relocation,
      Optional<Backup> backup,
      String operation,
      Supplier<UUID> identifiers) {
    if (relocation.what().isFolder() != backup.isEmpty()) {
      throw new IllegalArgumentException("a backup is needed for a file, and for nothing else");
    }
    if (backup.stream().anyMatch(one -> !one.isOf(from) && !one.isOf(relocation.to()))) {
      throw new IllegalArgumentException("a backup of another file than " + from);
    }
    if (directory.readOnly().isPresent()) {
      return directory.readOnly().get();
    }
    requireSettled(from);
    requireSettled(relocation.to());
    Fingerprint content =
        backup.map(Backup::fingerprint).orElseGet(() -> Fingerprint.of(new byte[0]));
    return start(
        new Begin(
            identifiers.get(),
            clock.instant(),
            operation,
            from,
            content,
            content,
            List.of(),
            false,
            Optional.empty(),
            Optional.of(relocation)));
  }

  /** Returns a place below a folder that a transaction concerns which is left open. */
  Optional<Path> leftOpenBelow(Path folder) {
    return unfinished.values().stream()
        .filter(begin -> leftOpen.contains(begin.transaction()))
        .flatMap(begin -> begin.places().stream())
        .filter(place -> place.startsWith(folder) && !place.equals(folder))
        .findFirst();
  }

  private void requireSettled(Path file) {
    if (unfinished.values().stream()
        .anyMatch(earlier -> earlier.concerns(file) && !leftOpen.contains(earlier.transaction()))) {
      throw new IllegalStateException("an earlier transaction is not settled: " + file);
    }
  }

  private Begun start(Begin begin) {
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
   * Records that the file was replaced, or may have been, without confirmation. The transaction
   * stays without completion. Same result as {@link #commit}.
   */
  Optional<ReadOnly> unconfirmed(UUID transaction) {
    return append(new Unconfirmed(transaction, clock.instant()));
  }

  /** Records that the user has dealt with a half-done pair. Same result as {@link #commit}. */
  Optional<ReadOnly> settlePair(UUID pair) {
    return append(new PairSettled(pair, clock.instant()));
  }

  /** Tells whether this transaction is without completion because the user has to see it. */
  boolean isLeftOpen(UUID transaction) {
    return leftOpen.contains(transaction);
  }

  /**
   * Notes that a recovery has examined this transaction and leaves it open for the user, so that
   * its file can be written again. Holds for this session only; nothing is recorded.
   */
  void leaveOpen(UUID transaction) {
    leftOpen.add(transaction);
  }

  /**
   * Removes the oldest segments: those whose records are all older than the limit, then as many as
   * needed for the journal not to exceed a size. It stops at the first segment that holds a
   * transaction without completion or a half-done pair, and the newest segment stays. So a
   * completion never goes before the transaction it completes: that one would look unfinished.
   */
  Pruned prune(Instant limit, long maxBytes) {
    int removed = 0;
    try {
      Set<UUID> needed = new HashSet<>(unfinished.keySet());
      read().halfPairs().forEach(begin -> needed.add(begin.transaction()));
      List<Path> segments = segments();
      long size = 0;
      for (Path path : segments) {
        size += ops.stat(path).size();
      }
      for (Path path : segments.subList(0, Math.max(0, segments.size() - 1))) {
        byte[] bytes = ops.read(path);
        List<JournalRecord> records = JournalFormat.decode(bytes).records();
        boolean old = records.stream().allMatch(entry -> entry.time().isBefore(limit));
        boolean free = records.stream().noneMatch(entry -> needed.contains(entry.transaction()));
        if (path.equals(segment) || !free || !(old || size > maxBytes)) {
          break;
        }
        ops.delete(path);
        // One at a time, so that they disappear in this order whatever happens to the machine.
        ops.forceDirectory(root);
        size -= bytes.length;
        removed++;
      }
      return new Pruned(removed, List.of());
    } catch (FileOpsException e) {
      return new Pruned(removed, List.of(e.getMessage()));
    }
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
