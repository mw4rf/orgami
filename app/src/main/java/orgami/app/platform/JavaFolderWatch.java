package orgami.app.platform;

import com.sun.nio.file.ExtendedWatchEventModifier;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * The {@link WatchService} of Java, on every system. Windows watches a whole tree with one handle,
 * on its top: one on each folder would keep the user from renaming those above it. Elsewhere each
 * folder is watched by itself, and new ones as they appear. No link is followed.
 *
 * <p>A folder that was moved may keep its old name here, and what is made in it later is then not
 * watched. The regular look at the files finds it.
 */
final class JavaFolderWatch implements FolderWatch {
  /** Git writes there all the time, and nothing in it is ever shown. */
  private static final String GIT = ".git";

  private static final WatchEvent.Kind<?>[] KINDS = {
    StandardWatchEventKinds.ENTRY_CREATE,
    StandardWatchEventKinds.ENTRY_MODIFY,
    StandardWatchEventKinds.ENTRY_DELETE
  };

  private final Path root;
  private final WatchService service;

  /** Whether one watch is that of the whole tree. */
  private boolean wholeTree;

  /** Whether some changes were not reported, among which new folders may be. */
  private boolean missed;

  private boolean gone;

  /**
   * @param root its real path
   */
  JavaFolderWatch(Path root) throws IOException {
    this(root, root.getFileSystem().newWatchService());
  }

  JavaFolderWatch(Path root, WatchService service) {
    this.root = root;
    this.service = service;
  }

  @Override
  public void start() throws IOException {
    try {
      try {
        root.register(service, KINDS, ExtendedWatchEventModifier.FILE_TREE);
        wholeTree = true;
      } catch (UnsupportedOperationException e) {
        root.register(service, KINDS);
        watchBelow(root);
      }
    } catch (ClosedWatchServiceException e) {
      gone = true;
    }
  }

  @Override
  public boolean await() throws IOException, InterruptedException {
    try {
      while (!gone) {
        // Every folder may report that it has missed something. They are looked for once.
        WatchKey key = missed ? service.poll() : service.take();
        if (key == null) {
          missed = false;
          watchBelow(root);
          return true;
        }
        boolean news = isNews(key);
        if (!key.reset() && key.watchable().equals(root)) {
          gone = true;
          news = true;
        }
        if (news) {
          return true;
        }
      }
    } catch (ClosedWatchServiceException e) {
      gone = true;
    }
    return false;
  }

  /** Whether what is reported is worth a look. New folders are watched before it is said. */
  private boolean isNews(WatchKey key) throws IOException {
    Path folder = (Path) key.watchable();
    boolean news = false;
    for (WatchEvent<?> event : key.pollEvents()) {
      if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
        missed = !wholeTree;
        news = true;
      } else if (event.context() instanceof Path name && !isOfGit(name)) {
        if (!wholeTree && event.kind() == StandardWatchEventKinds.ENTRY_CREATE) {
          watchBelow(folder.resolve(name));
        }
        news = true;
      }
    }
    return news;
  }

  private static boolean isOfGit(Path path) {
    for (Path name : path) {
      if (name.toString().equals(GIT)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Watches a folder and those below it; nothing for a file, a link, or what is gone by now.
   *
   * @throws IOException if the system has no more watches to give
   */
  private void watchBelow(Path top) throws IOException {
    if (!Files.isDirectory(top, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    Files.walkFileTree(
        top,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes)
              throws IOException {
            if (isOfGit(folder.getFileName())) {
              return FileVisitResult.SKIP_SUBTREE;
            }
            try {
              // One that is watched already stays so.
              folder.register(service, KINDS);
            } catch (FileSystemException e) {
              // Gone, or not ours to read; the limit of the system is not one of these.
              return FileVisitResult.SKIP_SUBTREE;
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path file, IOException failure) {
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path folder, IOException failure) {
            return FileVisitResult.CONTINUE;
          }
        });
  }

  @Override
  public void close() {
    try {
      service.close();
    } catch (IOException e) {
      // Nothing of it can be used any more.
    }
  }
}
