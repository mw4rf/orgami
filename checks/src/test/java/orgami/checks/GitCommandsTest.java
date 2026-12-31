package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitCommand;

/**
 * Holds the closed list of git commands (plan/SAFETY.md §7, plan/M15.md), in two ways.
 *
 * <p>{@link GitCommand} is that list, and {@code GitProcess} starts nothing that it does not have,
 * whatever way the arguments took: the tests of the engine show it. Here the list is compared with
 * the plan, and the production code is read, so that a forbidden command is found before it is
 * tried.
 *
 * <p><b>Seen:</b> the string literals of every file that is in {@code orgami.engine.git} or {@code
 * orgami.engine.sync}, or that names {@code GitProcess}: a word that is a command of git outside
 * the list, and an option that forces or rewrites. <b>Not seen:</b> a word put together from
 * pieces, which only the check at the start finds.
 */
class GitCommandsTest {
  /** The list of plan/M15.md. */
  private static final Set<String> OF_THE_PLAN =
      Set.of(
          "status",
          "log",
          "rev-parse",
          "rev-list",
          "cat-file",
          "ls-tree",
          "ls-remote",
          "diff",
          "blame",
          "config",
          "merge-tree",
          "version",
          "hash-object",
          "read-tree",
          "update-index",
          "write-tree",
          "commit-tree",
          "init",
          "add",
          "commit",
          "fetch",
          "merge",
          "push");

  /** What Sync needs besides: two that only read, and the pull that M15-T11 removes. */
  private static final Set<String> OF_SYNC = Set.of("remote", "diff-tree", "pull");

  /** The other commands of git that change something. */
  private static final Set<String> FORBIDDEN =
      Set.of(
          "am",
          "apply",
          "bisect",
          "branch",
          "checkout",
          "checkout-index",
          "cherry-pick",
          "clean",
          "clone",
          "fast-import",
          "filter-branch",
          "gc",
          "maintenance",
          "mv",
          "notes",
          "prune",
          "prune-packed",
          "rebase",
          "reflog",
          "repack",
          "replace",
          "reset",
          "restore",
          "revert",
          "rm",
          "send-pack",
          "sparse-checkout",
          "stash",
          "submodule",
          "switch",
          "symbolic-ref",
          "tag",
          "update-ref",
          "worktree");

  private static final Set<String> OPTIONS = Set.of("--amend", "--hard", "-D", "--mirror");

  /** It names the options in order to refuse them. */
  private static final String THE_LIST = "engine/src/main/java/orgami/engine/git/GitCommand.java";

  private record Report(List<String> findings, int files) {}

  @TempDir private Path directory;

  @Test
  void theListIsThatOfThePlan() {
    assertEquals(
        Stream.concat(OF_THE_PLAN.stream(), OF_SYNC.stream()).collect(Collectors.toSet()),
        Arrays.stream(GitCommand.values()).map(GitCommand::word).collect(Collectors.toSet()));
  }

  @Test
  void noSourceNamesAForbiddenCommand() throws IOException {
    Report report =
        scan(
            Repository.root(),
            Stream.of(ProductionModule.values()).map(module -> module.project).toList());

    assertEquals(List.of(), report.findings());
    // It does not pass on nothing.
    assertTrue(report.files() > 15, () -> report.files() + " files");
  }

  @Test
  void findsWhatIsForbidden() throws IOException {
    write(
        "app/src/main/java/a/Uses.java",
        """
        class Uses {
          void a(GitProcess git) {
            git.run(null, List.of("checkout", "main"));
            git.start(List.of("log", "-1"));
            String option = "--force-with-lease=main";
          }
        }
        """);
    write(
        "engine/src/main/java/orgami/engine/sync/Near.java",
        """
        class Near {
          // "reset" in a comment is no command.
          Object a = local("commit", "--amend");
        }
        """);
    write("app/src/main/java/a/Other.java", "class Other { String a = \"reset\"; }\n");

    Report report = scan(directory, List.of("app", "engine"));

    assertEquals(
        List.of(
            "app/src/main/java/a/Uses.java:3",
            "app/src/main/java/a/Uses.java:5",
            "engine/src/main/java/orgami/engine/sync/Near.java:3"),
        report.findings());
    assertEquals(2, report.files());
  }

  private void write(String file, String text) throws IOException {
    Path path = directory.resolve(file);
    Files.createDirectories(path.getParent());
    Files.writeString(path, text);
  }

  private static Report scan(Path root, List<String> modules) throws IOException {
    List<Path> sources = new ArrayList<>();
    for (String module : modules) {
      Path tree = root.resolve(module).resolve("src/main");
      if (Files.isDirectory(tree)) {
        try (Stream<Path> all = Files.walk(tree)) {
          all.filter(file -> file.toString().endsWith(".java")).sorted().forEach(sources::add);
        }
      }
    }
    List<String> findings = new ArrayList<>();
    int files = 0;
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
      JavacTask task =
          (JavacTask)
              compiler.getTask(
                  null, manager, null, null, null, manager.getJavaFileObjectsFromPaths(sources));
      Trees trees = Trees.instance(task);
      for (CompilationUnitTree unit : task.parse()) {
        String file =
            root.relativize(Path.of(unit.getSourceFile().toUri())).toString().replace('\\', '/');
        if (file.equals(THE_LIST) || !(isNear(file) || namesTheRunner(unit))) {
          continue;
        }
        files++;
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitLiteral(LiteralTree tree, Void none) {
            if (tree.getValue() instanceof String text && isForbidden(text)) {
              long position = trees.getSourcePositions().getStartPosition(unit, tree);
              findings.add(file + ":" + unit.getLineMap().getLineNumber(position));
            }
            return null;
          }
        }.scan(unit, null);
      }
    }
    return new Report(findings, files);
  }

  private static boolean isForbidden(String text) {
    return FORBIDDEN.contains(text) || OPTIONS.contains(text) || text.startsWith("--force");
  }

  private static boolean isNear(String file) {
    return file.contains("/orgami/engine/git/") || file.contains("/orgami/engine/sync/");
  }

  private static boolean namesTheRunner(CompilationUnitTree unit) {
    boolean[] found = {false};
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitIdentifier(IdentifierTree tree, Void none) {
        found[0] |= tree.getName().contentEquals("GitProcess");
        return null;
      }
    }.scan(unit, null);
    return found[0];
  }
}
