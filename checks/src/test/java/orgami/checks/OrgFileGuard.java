package orgami.checks;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Finds Org files outside the directories where they are allowed (DEC-017).
 *
 * <p>The guard walks the file system rather than the git index, so that untracked and ignored files
 * are found too. It never opens a file. It does not follow symbolic links; a link with a guarded
 * name is an offence everywhere, even in an allowed directory, since its target may be real data.
 */
final class OrgFileGuard {
  /** Directories of this repository that may contain Org files, relative to the root. */
  static final List<String> ALLOWED_DIRECTORIES =
      List.of("plan/examples", "fixtures", "oracle/cases");

  /** Tool directories skipped at the root only. {@code .claude} holds full copies of the tree. */
  private static final Set<String> PRUNED_AT_ROOT =
      Set.of(".git", ".gradle", ".kotlin", ".idea", ".claude");

  /** Build output, which contains copies of the fixtures; skipped at any depth. */
  private static final String BUILD_DIRECTORY = "build";

  /** {@code x.org}, {@code x.org_archive}, and their backups {@code x.org~}, {@code x.org.~1~}. */
  private static final Pattern ORG_FILE =
      Pattern.compile(
          ".*\\.org(_archive)?(~|\\.~\\d+~)?", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  /** Emacs auto-save file: {@code #x.org#}. */
  private static final Pattern AUTO_SAVE_FILE =
      Pattern.compile("#.*\\.org(_archive)?#", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  private OrgFileGuard() {}

  /**
   * Returns the offending paths, relative to {@code directory}, separated by {@code /} and sorted.
   *
   * @param allowedDirectories directories relative to {@code directory}, separated by {@code /}
   * @throws IOException if any part of the tree cannot be read: an unchecked directory is a failure
   */
  static List<String> findMisplacedOrgFiles(Path directory, List<String> allowedDirectories)
      throws IOException {
    // A root that is itself a symbolic link would otherwise be visited as a file, not walked.
    Path root = directory.toRealPath();
    List<Path> allowed = allowedDirectories.stream().map(root::resolve).toList();
    List<String> offences = new ArrayList<>();
    Files.walkFileTree(
        root,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path visited, BasicFileAttributes attributes) {
            return isPruned(root, visited)
                ? FileVisitResult.SKIP_SUBTREE
                : FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            boolean isAllowed =
                !attributes.isSymbolicLink() && allowed.stream().anyMatch(file::startsWith);
            if (isGuarded(file.getFileName().toString()) && !isAllowed) {
              offences.add(portablePath(root.relativize(file)));
            }
            return FileVisitResult.CONTINUE;
          }
        });
    return offences.stream().sorted().toList();
  }

  /** Whether a directory holds no source of this repository. */
  static boolean isPruned(Path root, Path directory) {
    if (directory.equals(root)) {
      return false;
    }
    String name = directory.getFileName().toString();
    return name.equals(BUILD_DIRECTORY)
        || (directory.getParent().equals(root) && PRUNED_AT_ROOT.contains(name));
  }

  private static boolean isGuarded(String fileName) {
    return ORG_FILE.matcher(fileName).matches() || AUTO_SAVE_FILE.matcher(fileName).matches();
  }

  static String portablePath(Path relative) {
    return StreamSupport.stream(relative.spliterator(), false)
        .map(Path::toString)
        .collect(Collectors.joining("/"));
  }
}
