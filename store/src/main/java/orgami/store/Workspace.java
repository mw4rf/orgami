package orgami.store;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import orgami.store.FileLoader.LoadResult;
import orgami.store.WorkspaceScanner.Scan;

/**
 * The files of the configured roots, loaded and kept up to date on request.
 *
 * <p>All loading goes through passes, one at a time. A pass scans the roots, loads the files that
 * are new or differ from what is known, and publishes the result as one {@link WorkspaceSnapshot}.
 * What is requested while a pass runs is done by one pass after it, however many requests there
 * were. So a snapshot is never partial, and never replaced by an older one.
 *
 * <p>The {@link WriteCoordinator} adds what it has written at once, between passes or during one.
 *
 * <p>Nothing happens on the caller's thread. The executor belongs to the caller, who bounds it, for
 * each of its threads may hold a file in memory, and shuts it down. No task waits for another: one
 * thread is enough.
 *
 * <p>The futures complete with a snapshot whose pass began after the request, once the listeners
 * have been told. They fail only if the executor refuses a task or the application is defective;
 * whatever is wrong with a file is in its {@link FileSnapshot#readOnlyReasons}, and with a
 * directory in {@link WorkspaceSnapshot#problems}.
 */
public final class Workspace {
  private static final Log LOG = Log.of(Workspace.class);

  /** What the next pass must do beyond comparing files with what is known. */
  private static final class Request {
    /** Files to parse again even if they did not change. */
    final Set<Path> parse = new HashSet<>();

    /** Whether to read every file, to find a change that kept its size and time. */
    boolean verify;

    final CompletableFuture<WorkspaceSnapshot> done = new CompletableFuture<>();
  }

  private final FileOps ops;
  private final WorkspaceSettings settings;
  private final WorkspaceScanner scanner;
  private final FileLoader loader;
  private final Executor executor;
  private final List<Consumer<WorkspaceSnapshot>> listeners = new CopyOnWriteArrayList<>();
  private final List<Consumer<Progress>> progressListeners = new CopyOnWriteArrayList<>();

  /**
   * How far a pass is.
   *
   * @param read files that need not be waited for any more
   * @param total files that the pass loads, 1 or more
   */
  public record Progress(int read, int total) {}

  /** A snapshot that the listeners have not been told of. */
  private record News(
      WorkspaceSnapshot snapshot, boolean shown, CompletableFuture<WorkspaceSnapshot> told) {}

  /** Written under the lock. */
  private volatile WorkspaceSnapshot current = WorkspaceSnapshot.EMPTY;

  private final Object lock = new Object();
  // Guarded by lock.
  private boolean running;
  private Request pending;
  private final Deque<News> news = new ArrayDeque<>();
  private boolean telling;

  /** What was added since the pass that runs has begun: what it finds may be older. */
  private final Map<Path, FileSnapshot> addedDuringPass = new TreeMap<>();

  /** What has gone elsewhere since then: the pass may still have found it. */
  private final Set<Path> goneDuringPass = new HashSet<>();

  Workspace(FileOps ops, WorkspaceSettings settings, SyntaxResolver resolver, Executor executor) {
    this.ops = ops;
    this.settings = settings;
    this.scanner = new WorkspaceScanner(ops, settings);
    this.loader = new FileLoader(ops, settings, resolver);
    this.executor = executor;
  }

  /** Describes a workspace on the file system of the machine. Nothing is read yet. */
  public static Workspace open(
      WorkspaceSettings settings, SyntaxResolver resolver, Executor executor) {
    return new Workspace(OrderedFileOps.system(), settings, resolver, executor);
  }

  public WorkspaceSettings settings() {
    return settings;
  }

  FileOps ops() {
    return ops;
  }

  WorkspaceScanner scanner() {
    return scanner;
  }

  FileLoader loader() {
    return loader;
  }

  /** The last snapshot published; empty of files before the first pass has ended. */
  public WorkspaceSnapshot current() {
    return current;
  }

  /**
   * Calls the listener with each new snapshot, in order, on a thread of the executor. It is not
   * called when files were only rewritten with the same content.
   *
   * @return what to run to stop it
   */
  public Runnable addListener(Consumer<WorkspaceSnapshot> listener) {
    listeners.add(listener);
    return () -> listeners.remove(listener);
  }

  /**
   * Calls the listener as the files of a pass are loaded: once when their number is known, then
   * after each. It is called on several threads of the executor at a time, so the numbers may come
   * out of order; it must return at once. A pass that loads nothing says nothing.
   *
   * @return what to run to stop it
   */
  public Runnable addProgressListener(Consumer<Progress> listener) {
    progressListeners.add(listener);
    return () -> progressListeners.remove(listener);
  }

  /** Loads what is new or changed, forgets what is gone. The first call loads everything. */
  public CompletableFuture<WorkspaceSnapshot> refresh() {
    return request(Set.of(), false);
  }

  /** Does the same and parses these files again, for instance because their settings changed. */
  public CompletableFuture<WorkspaceSnapshot> reload(Collection<Path> files) {
    return request(files, false);
  }

  /** Does the same and compares the content of every file, instead of its size and time only. */
  public CompletableFuture<WorkspaceSnapshot> verify() {
    return request(Set.of(), true);
  }

  /**
   * Takes a file as the coordinator has just read it. It is in {@link #current} when this returns,
   * and the listeners are told on a thread of the executor. A pass finds the file unchanged, so it
   * is not loaded again; one that runs now does not replace it by what it read before.
   *
   * <p>Before the first pass nothing is added, since a snapshot is never partial.
   */
  void add(FileSnapshot file) {
    replace(List.of(), List.of(file));
  }

  /**
   * Takes files that the coordinator has just given another place, all at once: no snapshot has a
   * file twice, or not at all.
   *
   * @param gone the paths where nothing is any more
   * @param come the files as {@link #add} takes them
   */
  void replace(Collection<Path> gone, Collection<FileSnapshot> come) {
    synchronized (lock) {
      if (running) {
        goneDuringPass.addAll(gone);
        addedDuringPass.keySet().removeAll(gone);
        come.forEach(file -> {
          goneDuringPass.remove(file.path());
          addedDuringPass.put(file.path(), file);
        });
      }
      if (current == WorkspaceSnapshot.EMPTY) {
        return;
      }
      publish(current.with(gone, come));
    }
    try {
      executor.execute(() -> {
        tell();
        come.forEach(this::lookAgain);
      });
    } catch (RejectedExecutionException e) {
      tell();
    }
  }

  /**
   * Requests a pass if a file is no longer as it was added. The pass that its change has caused may
   * have ended, or read it, before it was added, and would not come again.
   */
  private void lookAgain(FileSnapshot added) {
    boolean same;
    try {
      same = Optional.of(ops.stat(added.realPath().orElse(added.path()))).equals(added.stat());
    } catch (FileOpsException e) {
      same = false;
    }
    if (!same) {
      refresh();
    }
  }

  private CompletableFuture<WorkspaceSnapshot> request(Collection<Path> parse, boolean verify) {
    Request request;
    synchronized (lock) {
      if (pending == null) {
        pending = new Request();
      }
      request = pending;
      request.parse.addAll(parse);
      request.verify |= verify;
    }
    // A copy: completing it must not complete the request of the others.
    CompletableFuture<WorkspaceSnapshot> answer = request.done.copy();
    startNext();
    return answer;
  }

  private void startNext() {
    Request request;
    synchronized (lock) {
      if (running || pending == null) {
        return;
      }
      request = pending;
      pending = null;
      running = true;
      addedDuringPass.clear();
      goneDuringPass.clear();
    }
    CompletableFuture<WorkspaceSnapshot> pass;
    try {
      pass =
          CompletableFuture.supplyAsync(scanner::scan, executor)
              .thenCompose(scan -> loadAndPublish(scan, request));
    } catch (RuntimeException e) {
      pass = CompletableFuture.failedFuture(e);
    }
    pass.whenComplete((snapshot, failure) -> {
      synchronized (lock) {
        running = false;
      }
      if (failure == null) {
        request.done.complete(snapshot);
      } else {
        request.done.completeExceptionally(failure);
      }
      startNext();
    });
  }

  private CompletableFuture<WorkspaceSnapshot> loadAndPublish(Scan scan, Request request) {
    WorkspaceSnapshot before = current;
    Map<Path, CompletableFuture<LoadResult>> loads = new TreeMap<>();
    List<Runnable> toLoad = new ArrayList<>();
    AtomicInteger read = new AtomicInteger();
    scan.files()
        .forEach((path, stat) -> {
          // On Windows, what is known may be of the same file before its letter case changed.
          Optional<FileSnapshot> known =
              before.file(path).filter(file -> FileNames.same(file.path(), path));
          boolean parse = request.parse.contains(path);
          boolean unchanged = known.flatMap(FileSnapshot::stat).equals(Optional.of(stat));
          if (parse || request.verify || !unchanged) {
            Optional<FileSnapshot> reusable = parse ? Optional.empty() : known;
            toLoad.add(() ->
                loads.put(
                    path,
                    CompletableFuture.supplyAsync(
                        () -> {
                          LoadResult result = loader.load(path, reusable);
                          tellProgress(new Progress(read.incrementAndGet(), toLoad.size()));
                          return result;
                        },
                        executor)));
          }
        });
    if (!toLoad.isEmpty()) {
      tellProgress(new Progress(0, toLoad.size()));
    }
    toLoad.forEach(Runnable::run);
    return CompletableFuture.allOf(loads.values().toArray(CompletableFuture<?>[]::new))
        .thenCompose(ignored -> {
          Map<Path, LoadResult> results = new TreeMap<>();
          loads.forEach((path, load) -> results.put(path, load.join()));
          WorkspaceSnapshot found =
              new WorkspaceSnapshot(merge(before, scan, results), scan.problems());
          CompletableFuture<WorkspaceSnapshot> told;
          synchronized (lock) {
            told = publish(found.with(goneDuringPass, addedDuringPass.values()));
            for (Path path : addedDuringPass.keySet()) {
              // It may have been parsed before the settings changed.
              if (request.parse.contains(path)) {
                pending = pending == null ? new Request() : pending;
                pending.parse.add(path);
              }
            }
          }
          tell();
          return told;
        });
  }

  private SortedMap<Path, FileSnapshot> merge(
      WorkspaceSnapshot before, Scan scan, Map<Path, LoadResult> results) {
    SortedMap<Path, FileSnapshot> files = new TreeMap<>();
    // Not found where the scan could not look does not mean gone.
    before
        .files()
        .forEach((path, known) -> {
          if (!scan.files().containsKey(path) && isUnderUnreadable(path, scan.problems())) {
            files.put(path, known);
          }
        });
    for (Path path : scan.files().keySet()) {
      switch (results.get(path)) {
        case null -> files.put(path, before.files().get(path));
        case LoadResult.Loaded loaded -> files.put(path, loaded.snapshot());
        case LoadResult.Missing missing -> {}
        // What is known is out of date, and still differs from the file: the next pass tries again.
        case LoadResult.Unstable unstable ->
            files.put(
                path,
                before
                    .file(path)
                    .orElseGet(() -> loader.unreadable(path, path + " keeps changing")));
      }
    }
    return files;
  }

  private static boolean isUnderUnreadable(Path path, List<ScanProblem> problems) {
    return problems.stream()
        .anyMatch(problem ->
            problem.kind() == ScanProblem.Kind.UNREADABLE && path.startsWith(problem.path()));
  }

  /** Makes a snapshot the current one. To be called under the lock, then {@link #tell}. */
  private CompletableFuture<WorkspaceSnapshot> publish(WorkspaceSnapshot next) {
    WorkspaceSnapshot before = current;
    current = next;
    News item =
        new News(
            next,
            before == WorkspaceSnapshot.EMPTY || !next.showsSameAs(before),
            new CompletableFuture<>());
    news.add(item);
    return item.told();
  }

  /**
   * Tells the listeners what they have not been told, in order. One thread does it at a time, for
   * the others too, and a listener that causes news does not hear them before the other listeners.
   */
  private void tell() {
    while (true) {
      News item;
      synchronized (lock) {
        if (telling || news.isEmpty()) {
          return;
        }
        telling = true;
        item = news.remove();
      }
      try {
        if (item.shown()) {
          listeners.forEach(listener -> tell(listener, item.snapshot()));
        }
      } finally {
        synchronized (lock) {
          telling = false;
        }
      }
      item.told().complete(item.snapshot());
    }
  }

  private void tellProgress(Progress progress) {
    progressListeners.forEach(listener -> tell(listener, progress));
  }

  private static <T> void tell(Consumer<T> listener, T news) {
    try {
      listener.accept(news);
    } catch (RuntimeException e) {
      // Its message is not ours and may hold content.
      LOG.error("a listener failed: {0}", LogValue.type(e));
    }
  }
}
