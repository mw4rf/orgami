package orgami.app.history;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.git.Change;
import orgami.engine.git.Content;
import orgami.engine.git.FileVersion;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.DeletedNotes;
import orgami.engine.history.NotePlace;
import orgami.engine.history.PastSearch;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.sync.WorkspaceFiles;
import orgami.orgcore.text.Span;

/**
 * What git knows of the whole folder that is open: the notes that were deleted, and the versions
 * that have some words. The folder may have several roots, each in a repository of its own; one
 * that is in none counts for nothing.
 *
 * <p>Looking writes nothing, and what is found is in memory only. Every method but {@link #close}
 * waits for git, and is not for the JavaFX thread. After {@link #close}, which any thread may call,
 * they throw a {@link GitException} of the kind {@code INTERRUPTED}.
 */
final class FolderPast implements AutoCloseable {
  /** Why nothing is known of the folder. */
  enum Nothing {
    NO_GIT,
    NO_REPOSITORY,
    UNREADABLE
  }

  /**
   * The content of a file in a commit.
   *
   * @param top of the working tree of the repository that has the commit
   */
  record Place(Path top, NotePlace.InCommit version) {
    /** Without the names. */
    @Override
    public String toString() {
      return "Place[" + version + "]";
    }
  }

  /** A note that was deleted, and its last version. */
  record Deleted(DeletedNotes.DeletedNote note, Place last) {}

  /** A version that has the words. */
  record Hit(PastSearch.Found found, Place place) {
    /** The line of the first passage, in the text of the version. */
    Span span() {
      PastSearch.Passage first = found.passages().getFirst();
      return new Span(first.start(), first.start() + first.line().length());
    }
  }

  /**
   * A version that was read.
   *
   * @param bytes empty if it cannot be read, or is too large
   */
  record Read(TextContent text, Optional<byte[]> bytes) {}

  private final PastFolder folder;
  private final List<Repository> repositories = new ArrayList<>();
  private Optional<Nothing> nothing = Optional.empty();
  private boolean opened;
  private boolean closed;

  FolderPast(PastFolder folder) {
    this.folder = Objects.requireNonNull(folder);
  }

  /** Looks for the repositories; says why there is none. Every other method needs them. */
  Optional<Nothing> open() throws GitException {
    if (opened) {
      return nothing;
    }
    Optional<Nothing> why = Optional.of(Nothing.NO_REPOSITORY);
    for (Path root : folder.settings().roots()) {
      Path real = folder.access().vault().realPath(root);
      if (!Files.isDirectory(real)) {
        continue;
      }
      switch (Repository.find(folder.access().git(), real)) {
        case Repository.Search.Found(Repository found) -> take(found);
        case Repository.Search.None(Repository.Reason reason) -> {
          switch (reason) {
            case NO_GIT -> why = Optional.of(Nothing.NO_GIT);
            case UNREADABLE_ANSWER -> why = Optional.of(Nothing.UNREADABLE);
            case NOT_A_REPOSITORY, BARE -> {}
          }
        }
      }
    }
    opened = true;
    nothing = all().isEmpty() ? why : Optional.empty();
    return nothing;
  }

  private synchronized void take(Repository found) throws GitException {
    if (closed || repositories.stream().anyMatch(one -> one.top().equals(found.top()))) {
      found.close();
    } else {
      repositories.add(found);
    }
    requireOpen();
  }

  private synchronized List<Repository> all() throws GitException {
    requireOpen();
    return List.copyOf(repositories);
  }

  private synchronized void requireOpen() throws GitException {
    if (closed) {
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
  }

  private Repository at(Path top) throws GitException {
    return all().stream()
        .filter(one -> one.top().equals(top))
        .findFirst()
        .orElseThrow(() -> new GitException(GitException.Kind.UNREADABLE_ANSWER));
  }

  /** The notes that were deleted, the last one first. */
  List<Deleted> deleted() throws GitException {
    List<Deleted> notes = new ArrayList<>();
    for (Repository repository : all()) {
      for (DeletedNotes.DeletedNote note : DeletedNotes.of(repository, folder.settings())) {
        notes.add(new Deleted(note, new Place(repository.top(), note.last())));
      }
    }
    if (all().size() > 1) {
      notes.sort(Comparator.comparing((Deleted one) -> one.note().commit().instant()).reversed());
    }
    return notes;
  }

  /** Reads a version. */
  Read read(Place place) throws GitException {
    Repository repository = at(place.top());
    NotePlace.InCommit version = place.version();
    return new Read(
        repository.text(version.commit(), version.path()),
        repository.content(version.commit(), version.path()) instanceof Content.Found(byte[] bytes)
            ? Optional.of(bytes)
            : Optional.empty());
  }

  // --- The words ----------------------------------------------------------------

  /**
   * Starts looking for words in the versions.
   *
   * @throws IllegalArgumentException if the words are blank
   */
  Search search(String words, SearchPreferences letters, PastSearch.Limits limits)
      throws GitException {
    List<Source> sources = new ArrayList<>();
    try {
      for (Repository repository : all()) {
        sources.add(
            new Source(
                repository.top(),
                PastSearch.of(repository, words, letters, folder.settings(), limits)));
      }
    } catch (GitException | RuntimeException e) {
      sources.forEach(source -> source.search.close());
      throw e;
    }
    return new Search(sources, limits.results());
  }

  /** The search in one repository, and what it has found and not yet given. */
  private static final class Source {
    private final Path top;
    private final PastSearch search;
    private Optional<PastSearch.Found> head = Optional.empty();

    Source(Path top, PastSearch search) {
      this.top = top;
      this.search = search;
    }
  }

  /** The versions that have some words, the newest first over all the repositories. */
  static final class Search implements AutoCloseable {
    private final List<Source> sources;
    private final int most;
    private int given;

    private Search(List<Source> sources, int most) {
      this.sources = List.copyOf(sources);
      this.most = most;
    }

    /** Waits for the next one; empty at the end. For one thread at a time. */
    Optional<Hit> next() throws GitException {
      if (given == most) {
        return Optional.empty();
      }
      for (Source source : sources) {
        if (source.head.isEmpty()) {
          source.head = source.search.next();
        }
      }
      Optional<Source> newest =
          sources.stream()
              .filter(source -> source.head.isPresent())
              .max(Comparator.comparing(source -> source.head.get().commit().instant()));
      return newest.map(source -> {
        PastSearch.Found found = source.head.orElseThrow();
        source.head = Optional.empty();
        given++;
        return new Hit(found, new Place(source.top, found.version()));
      });
    }

    /** Why there may be more than was given; to be asked at the end. */
    Optional<Listing.Stop> stopped() {
      if (given == most) {
        return Optional.of(Listing.Stop.COUNT);
      }
      return sources.stream().flatMap(source -> source.search.stopped().stream()).findFirst();
    }

    /** Ends the git that is running. From any thread. */
    @Override
    public void close() {
      sources.forEach(source -> source.search.close());
    }
  }

  // --- Where a version is -------------------------------------------------------

  /** Finds the note that has a version that was found. */
  PastTarget target(Hit hit) throws GitException {
    Repository repository = at(hit.place().top());
    Optional<Path> file = present(repository, hit);
    if (file.isEmpty()) {
      return new PastTarget.Gone(hit);
    }
    NotePlace.InCommit version = hit.place().version();
    return new PastTarget.InNote(
        file.get(),
        listed(repository, file.get(), hit)
            .orElseGet(() -> new VersionId.Commit(version.commit(), version.path())),
        new Sight.Range(hit.span()));
  }

  /** The note as the workspace names it now. */
  private Optional<Path> present(Repository repository, Hit hit) throws GitException {
    Path file = hit.found().file();
    if (isThere(file)) {
      return Optional.of(file);
    }
    Optional<String> head = repository.head();
    if (head.isEmpty()) {
      return Optional.empty();
    }
    NotePlace.InCommit version = hit.place().version();
    WorkspaceFiles files =
        new WorkspaceFiles(repository.top(), repository.top(), folder.settings());
    return repository.changedBetween(version.commit(), head.get()).stream()
        .filter(change -> change.formerPath().equals(Optional.of(version.path())))
        .map(Change::path)
        .flatMap(path -> files.inWorkspace(path).stream())
        .filter(FolderPast::isThere)
        .findFirst();
  }

  private static boolean isThere(Path file) {
    return Files.exists(file, LinkOption.NOFOLLOW_LINKS);
  }

  /**
   * The version of the list of the note that has the content that was found. Words that were taken
   * out are in the commit before, which need not have changed the note: the list has then an older
   * one, with the same bytes. Of several like it in a row, the list has the oldest.
   */
  private Optional<VersionId> listed(Repository repository, Path file, Hit hit)
      throws GitException {
    Path real = folder.access().vault().realPath(file);
    NotePlace.InCommit place = hit.place().version();
    if (!real.startsWith(repository.top())
        || !(repository.content(place.commit(), place.path())
            instanceof Content.Found(byte[] bytes))) {
      return Optional.empty();
    }
    String blob = repository.blobId(bytes);
    Optional<VersionId> last = Optional.empty();
    boolean inRow = false;
    boolean reached = false;
    try (Listing<FileVersion> versions = repository.versions(real)) {
      for (Optional<FileVersion> next = versions.next(); next.isPresent(); next = versions.next()) {
        FileVersion one = next.get();
        reached |= one.commit().id().equals(hit.found().commit().id());
        if (one.blob().isEmpty()) {
          // Deleted: this is no version.
          continue;
        }
        if (one.blob().get().equals(blob)) {
          last = Optional.of(new VersionId.Commit(one.commit().id(), one.path()));
          inRow = true;
        } else if (inRow && reached && !isChange(one, hit)) {
          break;
        } else {
          inRow = false;
        }
      }
    }
    return last;
  }

  private static boolean isChange(FileVersion one, Hit hit) {
    return one.commit().id().equals(hit.found().commit().id());
  }

  /** Ends what is running. */
  @Override
  public synchronized void close() {
    closed = true;
    repositories.forEach(Repository::close);
    repositories.clear();
  }
}
