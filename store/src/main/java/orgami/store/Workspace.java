package orgami.store;

import java.nio.file.Path;
import java.util.Collection;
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
  private static final System.Logger LOG = System.getLogger(Workspace.class.getName());

  /** What the next pass must do beyond comparing files with what is known. */
  private static final class Request {
    /** Files to parse again even if they did not change. */
    final Set<Path> parse = new HashSet<>();

    /** Whether to read every file, to find a change that kept its size and time. */
    boolean verify;

    final CompletableFuture<WorkspaceSnapshot> done = new CompletableFuture<>();
  }

  private final WorkspaceSettings settings;
  private final WorkspaceScanner scanner;
  private final FileLoader loader;
  private final Executor executor;
  private final List<Consumer<WorkspaceSnapshot>> listeners = new CopyOnWriteArrayList<>();

  /** Written by the pass that runs, hence never by two threads at a time. */
  private volatile WorkspaceSnapshot current = WorkspaceSnapshot.EMPTY;

  private final Object lock = new Object();
  // Guarded by lock.
  private boolean running;
  private Request pending;

  Workspace(FileOps ops, WorkspaceSettings settings, SyntaxResolver resolver, Executor executor) {
    this.settings = settings;
    this.scanner = new WorkspaceScanner(ops, settings);
    this.loader = new FileLoader(ops, settings, resolver);
    this.executor = executor;
  }

  /** Describes a workspace on the file system of the machine. Nothing is read yet. */
  public static Workspace open(
      WorkspaceSettings settings, SyntaxResolver resolver, Executor executor) {
    return new Workspace(new RealFileOps(), settings, resolver, executor);
  }

  public WorkspaceSettings settings() {
    return settings;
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
    scan.files()
        .forEach((path, stat) -> {
          Optional<FileSnapshot> known = before.file(path);
          boolean parse = request.parse.contains(path);
          boolean unchanged = known.flatMap(FileSnapshot::stat).equals(Optional.of(stat));
          if (parse || request.verify || !unchanged) {
            Optional<FileSnapshot> reusable = parse ? Optional.empty() : known;
            loads.put(
                path, CompletableFuture.supplyAsync(() -> loader.load(path, reusable), executor));
          }
        });
    return CompletableFuture.allOf(loads.values().toArray(CompletableFuture<?>[]::new))
        .thenApply(ignored -> {
          Map<Path, LoadResult> results = new TreeMap<>();
          loads.forEach((path, load) -> results.put(path, load.join()));
          return publish(new WorkspaceSnapshot(merge(before, scan, results), scan.problems()));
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

  private WorkspaceSnapshot publish(WorkspaceSnapshot next) {
    WorkspaceSnapshot before = current;
    current = next;
    if (before == WorkspaceSnapshot.EMPTY || !next.showsSameAs(before)) {
      for (Consumer<WorkspaceSnapshot> listener : listeners) {
        try {
          listener.accept(next);
        } catch (RuntimeException e) {
          // Its message is not ours and may hold content.
          LOG.log(System.Logger.Level.ERROR, "a listener failed: " + e.getClass().getName());
        }
      }
    }
    return next;
  }
}
