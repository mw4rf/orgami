package orgami.engine.history;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import orgami.engine.git.Change;
import orgami.engine.git.Commit;
import orgami.engine.git.CommitChanges;
import orgami.engine.git.FileVersion;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.EntryEvent.What;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/**
 * What happened to one entry, newest first, found while it is asked for.
 *
 * <p>Each version of the file is compared with the one that its commit started from, so that what
 * two branches did at the same time is told once and of the commit that did it. Of a merge only
 * what it has from none of its parents is told. The entry is followed as {@link EntryPairs} pairs
 * it. If it has an {@code ID}, it is followed into the file that it came from too, whether one
 * commit took it from there and put it here or two did.
 *
 * <p>{@link #next} waits for git and compares texts: it is for one thread at a time, and not for
 * that of the interface. {@link #close} may be called by any thread, and ends a {@code next} that
 * waits. The repository stays open.
 */
public final class EntryHistory implements AutoCloseable {
  /** Why there is no further event. */
  public enum End {
    /** The whole life of the entry was told. */
    COMPLETE,
    /** As many versions were looked at as was allowed; {@link EntryHistory#more} goes on. */
    MORE,
    /**
     * There may be an older past that cannot be told: a version is not text or is too large, git
     * lost the trace of the file, or looking for the identifier took too long.
     */
    INCOMPLETE
  }

  /** At most so many commits are looked at that have the identifier in another place. */
  private static final int MOST_MENTIONS = 1000;

  private static final Duration LONGEST_SEARCH = Duration.ofSeconds(30);

  /** At most so many branches are followed at once. */
  private static final int MOST_BRANCHES = 16;

  /** The entry in one version of a file. */
  private record Place(OrgFile file, int entry) {
    String text() {
      return file.document().source().text();
    }
  }

  /** The entry in the version that a commit started from. */
  private record Before(Place place, EntryPairs pairs) {}

  /** Where the entry was before it came into another file. */
  private record Origin(Place place, String commit, String path) {}

  private final Repository repository;
  private final OrgFile today;
  private final int entry;
  private final SettingsReader settings;

  private final Deque<EntryEvent> found = new ArrayDeque<>();

  /**
   * The versions that have the entry and are still to come, by their text: that of a commit is the
   * text that a commit after it started from.
   */
  private final LinkedHashMap<String, Place> awaited = new LinkedHashMap<>();

  /**
   * The names that git has for the contents of the versions told. With clocks that differ, git
   * gives the commit where two branches part before the last one of them, which awaits it in vain.
   */
  private final Set<String> passed = new HashSet<>();

  /** Of another file, the commit from which on its versions count. */
  private Optional<String> from = Optional.empty();

  private Optional<Listing<FileVersion>> versions = Optional.empty();

  /** The version that was read to know the name of the file. */
  private Optional<FileVersion> first = Optional.empty();

  private long left;
  private boolean cut;
  private Optional<End> end = Optional.empty();

  private final Set<Listing<?>> open = ConcurrentHashMap.newKeySet();
  private volatile boolean closed;

  private EntryHistory(
      Repository repository, OrgFile today, int entry, SettingsReader settings, int limit) {
    this.repository = repository;
    this.today = today;
    this.entry = entry;
    this.settings = settings;
    this.left = limit;
  }

  /**
   * Prepares the history of an entry; nothing is read before {@link #next}.
   *
   * @param today the file as it is now, which may not be saved; its path is one that the repository
   *     takes
   * @param entry its place in {@code Document.allEntries} of {@code today}
   * @param settings to read the former versions with
   * @param limit how many versions to look at, at least 1, before it stops with {@link End#MORE}
   * @throws IndexOutOfBoundsException if there is no such entry
   */
  public static EntryHistory of(
      Repository repository, OrgFile today, int entry, SettingsReader settings, int limit) {
    Objects.checkIndex(entry, today.document().allEntries().size());
    return new EntryHistory(repository, today, entry, settings, positive(limit));
  }

  private static int positive(int limit) {
    if (limit < 1) {
      throw new IllegalArgumentException("not a number of versions: " + limit);
    }
    return limit;
  }

  /**
   * Waits for the next event; empty at the end, and {@link #end} says why. What one commit did to
   * the entry comes one after the other. What is not committed comes first, without a commit.
   *
   * @throws GitException if git fails, or, as {@code INTERRUPTED}, if this was closed; there is
   *     nothing more then
   */
  public Optional<EntryEvent> next() throws GitException {
    checkOpen();
    try {
      while (found.isEmpty() && end.isEmpty()) {
        step();
        checkOpen();
      }
    } catch (GitException e) {
      end = Optional.of(End.INCOMPLETE);
      closeListings();
      throw e;
    }
    return Optional.ofNullable(found.pollFirst());
  }

  /** Why there is nothing more; empty while there may be. */
  public Optional<End> end() {
    return found.isEmpty() ? end : Optional.empty();
  }

  /**
   * After {@link End#MORE}, has {@link #next} go on where it stopped. Does nothing otherwise.
   *
   * @param limit how many further versions to look at, at least 1
   */
  public void more(int limit) {
    positive(limit);
    if (end.equals(Optional.of(End.MORE))) {
      left = limit;
      end = Optional.empty();
    }
  }

  /** Ends the git that runs. Does nothing the second time. */
  @Override
  public void close() {
    closed = true;
    closeListings();
  }

  private void closeListings() {
    open.forEach(Listing::close);
    open.clear();
  }

  private void checkOpen() throws GitException {
    if (closed) {
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
  }

  private <T> Listing<T> opened(Listing<T> listing) throws GitException {
    open.add(listing);
    if (closed) {
      listing.close();
    }
    checkOpen();
    return listing;
  }

  private void step() throws GitException {
    if (versions.isEmpty()) {
      begin();
    } else if (awaited.isEmpty()) {
      finish(cut ? End.INCOMPLETE : End.COMPLETE);
    } else if (left == 0) {
      end = Optional.of(End.MORE);
    } else {
      Optional<FileVersion> version = first.isPresent() ? first : versions.get().next();
      first = Optional.empty();
      if (version.isPresent()) {
        left--;
        look(version.get());
      } else {
        cut |= !awaited.keySet().stream().map(this::nameOf).allMatch(passed::contains);
        awaited.clear();
      }
    }
  }

  private String nameOf(String text) {
    return repository.blobId(text.getBytes(StandardCharsets.UTF_8));
  }

  private void finish(End reason) {
    end = Optional.of(reason);
    closeListings();
  }

  /** Compares what is now with the last commit. */
  private void begin() throws GitException {
    Optional<String> head = repository.head();
    walk(today.path());
    first = versions.orElseThrow().next();
    String path = first.map(FileVersion::path).orElseGet(this::nameOnDisk);
    compare(Optional.empty(), path, path, new Place(today, entry), head.stream().toList());
  }

  private void walk(Path file) throws GitException {
    closeListings();
    versions = Optional.of(opened(repository.versions(file)));
  }

  /** The path of a file that no commit has. */
  private String nameOnDisk() {
    Path file = repository.top().resolve(today.path()).normalize();
    try {
      file = file.toRealPath();
    } catch (IOException e) {
      // Not there: as it was given.
    }
    Path name =
        file.startsWith(repository.top()) ? repository.top().relativize(file) : file.getFileName();
    return StreamSupport.stream(name.spliterator(), false)
        .map(Path::toString)
        .collect(Collectors.joining("/"));
  }

  private void look(FileVersion version) throws GitException {
    Commit commit = version.commit();
    if (!version.exists()
        || !(repository.text(commit.id(), version.path())
            instanceof TextContent.Found(SourceText source))) {
      return;
    }
    // Any other version is of a branch that did not have the entry, or that a merge left out.
    Optional<Place> place = Optional.ofNullable(awaited.get(source.text()));
    if (place.isEmpty()) {
      return;
    }
    if (from.isPresent()) {
      // The same text may have been there again after the entry had left.
      if (!isBefore(commit.id(), from.get())) {
        return;
      }
      from = Optional.empty();
    }
    awaited.remove(source.text());
    passed.add(nameOf(source.text()));
    compare(
        Optional.of(commit),
        version.path(),
        version.change().formerPath().orElse(version.path()),
        place.get(),
        commit.parents());
  }

  /** Whether a commit is another one or among those that led to it. */
  private boolean isBefore(String commit, String other) throws GitException {
    return commit.equals(other)
        || repository.commonAncestor(commit, other).equals(Optional.of(commit));
  }

  private void await(Place place) {
    awaited.put(place.text(), place);
    if (awaited.size() > MOST_BRANCHES) {
      awaited.pollFirstEntry();
      cut = true;
    }
  }

  /**
   * Tells what a commit did to the entry, and has the walk go on with what it was before.
   *
   * @param commit empty for now
   * @param formerPath the path of the file in the parents
   */
  private void compare(
      Optional<Commit> commit, String path, String formerPath, Place now, List<String> parents)
      throws GitException {
    List<Before> befores = new ArrayList<>();
    boolean unreadable = false;
    for (String parent : parents) {
      switch (repository.text(parent, formerPath)) {
        case TextContent.Found(SourceText source) -> {
          if (source.text().equals(now.text())) {
            await(now);
            return;
          }
          OrgFile file = settings.read(repository.file(formerPath), source);
          EntryPairs pairs = EntryPairs.between(file.document(), now.file().document());
          pairs
              .earlierOf(now.entry())
              .ifPresent(old -> befores.add(new Before(new Place(file, old), pairs)));
        }
        case TextContent.Absent _ -> {}
        case TextContent.NotText _, TextContent.TooLarge _ -> unreadable = true;
      }
    }
    cut |= unreadable;
    Optional<String> id = id(now);
    if (!befores.isEmpty()) {
      // An identifier that is new here may be that of an entry that took the place of another.
      boolean sure = id.isEmpty() || befores.stream().anyMatch(old -> id(old.place()).equals(id));
      Optional<Origin> origin =
          sure ? Optional.empty() : changedWith(commit, formerPath, parents, id.get());
      if (origin.isEmpty()) {
        befores.forEach(before -> await(before.place()));
        tell(commit, path, Optional.empty(), facts(now, befores));
        return;
      }
      cameFrom(commit, path, now, origin.get());
    } else if (!unreadable) {
      Optional<Origin> origin =
          id.isEmpty() ? Optional.empty() : origin(commit, formerPath, parents, id.get());
      if (origin.isPresent()) {
        cameFrom(commit, path, now, origin.get());
      } else {
        found.add(new EntryEvent(commit, path, new What.Made()));
      }
    }
  }

  /** What is told of a version against all those that it was made from. */
  private static List<EntryFact> facts(Place now, List<Before> befores) {
    List<EntryFact> facts = facts(now, befores.getFirst().pairs());
    for (Before other : befores.subList(1, befores.size())) {
      Set<Object> kinds =
          facts(now, other.pairs()).stream().map(EntryHistory::kind).collect(Collectors.toSet());
      facts = facts.stream().filter(fact -> kinds.contains(kind(fact))).toList();
    }
    return facts;
  }

  private static List<EntryFact> facts(Place now, EntryPairs pairs) {
    return new EntryComparison(pairs, new Moves(pairs)).facts(now.entry());
  }

  private static Object kind(EntryFact fact) {
    return fact instanceof EntryFact.Planned planned ? planned.which() : fact.getClass();
  }

  /**
   * @param move told first, in place of a move within the file
   */
  private void tell(
      Optional<Commit> commit, String path, Optional<What.Moved> move, List<EntryFact> facts) {
    move.ifPresent(what -> found.add(new EntryEvent(commit, path, what)));
    for (EntryFact fact : facts) {
      if (What.Changed.isTold(fact)) {
        found.add(new EntryEvent(commit, path, new What.Changed(fact)));
      } else if (move.isEmpty() && fact instanceof EntryFact.Moved(var above, var below)) {
        found.add(new EntryEvent(commit, path, new What.Moved(Optional.empty(), above, below)));
      }
    }
  }

  // The file that the entry came from

  private void cameFrom(Optional<Commit> commit, String path, Place now, Origin origin)
      throws GitException {
    Place old = origin.place();
    EntryPairs pairs = EntryPairs.between(old.file().document(), now.file().document());
    boolean paired = pairs.earlierOf(now.entry()).equals(OptionalInt.of(old.entry()));
    What.Moved move =
        new What.Moved(
            Optional.of(origin.path()),
            pairs.earlierSide().pathAbove(old.entry()),
            pairs.laterSide().pathAbove(now.entry()));
    tell(commit, path, Optional.of(move), paired ? facts(now, pairs) : List.of());
    awaited.clear();
    passed.clear();
    await(old);
    from = Optional.of(origin.commit());
    first = Optional.empty();
    walk(repository.file(origin.path()));
  }

  private Optional<Origin> origin(
      Optional<Commit> commit, String formerPath, List<String> parents, String id)
      throws GitException {
    Optional<Origin> together = changedWith(commit, formerPath, parents, id);
    return together.isPresent() ? together : mentioned(formerPath, parents, id);
  }

  /** Looks in the files that the same commit changed, as they were before it. */
  private Optional<Origin> changedWith(
      Optional<Commit> commit, String formerPath, List<String> parents, String id)
      throws GitException {
    if (commit.isEmpty()) {
      return Optional.empty();
    }
    for (String parent : parents) {
      List<Change> changes =
          commit.get().isMerge()
              ? repository.changedBetween(parent, commit.get().id())
              : repository.changed(commit.get().id());
      for (Change change : changes) {
        String path = change.formerPath().orElse(change.path());
        if (change.kind() != Change.Kind.ADDED && !path.equals(formerPath)) {
          Optional<Origin> origin = at(parent, path, id);
          if (origin.isPresent()) {
            return origin;
          }
        }
      }
    }
    return Optional.empty();
  }

  /**
   * Looks for the commits that have the identifier in another file. The entry came from the file
   * that still has it, to be taken away by a later commit, or else from the one that it was taken
   * from last. That none still has it is known only when all were looked at.
   */
  private Optional<Origin> mentioned(String formerPath, List<String> parents, String id)
      throws GitException {
    Set<String> looked = new HashSet<>();
    looked.add(formerPath);
    Optional<Origin> gone = Optional.empty();
    try (Listing<CommitChanges> mentions =
        opened(
            repository.mentions(
                id, Repository.Letters.EXACT, Optional.empty(), MOST_MENTIONS, LONGEST_SEARCH))) {
      for (Optional<CommitChanges> one = mentions.next(); one.isPresent(); one = mentions.next()) {
        for (Change change : one.get().changes()) {
          String path = change.formerPath().orElse(change.path());
          for (String name : List.of(change.path(), path)) {
            Optional<Origin> still =
                looked.add(name) ? atOneOf(parents, name, id) : Optional.empty();
            if (still.isPresent()) {
              return still;
            }
          }
          if (gone.isEmpty() && change.kind() != Change.Kind.ADDED && !path.equals(formerPath)) {
            gone = takenBy(one.get().commit(), path, parents, id);
          }
        }
      }
      cut |= gone.isEmpty() && mentions.stopped().isPresent();
    }
    return gone;
  }

  private Optional<Origin> atOneOf(List<String> commits, String path, String id)
      throws GitException {
    for (String commit : commits) {
      Optional<Origin> origin = at(commit, path, id);
      if (origin.isPresent()) {
        return origin;
      }
    }
    return Optional.empty();
  }

  /** The entry in a file just before a commit, if that one is before those given. */
  private Optional<Origin> takenBy(Commit commit, String path, List<String> parents, String id)
      throws GitException {
    for (String before : commit.parents()) {
      Optional<Origin> origin = at(before, path, id);
      if (origin.isPresent()) {
        for (String parent : parents) {
          if (isBefore(commit.id(), parent)) {
            return origin;
          }
        }
      }
    }
    return Optional.empty();
  }

  /** The entry with an identifier in a file of a commit. */
  private Optional<Origin> at(String commit, String path, String id) throws GitException {
    checkOpen();
    if (!(repository.text(commit, path) instanceof TextContent.Found(SourceText source))
        || !source.text().contains(id)) {
      return Optional.empty();
    }
    OrgFile file = settings.read(repository.file(path), source);
    Side side = new Side(file.document());
    for (int i = 0; i < side.count(); i++) {
      if (side.id(i).equals(Optional.of(id))) {
        return Optional.of(new Origin(new Place(file, i), commit, path));
      }
    }
    return Optional.empty();
  }

  private static Optional<String> id(Place place) {
    // Git cannot be asked for a text with this character.
    return new Side(place.file().document()).id(place.entry()).filter(id -> id.indexOf('\0') < 0);
  }

  /** Describes the state only. */
  @Override
  public String toString() {
    return "EntryHistory[" + end.map(End::name).orElse("going on") + "]";
  }
}
