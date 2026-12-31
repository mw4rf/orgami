package orgami.store;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.PairMember;
import orgami.store.JournalRecord.Relocation;
import orgami.store.Operation.Outcome;
import orgami.store.WriteCoordinator.RestoreRefusals;

/**
 * What is read out of the vault and the journal for the user, and the operation that puts a backup
 * back. Writes nothing: a restoration is planned here and made by the {@link Transactions}.
 */
final class Backups {
  private final FileOps ops;
  private final BackupVault vault;
  private final Journal journal;

  Backups(FileOps ops, BackupVault vault, Journal journal) {
    this.ops = ops;
    this.vault = vault;
    this.journal = journal;
  }

  /**
   * A backup and the writes around it.
   *
   * @param madeFor the write that came after it; empty if the journal has it no longer
   * @param madeBy the write that gave the file this content; empty if none on record did
   */
  private record Place(Backup backup, Optional<Begin> madeFor, Optional<Begin> madeBy) {
    StoredBackup stored() {
      return new StoredBackup(
          backup.location(), backup.time(), backup.fingerprint(), madeFor.map(Begin::operation));
    }
  }

  /**
   * Lists the backups of a file, the newest first.
   *
   * @param real the file with symbolic links resolved
   */
  List<StoredBackup> list(Path real) throws FileOpsException {
    return places(real).stream().map(Place::stored).toList();
  }

  /**
   * Lists what a file has held, the newest first, with the write that gave it each content. The
   * empty content that a creation starts with is not there: the file did not hold it.
   *
   * @param real the file with symbolic links resolved
   */
  List<KeptBackup> kept(Path real) throws FileOpsException {
    return places(real).stream()
        .filter(place -> place.madeFor().filter(Begin::creation).isEmpty())
        .map(place -> new KeptBackup(place.stored(), place.madeBy().map(Backups::withoutText)))
        .toList();
  }

  private List<Place> places(Path real) throws FileOpsException {
    List<Backup> backups = vault.list(real);
    if (backups.isEmpty()) {
      return List.of();
    }
    List<Journal.Transaction> writes =
        journal.read().transactions().stream()
            .filter(one -> {
              Begin begin = one.begin();
              return begin.file().equals(real)
                  || begin.relocation().filter(where -> where.to().equals(real)).isPresent();
            })
            .toList();
    List<Place> found = new ArrayList<>();
    // Both in order: each write made its backup and then its record, before the next one began.
    int later = writes.size();
    for (Backup backup : backups.reversed()) {
      int write = later - 1;
      while (write >= 0 && !isMadeFor(backup, writes.get(write).begin())) {
        write--;
      }
      Optional<Begin> madeFor = Optional.empty();
      List<Journal.Transaction> before;
      if (write >= 0) {
        madeFor = Optional.of(writes.get(write).begin());
        later = write;
        before = writes.subList(0, write);
      } else {
        before =
            writes.subList(0, later).stream()
                .filter(one -> !one.begin().time().isAfter(backup.time()))
                .toList();
      }
      found.add(new Place(backup, madeFor, maker(backup, before)));
    }
    return List.copyOf(found);
  }

  /**
   * The write that gave a file the content of a backup: the last one before it, if it left this
   * content. Another program has changed the file since if it did not. A file that only got another
   * place has its content from before.
   */
  private static Optional<Begin> maker(Backup backup, List<Journal.Transaction> before) {
    Optional<Begin> maker = Optional.empty();
    for (Journal.Transaction one : before.reversed()) {
      if (!isMade(one)) {
        continue;
      }
      Begin begin = one.begin();
      if (!begin.after().equals(backup.fingerprint())) {
        break;
      }
      maker = Optional.of(begin);
      if (begin.relocation().isEmpty()) {
        break;
      }
    }
    return maker;
  }

  /** Whether the file was replaced, or may have been without a confirmation. */
  private static boolean isMade(Journal.Transaction one) {
    return one.committed() || one.completion().isEmpty() && one.unconfirmed();
  }

  /**
   * Whether this may be the write of a backup. The content alone does not tell: a file may come
   * back to an earlier one, and a write that stopped after its backup is not on record. A write
   * that is older than the backup is another one.
   */
  private static boolean isMadeFor(Backup backup, Begin write) {
    return write.before().equals(backup.fingerprint()) && !write.time().isBefore(backup.time());
  }

  /**
   * Plans the change that gives a file the content of a backup.
   *
   * @param real the file with symbolic links resolved
   * @param seen what the file must hold; empty for whatever it holds
   */
  Outcome restore(Operation.Base base, Path real, StoredBackup wanted, Optional<Fingerprint> seen) {
    if (hasChanged(base, seen)) {
      return new Outcome.Refused(RestoreRefusals.CHANGED_SINCE);
    }
    byte[] content;
    try {
      // Looked for among those of this file: a request cannot name another file as a backup.
      // The place is enough: its name has the fingerprint, and the vault reads no other content.
      Optional<Backup> backup =
          vault.list(real).stream()
              .filter(one -> one.location().equals(wanted.location()))
              .findFirst();
      if (backup.isEmpty()) {
        return new Outcome.Refused(RestoreRefusals.BACKUP_GONE);
      }
      content = vault.read(backup.get());
    } catch (FileOpsException e) {
      return new Outcome.Refused(RestoreRefusals.BACKUP_UNREADABLE);
    }
    return replacement(base, content, RestoreRefusals.BACKUP_UNREADABLE);
  }

  /** Whether the file is not the one that it was when it was compared. */
  static boolean hasChanged(Operation.Base base, Optional<Fingerprint> seen) {
    return seen.isPresent() && !base.text().fingerprint().equals(seen);
  }

  /**
   * Plans the change that gives a whole file another content, wherever that comes from.
   *
   * @param unreadable the key of the refusal if the content is no text
   */
  static Outcome replacement(Operation.Base base, byte[] content, String unreadable) {
    if (!(Utf8.decode(content) instanceof Utf8.Decoded.Valid(SourceText source))) {
      return new Outcome.Refused(unreadable);
    }
    SourceText now = base.text().source();
    if (source.equals(now)) {
      return new Outcome.NoChange();
    }
    Document then = OrgParser.parse(source, base.text().settings());
    return new Outcome.Change(
        Restoration.plan(base.text().document(), then, List.of(changedLines(now, source))));
  }

  /** One edit from the first line that differs to the last one: whole lines, terminators too. */
  static TextEdit changedLines(SourceText now, SourceText then) {
    int shortest = Math.min(now.lineCount(), then.lineCount());
    int first = 0;
    while (first < shortest && line(now, first).equals(line(then, first))) {
      first++;
    }
    int last = 0;
    while (last < shortest - first
        && line(now, now.lineCount() - 1 - last).equals(line(then, then.lineCount() - 1 - last))) {
      last++;
    }
    return new TextEdit(
        start(now, first),
        start(now, now.lineCount() - last),
        then.text().substring(start(then, first), start(then, then.lineCount() - last)));
  }

  private static String line(SourceText text, int line) {
    return text.text(text.lineSpan(line));
  }

  private static int start(SourceText text, int line) {
    return line < text.lineCount() ? text.lineSpan(line).start() : text.length();
  }

  /** Returns what is known of a write; nothing if the journal does not have it. */
  Optional<WriteDetails> details(UUID transaction) throws FileOpsException {
    Optional<Begin> known = journal.read().find(transaction).map(Journal.Transaction::begin);
    if (known.isEmpty()) {
      return Optional.empty();
    }
    Begin begin = known.get();
    return Optional.of(
        new WriteDetails(
            begin.operation(),
            begin.file(),
            begin.time(),
            begin.before(),
            begin.after(),
            begin.creation(),
            contentAfter(begin).flatMap(after -> diff(begin, after))));
  }

  /**
   * Lists the writes that began at an instant or after it, in their order. One that was not
   * confirmed is among them, since its file may have been replaced.
   */
  List<JournaledWrite> writesSince(Instant since) throws FileOpsException {
    return journal.readBackTo(since).transactions().stream()
        .filter(Backups::isMade)
        .map(Journal.Transaction::begin)
        .filter(begin -> !begin.time().isBefore(since))
        .map(Backups::withoutText)
        .toList();
  }

  private static JournaledWrite withoutText(Begin begin) {
    return new JournaledWrite(
        begin.operation(),
        begin.file(),
        begin.relocation().map(Relocation::to).filter(to -> !to.equals(begin.file())),
        begin.time(),
        begin.pair().map(PairMember::pair));
  }

  /** Nobody keeps the content after a write as such: the file may have it, or the next backup. */
  private Optional<byte[]> contentAfter(Begin begin) {
    try {
      byte[] now = ops.read(begin.file());
      if (Fingerprint.of(now).equals(begin.after())) {
        return Optional.of(now);
      }
    } catch (FileOpsException e) {
      // The backups do not depend on the file.
    }
    try {
      Optional<Backup> backup = vault.find(begin.file(), begin.after());
      return backup.isEmpty() ? Optional.empty() : Optional.of(vault.read(backup.get()));
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  private static Optional<LineDiff> diff(Begin begin, byte[] after) {
    return begin
        .contentBefore(after)
        .flatMap(before ->
            Utf8.decode(before) instanceof Utf8.Decoded.Valid(SourceText old)
                    && Utf8.decode(after) instanceof Utf8.Decoded.Valid(SourceText now)
                ? Optional.of(LineDiff.between(old, now))
                : Optional.empty());
  }
}
