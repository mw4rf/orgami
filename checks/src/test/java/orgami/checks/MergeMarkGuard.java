package orgami.checks;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finds what git leaves in a file whose merge was not finished. A properties file takes such a line
 * for a key, and a style sheet skips it, so neither the compiler nor the build says anything.
 *
 * <p>A mark is a line that starts with seven signs and a space, or that is nothing but them. A line
 * of equal signs counts only after an opening mark, as it may underline a title. Signs within a
 * line are text about marks. Like {@link OrgFileGuard}, it looks at files that git does not track
 * too, and does not follow symbolic links.
 */
final class MergeMarkGuard {
  private static final Pattern TEXT_FILE =
      Pattern.compile(".*\\.(java|properties|css|toml|md|kts|sh|el|org)");

  private static final Pattern OPENING = Pattern.compile("<{7}( .*)?");
  private static final Pattern CLOSING = Pattern.compile(">{7}( .*)?");
  private static final Pattern MIDDLE = Pattern.compile("={7}|\\|{7}( .*)?");

  private MergeMarkGuard() {}

  /** What was found, and how many files were looked at. */
  record Report(int files, List<String> marks) {}

  /**
   * Looks at the text files of a directory.
   *
   * @return the marks as {@code path:line}, never with the content of the line
   * @throws IOException if a file cannot be read: one that is not looked at is a failure
   */
  static Report scan(Path directory) throws IOException {
    Path root = directory.toRealPath();
    List<String> marks = new ArrayList<>();
    int[] files = {0};
    Files.walkFileTree(
        root,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path visited, BasicFileAttributes attributes) {
            return OrgFileGuard.isPruned(root, visited)
                ? FileVisitResult.SKIP_SUBTREE
                : FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
              throws IOException {
            if (attributes.isRegularFile()
                && TEXT_FILE.matcher(file.getFileName().toString()).matches()) {
              files[0]++;
              String name = OrgFileGuard.portablePath(root.relativize(file));
              // Whatever the encoding, the signs are the same bytes.
              String text = Files.readString(file, StandardCharsets.ISO_8859_1);
              lines(text).forEach(line -> marks.add(name + ":" + line));
            }
            return FileVisitResult.CONTINUE;
          }
        });
    return new Report(files[0], marks.stream().sorted().toList());
  }

  /** Returns the numbers of the lines that are marks. */
  static List<Integer> lines(String text) {
    List<Integer> found = new ArrayList<>();
    boolean open = false;
    int number = 0;
    for (String line : text.lines().toList()) {
      number++;
      boolean opening = OPENING.matcher(line).matches();
      boolean closing = CLOSING.matcher(line).matches();
      if (opening || closing || open && MIDDLE.matcher(line).matches()) {
        found.add(number);
      }
      open = opening || open && !closing;
    }
    return found;
  }
}
