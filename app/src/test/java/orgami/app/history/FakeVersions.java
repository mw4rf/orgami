package orgami.app.history;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import orgami.engine.git.GitException;
import orgami.engine.git.TextContent;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.preferences.HistoryPreferences;
import orgami.orgcore.text.SourceText;

/** Versions that no repository has, which come when a test wants them. */
final class FakeVersions implements VersionSource.Finder {
  static final Instant LAST = Instant.parse("2026-12-12T13:32:00Z");

  final List<Version> versions = new ArrayList<>();
  final Map<VersionId, TextContent> texts = new HashMap<>();

  /** The names of the threads that read. */
  final List<String> threads = new CopyOnWriteArrayList<>();

  final AtomicInteger open = new AtomicInteger();
  final AtomicInteger made = new AtomicInteger();

  volatile Optional<VersionSource.Limit> limit = Optional.empty();
  volatile boolean inRepository = true;

  /** Thrown by the next question about the list; null for none. */
  volatile GitException.Kind broken;

  volatile boolean textBroken;

  /** Held before the list grows beyond this many versions, until the latch is let go. */
  volatile int heldAfter = Integer.MAX_VALUE;

  volatile CountDownLatch held = new CountDownLatch(0);
  volatile CountDownLatch textHeld = new CountDownLatch(0);

  static Version version(int number, Instant instant, Version.Origin origin) {
    return new Version(
        new VersionId.Commit("%040x".formatted(number), "a.org"),
        instant,
        origin,
        Optional.empty(),
        Optional.empty());
  }

  /** Adds an older version, some hours before the last one. */
  FakeVersions older(Version.Origin origin, String text) {
    int number = versions.size();
    Version version = version(number + 1, LAST.minus(Duration.ofHours(7L * number)), origin);
    versions.add(version);
    texts.put(version.id(), new TextContent.Found(SourceText.of(text)));
    return this;
  }

  static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  @Override
  public VersionSource of(Path note, HistoryPreferences preferences) {
    threads.add(Thread.currentThread().getName());
    made.incrementAndGet();
    open.incrementAndGet();
    List<Version> all = List.copyOf(versions);
    return new VersionSource() {
      private int next;
      private boolean closed;

      @Override
      public boolean isInRepository() {
        return inRepository;
      }

      @Override
      public Optional<Limit> limit() {
        return limit;
      }

      @Override
      public List<Version> next(int most) throws GitException {
        threads.add(Thread.currentThread().getName());
        if (next >= heldAfter) {
          await(held);
        }
        if (broken != null) {
          throw new GitException(broken);
        }
        List<Version> more = all.subList(next, Math.min(all.size(), next + most));
        next += more.size();
        return more;
      }

      @Override
      public TextContent text(VersionId version) throws GitException {
        threads.add(Thread.currentThread().getName());
        await(textHeld);
        if (textBroken) {
          throw new GitException(GitException.Kind.TIMEOUT);
        }
        return texts.get(version);
      }

      @Override
      public synchronized void close() {
        if (!closed) {
          closed = true;
          open.decrementAndGet();
        }
      }
    };
  }
}
