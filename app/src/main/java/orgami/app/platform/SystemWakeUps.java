package orgami.app.platform;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import orgami.app.platform.NativeTrials.Verdict;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.WakeUpSource;

/**
 * The notifications of the system: those of macOS where they can be had, else those of Java, else
 * none, and then the regular look at the files is all there is (DEC-024). So it is on Windows,
 * where a folder that is watched keeps the user from renaming those above it. Each folder has a
 * thread of its own, which ends when the folder is closed or cannot be watched. The log says once
 * for each folder what became of it, without its name.
 */
public final class SystemWakeUps implements WakeUps {
  private static final Log LOG = Log.of(SystemWakeUps.class);

  /** The name of the threads. */
  static final String THREAD = "orgami-wake-ups";

  /** What makes the notifications, for the log. */
  private enum Mechanism {
    FSEVENTS,
    WATCH_SERVICE
  }

  private enum Obstacle {
    NOT_ON_THIS_SYSTEM,
    NO_FOLDER,
    NOT_STARTED,
    BROKEN,
    FOLDER_GONE
  }

  /** Makes a watch of a folder, given its real path. */
  interface Maker {
    FolderWatch make(Path root) throws IOException;
  }

  /**
   * What calls the system by the code of orgami.
   *
   * @param trials keep it from ending the application twice
   */
  record NativeMaker(NativeTrials trials, Maker maker) {}

  private final OperatingSystem system;
  private final Optional<NativeMaker> nativeMaker;
  private final Maker javaMaker;
  private final CompletableFuture<?> ready;

  /**
   * @param ready completes when folders may be watched; not before
   */
  SystemWakeUps(
      OperatingSystem system,
      Optional<NativeMaker> nativeMaker,
      Maker javaMaker,
      CompletionStage<?> ready) {
    this.system = system;
    this.nativeMaker = nativeMaker;
    this.javaMaker = javaMaker;
    this.ready = ready.toCompletableFuture();
  }

  /**
   * Returns those of the running system; nothing is called of it yet.
   *
   * @param shown completes when the window is there. The frameworks of macOS are loaded by then,
   *     and nothing here delays the first look at the files.
   */
  public static SystemWakeUps current(NativeTrials trials, CompletionStage<?> shown) {
    return new SystemWakeUps(
        OperatingSystem.current(),
        SystemPresence.isSupported(System::getProperty)
            ? Optional.of(new NativeMaker(trials, MacFileEvents::new))
            : Optional.empty(),
        JavaFolderWatch::new,
        shown);
  }

  /** Whether folders are ever watched on a system. */
  public static boolean areOn(OperatingSystem system) {
    return system != OperatingSystem.WINDOWS;
  }

  @Override
  public WakeUpSource source(boolean again) {
    return (root, wakeUp) -> {
      if (!areOn(system)) {
        LOG.info(
            "Changes of a folder are not noticed by {0}: {1}",
            LogValue.code(Mechanism.WATCH_SERVICE), LogValue.code(Obstacle.NOT_ON_THIS_SYSTEM));
        return Optional.empty();
      }
      Watching watching = new Watching(root, wakeUp, again);
      watching.thread.start();
      return Optional.of(watching::stop);
    };
  }

  /** One folder, from its opening to its end. */
  private final class Watching {
    private final Path root;
    private final Runnable wakeUp;
    private final boolean again;
    private final Thread thread =
        Thread.ofPlatform().daemon().name(THREAD).unstarted(this::untilStopped);

    // Guarded by this.
    private FolderWatch current;
    private boolean stopped;

    Watching(Path root, Runnable wakeUp, boolean again) {
      this.root = root;
      this.wakeUp = wakeUp;
      this.again = again;
    }

    private void untilStopped() {
      try {
        waitUntilReady();
        Path real;
        try {
          real = root.toRealPath();
        } catch (IOException e) {
          obstacle(Mechanism.WATCH_SERVICE, Obstacle.NO_FOLDER, e);
          return;
        }
        if (nativeMaker.isEmpty() || !byNative(nativeMaker.get(), real)) {
          follow(Mechanism.WATCH_SERVICE, javaMaker, real, () -> {});
        }
      } catch (InterruptedException e) {
        // Stopped.
      }
    }

    private void waitUntilReady() throws InterruptedException {
      try {
        ready.get();
      } catch (ExecutionException e) {
        // There is nothing to wait for any more.
      }
    }

    /** Returns whether nothing else has to be tried. */
    private boolean byNative(NativeMaker maker, Path real) throws InterruptedException {
      CompletableFuture<Verdict> verdict = new CompletableFuture<>();
      maker.trials().begin(NativePart.FILE_EVENTS, again, verdict::complete);
      try {
        // The log has it if the answer is no.
        if (verdict.get() != Verdict.TRY) {
          return false;
        }
      } catch (ExecutionException e) {
        return false;
      }
      Runnable survived = () -> maker.trials().end(NativePart.FILE_EVENTS);
      if (follow(Mechanism.FSEVENTS, maker.maker(), real, survived)) {
        return true;
      }
      // It failed in Java, and the application lives.
      survived.run();
      return false;
    }

    /**
     * Follows a folder until the end.
     *
     * @param survived to run after the first change that was noticed
     * @return whether it could; else something else may
     */
    private boolean follow(Mechanism mechanism, Maker maker, Path real, Runnable survived)
        throws InterruptedException {
      Obstacle ifFails = Obstacle.NOT_STARTED;
      try {
        FolderWatch watch = adopt(maker.make(real));
        watch.start();
        ifFails = Obstacle.BROKEN;
        LOG.info("Changes of a folder are noticed by {0}", LogValue.code(mechanism));
        // What has changed until now was not noticed.
        wakeUp.run();
        boolean first = true;
        while (watch.await()) {
          wakeUp.run();
          if (first) {
            survived.run();
            first = false;
          }
        }
        if (!isStopped()) {
          LOG.warning(
              "Changes of a folder are no longer noticed by {0}: {1}",
              LogValue.code(mechanism), LogValue.code(Obstacle.FOLDER_GONE));
        }
        return true;
      } catch (IOException | RuntimeException | LinkageError e) {
        if (isStopped()) {
          return true;
        }
        obstacle(mechanism, ifFails, e);
        return false;
      } finally {
        letGo();
      }
    }

    private void obstacle(Mechanism mechanism, Obstacle obstacle, Throwable failure) {
      LOG.warning(
          "Changes of a folder are not noticed by {0}: {1}, {2}",
          LogValue.code(mechanism), LogValue.code(obstacle), LogValue.type(failure));
    }

    private synchronized boolean isStopped() {
      return stopped;
    }

    /** Has a watch closed by {@link #stop} from now on. */
    private synchronized FolderWatch adopt(FolderWatch watch) throws InterruptedException {
      current = watch;
      if (stopped) {
        throw new InterruptedException();
      }
      return watch;
    }

    private void letGo() {
      FolderWatch old;
      synchronized (this) {
        old = current;
        current = null;
      }
      if (old != null) {
        try {
          old.close();
        } catch (RuntimeException e) {
          LOG.warning("A folder was not let go: {0}", LogValue.type(e));
        }
      }
    }

    /** Has let go of the folder when it returns. The thread ends soon after. */
    void stop() {
      synchronized (this) {
        stopped = true;
      }
      letGo();
      thread.interrupt();
    }
  }
}
