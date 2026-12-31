package orgami.engine.history;

import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import orgami.engine.git.Change;
import orgami.engine.git.Commit;
import orgami.engine.git.Content;
import orgami.engine.git.FileVersion;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.git.Uncommitted;
import orgami.engine.preferences.HistoryPreferences;
import orgami.orgcore.text.Utf8;
import orgami.store.BackupReader;
import orgami.store.Fingerprint;
import orgami.store.KeptBackup;
import orgami.store.StoredBackup;

/**
 * The versions of a file, newest first, found as they are asked for: the file as it is if it
 * differs from the last commit, the commits that changed it, through its renames, and the backups
 * of orgami. Looking writes nothing.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>The commits are in the order of git; a backup is before the first of them that is older.
 *   <li>A backup whose bytes are those of the file in one of these commits, wherever it is in the
 *       list, is not there. To know this of a backup, all the older commits have to be found, but
 *       no content of a commit is read: git says the identifier of each.
 *   <li>That identifier is of the bytes that git stores. Where it converts line ends or applies a
 *       filter, those of the file are others: a backup is then listed beside the commit that holds
 *       it. So is a backup that is gone or damaged, whose bytes nobody knows.
 *   <li>Two versions next to each other never have the same bytes, but for those with a name. The
 *       older one stays, which is where they came from, unless only the newer one has a name.
 *   <li>A commit with a name that did not change the file is a version too, the file as it was
 *       then, if it was there, when it was marked in orgami ({@link Commit#isMark}): somebody
 *       marked the whole repository. It takes the place of no other version and no other one takes
 *       its place. Any other commit that did not change the file is none, unless {@link
 *       Untouched#ALL_NAMED} asks for those with a name: in a repository that is kept by hand every
 *       commit has one.
 *   <li>A commit that deleted the file is no version.
 *   <li>A file outside a repository has its backups only.
 * </ul>
 *
 * <p>Nothing is read before the first {@link #next}. That method is for one thread at a time;
 * {@link #text} and {@link #close} are for any, at any time. Each may wait for git or the disk, so
 * none but {@link #close} belongs on the thread of the interface.
 */
public final class Timeline implements AutoCloseable {
  /** Whether there are commits to look for. */
  public enum Source {
    /** The file is in the working tree of a repository, though perhaps in no commit. */
    REPOSITORY,
    /** There are backups at most. */
    NO_REPOSITORY
  }

  /** Which commits are versions though they did not change the file. */
  public enum Untouched {
    /** Those with a name that were marked in orgami. */
    MARKS,
    /** All those with a name, whoever made them. */
    ALL_NAMED
  }

  /**
   * What the versions are told by.
   *
   * @param isMine whether the author of a commit, by name, is the user of this machine
   * @param isNamed whether the subject of a commit is the user's own words; empty if no version is
   *     named, and the commits that did not change the file are not looked at then
   * @param untouched which of the named ones are versions without a change of the file
   * @param preferences whether the backups are among the versions
   * @param clock says when "now" is
   */
  public record Settings(
      Predicate<String> isMine,
      Optional<Predicate<Commit>> isNamed,
      Untouched untouched,
      HistoryPreferences preferences,
      InstantSource clock) {
    public Settings {
      Objects.requireNonNull(isMine);
      Objects.requireNonNull(isNamed);
      Objects.requireNonNull(untouched);
      Objects.requireNonNull(preferences);
      Objects.requireNonNull(clock);
    }

    /** No version is named. */
    public Settings(Predicate<String> isMine, HistoryPreferences preferences, InstantSource clock) {
      this(isMine, Optional.empty(), Untouched.MARKS, preferences, clock);
    }

    /** Whether a commit is a version though it did not change the file. */
    private boolean stands(Commit commit) {
      return (untouched == Untouched.ALL_NAMED || commit.isMark())
          && isNamed.filter(named -> named.test(commit)).isPresent();
    }
  }

  private final Path file;
  private final Optional<Repository> repository;
  private final BackupReader vault;
  private final Settings settings;

  /**
   * A version, and what git calls its bytes.
   *
   * @param blob empty without a repository, and if the bytes cannot be read
   * @param mark whether it is there for its name alone
   */
  private record Found(Version version, Optional<String> blob, boolean mark) {
    /** Whether this one or the older one says nothing that the other does not. */
    boolean isOneWith(Found older) {
      boolean both =
          version.id() instanceof VersionId.Now
              || !(mark
                  || older.mark
                  || version.name().isPresent() && older.version.name().isPresent());
      return both && isLike(older);
    }

    /** Whether both are known to have the same bytes. */
    private boolean isLike(Found other) {
      return isSame(blob, other.blob) || isSame(version.content(), other.version.content());
    }

    private static <T> boolean isSame(Optional<T> one, Optional<T> other) {
      return one.isPresent() && one.equals(other);
    }
  }

  private boolean started;
  private volatile boolean closed;
  private volatile Optional<Listing<FileVersion>> listing = Optional.empty();
  private volatile Optional<byte[]> now = Optional.empty();
  private volatile boolean backupsUnreadable;

  /** The file as it is, until it is given. */
  private Optional<Found> present = Optional.empty();

  /** All the commits, down to the one of {@link #touch}; empty as long as none is looked for. */
  private volatile Optional<Listing<Commit>> all = Optional.empty();

  /** The next commit that changed the file, while those that stand before it are looked for. */
  private Optional<FileVersion> touch = Optional.empty();

  /** Those of {@link #all} that were seen, versions or not. */
  private final Set<String> passed = new HashSet<>();

  /** Those of them that are versions, though they were not known to have changed the file. */
  private final Set<String> marked = new HashSet<>();

  /** Those that were read and not yet given. */
  private final Deque<Found> commits = new ArrayDeque<>();

  /** Those that were not yet looked for among the commits. */
  private final Deque<Version> backups = new ArrayDeque<>();

  /** The blobs of the file in the commits that were read. */
  private final Set<String> committed = new HashSet<>();

  /** Found, but the next one may have the same bytes. */
  private Optional<Found> held = Optional.empty();

  private Timeline(
      Path file, Optional<Repository> repository, BackupReader vault, Settings settings) {
    this.file = file;
    this.repository = repository;
    this.vault = vault;
    this.settings = settings;
  }

  /**
   * Makes the timeline of a file. Runs no git.
   *
   * @param file absolute path; the file need not be there any more
   * @param repository the one whose working tree has the file, if there is one; it stays open when
   *     the timeline is closed. One that does not have the file counts for none.
   */
  public static Timeline of(
      Path file, Optional<Repository> repository, BackupReader vault, Settings settings) {
    // A link that git has is a file with a path in it: the versions are those of its target.
    Path real = vault.realPath(file);
    return new Timeline(
        real,
        repository.filter(one -> real.startsWith(one.top()) && !real.equals(one.top())),
        vault,
        settings);
  }

  public Source source() {
    return repository.isPresent() ? Source.REPOSITORY : Source.NO_REPOSITORY;
  }

  /**
   * Whether backups are missing from the list because the vault or the journal cannot be read.
   * Known after the first {@link #next}.
   */
  public boolean backupsUnreadable() {
    return backupsUnreadable;
  }

  /**
   * Gives the next versions, at most so many; fewer only at the end.
   *
   * @throws GitException as {@link Repository} says; {@code INTERRUPTED} if the timeline was closed
   *     meanwhile. The list cannot go on then: close it and make another one.
   */
  public List<Version> next(int count) throws GitException {
    requireOpen();
    if (!started) {
      started = true;
      start();
    }
    List<Version> found = new ArrayList<>();
    while (found.size() < count) {
      Optional<Found> one = held.isPresent() ? held : find();
      held = Optional.empty();
      if (one.isEmpty()) {
        break;
      }
      Found version = one.get();
      Optional<Found> older = find();
      while (older.isPresent() && version.isOneWith(older.get())) {
        version = one(version, older.get());
        older = find();
      }
      held = older;
      found.add(version.version());
    }
    return found;
  }

  /** Which of two neighbours with the same bytes stays. */
  private static Found one(Found newer, Found older) {
    boolean stays =
        newer.version().id() instanceof VersionId.Now
            ? older.version().id() instanceof VersionId.Backup
            : newer.version().name().isPresent() && older.version().name().isEmpty();
    return stays ? newer : older;
  }

  private void start() throws GitException {
    if (settings.preferences().backups()) {
      Optional<List<KeptBackup>> kept = vault.backups(file);
      backupsUnreadable = kept.isEmpty();
      kept.orElse(List.of()).forEach(backup -> backups.add(version(backup)));
    }
    if (repository.isEmpty()) {
      return;
    }
    Listing<FileVersion> versions = repository.get().versions(file);
    listing = Optional.of(versions);
    if (closed) {
      versions.close();
    }
    Optional<Uncommitted> state =
        Optional.ofNullable(repository.get().state(List.of(file)).files().get(file));
    Optional<FileVersion> last = versions.next();
    // A file that git ignores is in no commit, and git does not say that it differs.
    boolean differs = state.isPresent() || last.filter(FileVersion::exists).isEmpty();
    if (differs) {
      now = vault.read(file);
      present =
          now.map(bytes ->
              new Found(
                  new Version(
                      new VersionId.Now(),
                      settings.clock().instant(),
                      new Version.Origin.Now(),
                      Optional.empty(),
                      Optional.of(Fingerprint.of(bytes))),
                  blob(bytes),
                  false));
    }
    touch = last;
  }

  private static Version version(KeptBackup kept) {
    StoredBackup stored = kept.backup();
    return new Version(
        new VersionId.Backup(stored),
        kept.madeBy().map(write -> write.time()).orElse(stored.time()),
        kept.madeBy()
            .<Version.Origin>map(write -> new Version.Origin.OrgamiWrite(write.operation()))
            .orElseGet(Version.Origin.ChangedElsewhere::new),
        Optional.empty(),
        Optional.of(stored.fingerprint()));
  }

  /** The next one in order, though it may be like the one before. */
  private Optional<Found> find() throws GitException {
    if (present.isPresent()) {
      Optional<Found> version = present;
      present = Optional.empty();
      return version;
    }
    if (commits.isEmpty()) {
      readCommit();
    }
    while (!backups.isEmpty()) {
      Version backup = backups.peek();
      if (!commits.isEmpty() && !isBefore(commits.peek().version(), backup)) {
        break;
      }
      backups.remove();
      Optional<String> blob = blob(backup);
      if (blob.isEmpty() || !isCommitted(blob.get())) {
        return Optional.of(new Found(backup, blob, false));
      }
    }
    return Optional.ofNullable(commits.poll());
  }

  /** Git has whole seconds: a commit of the same second came after the write that it holds. */
  private static boolean isBefore(Version commit, Version backup) {
    Instant second = backup.instant().truncatedTo(ChronoUnit.SECONDS);
    return commit.instant().isBefore(second);
  }

  private Optional<String> blob(byte[] bytes) {
    return repository.map(git -> git.blobId(bytes));
  }

  private Optional<String> blob(Version backup) {
    return repository.isPresent() && backup.id() instanceof VersionId.Backup(StoredBackup stored)
        ? vault.read(stored).flatMap(this::blob)
        : Optional.empty();
  }

  private boolean isCommitted(String blob) throws GitException {
    boolean more = true;
    while (more && !committed.contains(blob)) {
      more = readCommit();
    }
    return committed.contains(blob);
  }

  /** Reads one more commit that has the file; false if there is none. */
  private boolean readCommit() throws GitException {
    while (listing.isPresent()) {
      requireOpen();
      if (touch.isEmpty()) {
        touch = listing.get().next();
      }
      if (touch.isEmpty()) {
        // The file was in none of the commits before.
        return false;
      }
      FileVersion next = touch.get();
      Optional<Commit> standing = standingBefore(next.commit().id());
      if (standing.isPresent()) {
        if (mark(standing.get(), next.change())) {
          return true;
        }
      } else {
        touch = Optional.empty();
        if (read(next)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * The next commit that is a version without a change of the file and that git has in its order
   * before one that changed it; empty once there is none.
   */
  private Optional<Commit> standingBefore(String id) throws GitException {
    if (settings.isNamed().isEmpty()) {
      return Optional.empty();
    }
    if (all.isEmpty()) {
      Listing<Commit> commits = repository.orElseThrow().commits(_ -> true);
      all = Optional.of(commits);
      if (closed) {
        commits.close();
      }
    }
    while (!passed.contains(id)) {
      Optional<Commit> commit = all.get().next();
      if (commit.isEmpty()) {
        break;
      }
      passed.add(commit.get().id());
      if (!commit.get().id().equals(id) && settings.stands(commit.get())) {
        return commit;
      }
    }
    return Optional.empty();
  }

  /**
   * Reads a commit that is there for its name.
   *
   * @param change the one before it in the history of the file, which says how the file was called
   * @return false if the file was not there
   */
  private boolean mark(Commit commit, Change change) throws GitException {
    List<String> paths = new ArrayList<>(List.of(change.path()));
    // It may be of another branch, where the file had its former name still.
    change.formerPath().ifPresent(paths::add);
    for (String path : paths) {
      Content content = repository.orElseThrow().content(commit.id(), path);
      if (!(content instanceof Content.Absent)) {
        Optional<String> blob =
            content instanceof Content.Found(byte[] bytes) ? blob(bytes) : Optional.empty();
        blob.ifPresent(committed::add);
        marked.add(commit.id());
        commits.add(new Found(version(commit, path), blob, true));
        return true;
      }
    }
    return false;
  }

  private boolean read(FileVersion one) {
    if (one.blob().isEmpty()) {
      // Deleted, or another repository has this place.
      return false;
    }
    committed.add(one.blob().get());
    if (marked.contains(one.commit().id())) {
      // Git had it in another order here.
      return false;
    }
    commits.add(new Found(version(one.commit(), one.path()), one.blob(), false));
    return true;
  }

  private Version version(Commit commit, String path) {
    String author = commit.author();
    return new Version(
        new VersionId.Commit(commit.id(), path),
        commit.instant(),
        settings.isMine().test(author)
            ? new Version.Origin.ThisMachine()
            : new Version.Origin.OtherAuthor(author),
        settings.isNamed().filter(named -> named.test(commit)).map(_ -> commit.subject()),
        Optional.empty());
  }

  /**
   * Reads the text of a version of this timeline, or says why there is none; {@code Absent} if a
   * backup is gone since.
   */
  public TextContent text(VersionId version) throws GitException {
    return switch (version) {
      case VersionId.Commit(String id, String path) ->
          repository
              .orElseThrow(() -> new IllegalArgumentException("a version of another timeline"))
              .text(id, path);
      case VersionId.Backup(StoredBackup stored) -> text(vault.read(stored));
      case VersionId.Now _ -> text(now);
    };
  }

  /**
   * Identifies the bytes of a version of this timeline. Reads them from git if it is a commit;
   * empty if there are too many of them to be read.
   */
  public Optional<Fingerprint> content(Version version) throws GitException {
    if (version.id() instanceof VersionId.Commit(String id, String path)) {
      Repository git =
          repository.orElseThrow(
              () -> new IllegalArgumentException("a version of another timeline"));
      return git.content(id, path) instanceof Content.Found(byte[] bytes)
          ? Optional.of(Fingerprint.of(bytes))
          : Optional.empty();
    }
    return version.content();
  }

  private static TextContent text(Optional<byte[]> content) {
    if (content.isEmpty()) {
      return new TextContent.Absent();
    }
    return switch (Utf8.decode(content.get())) {
      case Utf8.Decoded.Valid valid -> new TextContent.Found(valid.source());
      case Utf8.Decoded.Invalid invalid -> new TextContent.NotText(invalid.offset());
    };
  }

  private void requireOpen() throws GitException {
    if (closed) {
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
  }

  /** Ends the search, even while {@link #next} waits. The texts can still be read. */
  @Override
  public void close() {
    closed = true;
    listing.ifPresent(Listing::close);
    all.ifPresent(Listing::close);
  }
}
