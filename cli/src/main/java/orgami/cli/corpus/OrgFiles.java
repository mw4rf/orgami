package orgami.cli.corpus;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Org files under a directory, by the end of their names: {@code .org} and {@code
 * .org_archive}. Hidden directories, such as {@code .git}, are not entered, and symbolic links are
 * not followed, so that nothing is read twice or outside the directory.
 *
 * @param files relative to the directory, sorted
 * @param unreadable files and directories that could not be looked at, relative and sorted
 */
record OrgFiles(List<Path> files, List<Path> unreadable, int hiddenDirectories, int symbolicLinks) {

  static OrgFiles under(Path root) throws IOException {
    List<Path> files = new ArrayList<>();
    List<Path> unreadable = new ArrayList<>();
    int[] hidden = new int[1];
    int[] links = new int[1];
    Files.walkFileTree(
        root,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
            if (!directory.equals(root) && name(directory).startsWith(".")) {
              hidden[0]++;
              return FileVisitResult.SKIP_SUBTREE;
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            if (isOrg(file)) {
              if (attributes.isRegularFile()) {
                files.add(root.relativize(file));
              } else {
                links[0]++;
              }
            }
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException {
            if (file.equals(root)) {
              throw e;
            }
            unreadable.add(root.relativize(file));
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path directory, IOException e) {
            if (e != null) {
              unreadable.add(root.relativize(directory));
            }
            return FileVisitResult.CONTINUE;
          }
        });
    files.sort(null);
    unreadable.sort(null);
    return new OrgFiles(files, unreadable, hidden[0], links[0]);
  }

  private static boolean isOrg(Path file) {
    String name = name(file).toLowerCase(Locale.ROOT);
    return name.endsWith(".org") || name.endsWith(".org_archive");
  }

  private static String name(Path path) {
    return path.getFileName().toString();
  }
}
