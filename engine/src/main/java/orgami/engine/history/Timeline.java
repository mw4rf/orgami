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
 *       list, is not there. To know this of a backup, all the older commits have to be read.
 *   <li>Two versions next to each other never have the same bytes. The older one stays, which is
 *       where they came from, unless only the newer one has a name.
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

  /**
   * What the versions are told by.
   *
   * @param isMine whether the author of a commit, by name, is the user of this machine
   * @param isNamed whether the subject of a commit is the user's own words
   * @param preferences whether the backups are among the versions
   * @param clock says when "now" is
   */
  public record Settings(
      Predicate<String> isMine,
      Predicate<String> isNamed,
      HistoryPreferences preferences,
      InstantSource clock) {
    public Settings {
      Objects.requireNonNull(isMine);
      Objects.requireNonNull(isNamed);
      Objects.requireNonNull(preferences);
      Objects.requireNonNull(clock);
    }

    /** No version is named. */
    public Settings(Predicate<String> isMine, HistoryPreferences preferences, InstantSource clock) {
      this(isMine, _ -> false, preferences, clock);
    }
  }

  private final Path file;
  private final Optional<Repository> repository;
  private final BackupReader vault;
  private final Settings settings;

  private boolean started;
  private volatile boolean closed;
  private volatile Optional<Listing<FileVersion>> listing = Optional.empty();
  private volatile Optional<byte[]> now = Optional.empty();
  private volatile boolean backupsUnreadable;

  /** The file as it is, until it is given. */
  private Optional<Version> present = Optional.empty();

  /** Those that were read and not yet given. */
  private final Deque<Version> commits = new ArrayDeque<>();

  /** Those that were not yet looked for among the commits. */
  private final Deque<Version> backups = new ArrayDeque<>();

  /** What the file held in the commits that were read. */
  private final Set<Fingerprint> committed = new HashSet<>();

  /** Found, but the next one may have the same bytes. */
  private Optional<Version> held = Optional.empty();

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
      Optional<Version> one = held.isPresent() ? held : find();
      held = Optional.empty();
      if (one.isEmpty()) {
        break;
      }
      Version version = one.get();
      Optional<Version> older = find();
      while (older.isPresent() && version.isLike(older.get())) {
        version = one(version, older.get());
        older = find();
      }
      held = older;
      found.add(version);
    }
    return found;
  }

  /** Which of two neighbours with the same bytes stays. */
  private static Version one(Version newer, Version older) {
    boolean stays =
        newer.id() instanceof VersionId.Now
            ? older.id() instanceof VersionId.Backup
            : newer.name().isPresent() && older.name().isEmpty();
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
              new Version(
                  new VersionId.Now(),
                  settings.clock().instant(),
                  new Version.Origin.Now(),
                  Optional.empty(),
                  Optional.of(Fingerprint.of(bytes))));
    }
    if (last.isPresent()) {
      read(last.get());
    }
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
  private Optional<Version> find() throws GitException {
    if (present.isPresent()) {
      Optional<Version> version = present;
      present = Optional.empty();
      return version;
    }
    if (commits.isEmpty()) {
      readCommit();
    }
    while (!backups.isEmpty()) {
      Version backup = backups.peek();
      if (!commits.isEmpty() && !isBefore(commits.peek(), backup)) {
        break;
      }
      backups.remove();
      if (!isCommitted(backup)) {
        return Optional.of(backup);
      }
    }
    return Optional.ofNullable(commits.poll());
  }

  /** Git has whole seconds: a commit of the same second came after the write that it holds. */
  private static boolean isBefore(Version commit, Version backup) {
    Instant second = backup.instant().truncatedTo(ChronoUnit.SECONDS);
    return commit.instant().isBefore(second);
  }

  private boolean isCommitted(Version backup) throws GitException {
    Fingerprint content = backup.content().orElseThrow();
    boolean more = true;
    while (more && !committed.contains(content)) {
      more = readCommit();
    }
    return committed.contains(content);
  }

  /** Reads one more commit that has the file; false if there is none. */
  private boolean readCommit() throws GitException {
    while (listing.isPresent()) {
      Optional<FileVersion> next = listing.get().next();
      if (next.isEmpty()) {
        return false;
      }
      if (read(next.get())) {
        return true;
      }
    }
    return false;
  }

  private boolean read(FileVersion one) throws GitException {
    requireOpen();
    if (!one.exists()) {
      return false;
    }
    Optional<Fingerprint> content;
    switch (repository.orElseThrow().content(one.commit().id(), one.path())) {
      case Content.Found found -> content = Optional.of(Fingerprint.of(found.bytes()));
      case Content.TooLarge _ -> content = Optional.empty();
      case Content.Absent _ -> {
        // Another repository has this place.
        return false;
      }
    }
    content.ifPresent(committed::add);
    String author = one.commit().author();
    commits.add(
        new Version(
            new VersionId.Commit(one.commit().id(), one.path()),
            one.commit().instant(),
            settings.isMine().test(author)
                ? new Version.Origin.ThisMachine()
                : new Version.Origin.OtherAuthor(author),
            Optional.of(one.commit().subject()).filter(settings.isNamed()),
            content));
    return true;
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
  }
}
