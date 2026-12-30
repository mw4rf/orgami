package orgami.app.platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.StateDocument;
import orgami.store.ApplicationFile;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Keeps a part that ended the application from ending it again at the next start. Native code can
 * end the process without a word to Java. So a record is in the directory of the application before
 * the first native call of a part, and goes once the part has survived its first use. A start that
 * finds the record does not call the part, until the user asks for it or the application has
 * another version.
 *
 * <p>One file for each part, with the name of the part and the version. What is asked for is done
 * in order on a thread of its own, so any thread may ask.
 */
public final class NativeTrials implements AutoCloseable {
  private static final Log LOG = Log.of(NativeTrials.class);
  private static final PreferencePath PART = PreferencePath.of("trial", "part");
  private static final PreferencePath VERSION = PreferencePath.of("trial", "version");
  private static final Duration LONGEST_END = Duration.ofSeconds(2);

  /** What the file holds while there is no record. Whatever else it holds is one. */
  private static final byte[] NO_RECORD =
      "# No trial is under way.\n".getBytes(StandardCharsets.UTF_8);

  /** Whether a part may be called. */
  public enum Verdict {
    /** It may: the record is on disk. */
    TRY,
    /** The last trial has not ended, or nobody can tell. */
    ENDED_THE_APPLICATION,
    /** The record could not be written. */
    NOT_RECORDED
  }

  private final Path directory;
  private final String version;
  private final ExecutorService thread =
      Executors.newSingleThreadExecutor(
          work -> Thread.ofPlatform().daemon().name("orgami-trials").unstarted(work));

  /**
   * Those with a record of this process. On the thread only, and after its end in {@link #close}.
   */
  private final Set<NativePart> recorded = EnumSet.noneOf(NativePart.class);

  /** Those that have not come back from a call. */
  private final Set<NativePart> inside = ConcurrentHashMap.newKeySet();

  /**
   * @param directory that of the application
   * @param version of the application; another one may try again what failed
   */
  public NativeTrials(Path directory, String version) {
    this.directory = directory;
    this.version = version;
  }

  /**
   * Begins the trial of a part.
   *
   * @param again whether the user wants it in spite of a record
   * @param then takes the answer, on the thread of this object; nothing native is called before
   */
  public void begin(NativePart part, boolean again, Consumer<Verdict> then) {
    submit(() -> then.accept(begin(part, again)));
  }

  /** Runs native calls of a part. One that does not come back keeps the record. */
  public void call(NativePart part, Runnable calls) {
    ask(
        part,
        () -> {
          calls.run();
          return null;
        });
  }

  /** Does the same for calls that answer something. */
  public <T> T ask(NativePart part, Supplier<T> calls) {
    inside.add(part);
    try {
      return calls.get();
    } finally {
      inside.remove(part);
    }
  }

  /** Ends the trial that this process has begun, if there is one: the part has survived. */
  public void end(NativePart part) {
    submit(() -> clear(part));
  }

  /**
   * Ends every trial when the process ends in order, which a death in native code does not. The
   * record of a part that has not come back stays.
   */
  @Override
  public void close() {
    thread.shutdown();
    try {
      if (thread.awaitTermination(LONGEST_END.toMillis(), TimeUnit.MILLISECONDS)) {
        Set.copyOf(recorded).stream().filter(part -> !inside.contains(part)).forEach(this::clear);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void submit(Runnable work) {
    try {
      thread.execute(work);
    } catch (RejectedExecutionException e) {
      // The process ends: nothing begins any more, and close() ends the rest.
    }
  }

  private ApplicationFile file(NativePart part) {
    return new ApplicationFile(directory.resolve("trial-" + part.word() + ".toml"));
  }

  private Verdict begin(NativePart part, boolean again) {
    ApplicationFile file = file(part);
    Optional<byte[]> before;
    try {
      before = file.read();
    } catch (IOException e) {
      LOG.warning("The trial of {0} was not read: {1}", LogValue.code(part), LogValue.type(e));
      return again ? Verdict.NOT_RECORDED : Verdict.ENDED_THE_APPLICATION;
    }
    if (!again && !recorded.contains(part) && before.filter(this::blocks).isPresent()) {
      LOG.warning("The last trial of {0} did not end", LogValue.code(part));
      return Verdict.ENDED_THE_APPLICATION;
    }
    try {
      file.write(record(part), before);
      recorded.add(part);
      return Verdict.TRY;
    } catch (IOException e) {
      LOG.warning("The trial of {0} was not recorded: {1}", LogValue.code(part), LogValue.type(e));
      return Verdict.NOT_RECORDED;
    }
  }

  /** Whether a file is the record of this version, or one that cannot be understood. */
  private boolean blocks(byte[] content) {
    return !Arrays.equals(content, NO_RECORD)
        && StateDocument.parse(new String(content, StandardCharsets.UTF_8))
            .flatMap(document -> document.value(VERSION))
            .filter(String.class::isInstance)
            .filter(tried -> !tried.equals(version))
            .isEmpty();
  }

  private byte[] record(NativePart part) {
    return StateDocument.EMPTY
        .with(PART, part.word())
        .with(VERSION, version)
        .text()
        .getBytes(StandardCharsets.UTF_8);
  }

  private void clear(NativePart part) {
    if (!recorded.remove(part)) {
      return;
    }
    try {
      ApplicationFile file = file(part);
      file.write(NO_RECORD, file.read());
    } catch (IOException e) {
      // The next start asks the user, though nothing went wrong.
      LOG.warning("The trial of {0} was not ended: {1}", LogValue.code(part), LogValue.type(e));
    }
  }
}
