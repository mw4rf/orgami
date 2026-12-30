package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.testing.Systems;

/**
 * On the real file system. No time that a notification takes is asserted: macOS has none in Java,
 * which looks every two seconds there. What is asserted is that one comes, or that none does until
 * well after the next look.
 */
class JavaFolderWatchTest {
  /** Longer than from one look of Java on macOS to the next. */
  private static final Duration QUIET = Duration.ofMillis(3000);

  @TempDir private Path directory;
  private Path root;
  private JavaFolderWatch watch;

  /** One for each return of {@link JavaFolderWatch#await}. */
  private final BlockingQueue<Boolean> returned = new LinkedBlockingQueue<>();

  private final CompletableFuture<Void> ended = new CompletableFuture<>();

  @BeforeEach
  void prepare() throws IOException {
    Systems.needPosix("no watch of folders");
    root = Files.createDirectory(directory.toRealPath().resolve("root"));
    watch = new JavaFolderWatch(root);
  }

  @AfterEach
  void close() {
    if (watch != null) {
      watch.close();
    }
  }

  // --- Support ---------------------------------------------------------------

  private void follow() throws IOException {
    watch.start();
    listen();
  }

  private void listen() {
    Thread.ofPlatform()
        .daemon()
        .start(() -> {
          try {
            while (watch.await()) {
              returned.add(true);
            }
            ended.complete(null);
          } catch (IOException | InterruptedException | RuntimeException e) {
            ended.completeExceptionally(e);
          }
        });
  }

  private void awaitWakeUp() throws InterruptedException {
    assertNotNull(returned.poll(30, TimeUnit.SECONDS), "no wake-up");
  }

  private void awaitQuiet() throws InterruptedException {
    long end = System.nanoTime() + Duration.ofSeconds(60).toNanos();
    while (returned.poll(QUIET.toMillis(), TimeUnit.MILLISECONDS) != null) {
      assertTrue(System.nanoTime() < end, "never quiet");
    }
  }

  private void assertStaysQuiet() throws InterruptedException {
    assertNull(returned.poll(QUIET.toMillis(), TimeUnit.MILLISECONDS), "a wake-up");
  }

  /** In place, so that the folder itself does not change. */
  private static void change(Path file) throws IOException {
    Files.writeString(file, Files.readString(file) + "more\n");
  }

  private Path file(String name) throws IOException {
    Path file = root.resolve(name);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, "text\n");
  }

  // --- Changes ---------------------------------------------------------------

  @Test
  void everyKindOfChangeIsNoticedAtEveryDepth() throws Exception {
    Path top = file("a.org");
    Path deep = file("one/two/b.org");
    follow();

    change(top);
    awaitWakeUp();
    awaitQuiet();
    change(deep);
    awaitWakeUp();
    awaitQuiet();
    Files.delete(deep);
    awaitWakeUp();
  }

  @Test
  void newFolderIsWatchedWithThoseInIt() throws Exception {
    follow();
    Path file = file("new/inner/a.org");
    awaitWakeUp();
    awaitQuiet();

    change(file);

    awaitWakeUp();
  }

  /** Java keeps 512 events of a folder and then says only that there were more. */
  @Test
  void whatWasMissedIsLookedForWhenThereWereTooManyChanges() throws Exception {
    watch.start();
    for (int number = 0; number < 1500; number++) {
      Files.writeString(root.resolve("note-" + number + ".org"), "");
    }
    Path file = file("new/a.org");

    listen();
    awaitWakeUp();
    awaitQuiet();
    change(file);

    awaitWakeUp();
  }

  @Test
  void whatGitWritesIsNoNews() throws Exception {
    Path index = file(".git/index");
    Path file = file("a.org");
    follow();

    change(index);
    file(".git/objects/ab/new");
    file("inner/.git/index");
    awaitWakeUp();
    awaitQuiet();
    change(index);
    change(root.resolve("inner/.git/index"));
    file("inner/.git/refs/new");
    assertStaysQuiet();

    change(file);
    awaitWakeUp();
  }

  @Test
  void noLinkIsFollowed() throws Exception {
    Path outside = Files.createDirectory(root.resolveSibling("outside"));
    Path file = Files.writeString(outside.resolve("a.org"), "text\n");
    Systems.link(root.resolve("link"), outside);
    follow();
    awaitQuiet();

    change(file);
    assertStaysQuiet();

    file("b.org");
    awaitWakeUp();
  }

  /** One that appears later is told, as any new file, and leads nowhere either. */
  @Test
  void noLinkThatAppearsIsFollowed() throws Exception {
    Path outside = Files.createDirectory(root.resolveSibling("outside"));
    Path file = Files.writeString(outside.resolve("a.org"), "text\n");
    follow();

    Systems.link(root.resolve("link"), outside);
    awaitWakeUp();
    awaitQuiet();
    change(file);
    assertStaysQuiet();

    file("b.org");
    awaitWakeUp();
  }

  // --- Failures and the end --------------------------------------------------

  @Test
  void folderThatIsNotThereCannotBeWatched() throws Exception {
    Files.delete(root);

    assertThrows(FileSystemException.class, watch::start);
  }

  @Test
  void closingEndsTheWaitAndLeavesNoThread() throws Exception {
    watch.close();
    Set<Thread> before = threads();
    watch = new JavaFolderWatch(root);
    follow();
    Set<Thread> own = threads();
    own.removeAll(before);
    assertFalse(own.isEmpty(), "Java has another name for its threads");

    watch.close();
    watch.close();

    ended.get(30, TimeUnit.SECONDS);
    assertFalse(watch.await());
    SystemWakeUpsTest.waitUntil("end", () -> own.stream().noneMatch(Thread::isAlive));
  }

  @Test
  void oneThatWasClosedBeforeItsStartIsOver() throws Exception {
    watch.close();

    watch.start();

    assertFalse(watch.await());
  }

  /** The threads of Java that look at files or wait for the system. */
  private static Set<Thread> threads() {
    return Thread.getAllStackTraces().keySet().stream()
        .filter(thread -> thread.getName().startsWith("FileSystemWatch"))
        .collect(Collectors.toSet());
  }
}
