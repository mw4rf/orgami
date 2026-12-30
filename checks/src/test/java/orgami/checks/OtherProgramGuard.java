package orgami.checks;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Finds what could start another program: a browser or a mail program for a link, or a process.
 *
 * <p>In production code, the names of {@link Way} are only in the files of a reviewed list. In test
 * code, nothing asks the system to open an address or to show a file: neither {@code
 * LinkOpener.SYSTEM} nor {@code FileRevealer.SYSTEM}, nor what is behind them.
 *
 * <p><b>Seen:</b> the names, in the syntax tree of every Java file below {@code <module>/src/main}
 * and {@code <module>/src/test}: imports, calls, types and method references. Comments and strings
 * are not names. <b>Not seen:</b> reflection, which rule A3 forbids; native calls; a listed file
 * that hands what it has made to another one.
 */
final class OtherProgramGuard {
  /** What starts another program. */
  enum Way {
    HOST_SERVICES,
    DESKTOP,
    PROCESS_BUILDER,
    /** Any method of that name: only that of {@code Runtime} is likely here. */
    EXEC,
    /** For tests only: what hands an address, a file or a folder over to the system. */
    SYSTEM_OPENER
  }

  /**
   * A reviewed use in production code.
   *
   * @param file path below the root
   * @param reason why it is safe there
   */
  record Allowed(String file, Way way, String reason) {}

  /** What is found, at a line. Never shows the text of the file. */
  record Finding(String file, long line, Way way) {
    @Override
    public String toString() {
      return file + ":" + line;
    }
  }

  /**
   * @param used the exceptions that something needs
   */
  record Report(List<Finding> findings, int files, Set<Allowed> used) {}

  private final List<Allowed> allowed;

  OtherProgramGuard(List<Allowed> allowed) {
    this.allowed = List.copyOf(allowed);
  }

  /** Scans the sources of some modules, which are directories below {@code root}. */
  Report scan(Path root, List<String> modules) throws IOException {
    List<Finding> findings = new ArrayList<>();
    Set<Allowed> used = new HashSet<>();
    int files = 0;
    for (boolean test : new boolean[] {false, true}) {
      List<Path> sources = new ArrayList<>();
      for (String module : modules) {
        Path tree = root.resolve(module).resolve(test ? "src/test" : "src/main");
        if (Files.isDirectory(tree)) {
          try (Stream<Path> all = Files.walk(tree)) {
            all.filter(file -> file.toString().endsWith(".java")).sorted().forEach(sources::add);
          }
        }
      }
      files += sources.size();
      for (Finding finding : names(root, sources)) {
        if (test) {
          if (finding.way() == Way.SYSTEM_OPENER || finding.way() == Way.HOST_SERVICES) {
            findings.add(finding);
          }
        } else if (finding.way() != Way.SYSTEM_OPENER) {
          Optional<Allowed> reviewed =
              allowed.stream()
                  .filter(one -> one.file().equals(finding.file()) && one.way() == finding.way())
                  .findFirst();
          reviewed.ifPresentOrElse(used::add, () -> findings.add(finding));
        }
      }
    }
    return new Report(List.copyOf(findings), files, Set.copyOf(used));
  }

  private static List<Finding> names(Path root, List<Path> sources) throws IOException {
    if (sources.isEmpty()) {
      return List.of();
    }
    List<Finding> found = new ArrayList<>();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
      JavacTask task =
          (JavacTask)
              compiler.getTask(
                  null, manager, null, null, null, manager.getJavaFileObjectsFromPaths(sources));
      Trees trees = Trees.instance(task);
      for (CompilationUnitTree unit : task.parse()) {
        new Scan(root, trees, unit, found).scan(unit, null);
      }
    }
    return found;
  }

  private static final class Scan extends TreeScanner<Void, Void> {
    private final Trees trees;
    private final CompilationUnitTree unit;
    private final String path;
    private final List<Finding> found;

    Scan(Path root, Trees trees, CompilationUnitTree unit, List<Finding> found) {
      this.trees = trees;
      this.unit = unit;
      this.found = found;
      Path file = Path.of(unit.getSourceFile().toUri());
      this.path = root.relativize(file).toString().replace('\\', '/');
    }

    private void found(Tree at, Way way) {
      long position = trees.getSourcePositions().getStartPosition(unit, at);
      Finding finding = new Finding(path, unit.getLineMap().getLineNumber(position), way);
      if (!found.contains(finding)) {
        found.add(finding);
      }
    }

    private void check(Tree at, String name) {
      switch (name) {
        case "getHostServices", "showDocument", "HostServices" -> found(at, Way.HOST_SERVICES);
        case "ProcessBuilder" -> found(at, Way.PROCESS_BUILDER);
        case "exec" -> found(at, Way.EXEC);
        default -> {}
      }
    }

    @Override
    public Void visitImport(ImportTree tree, Void none) {
      String imported = tree.getQualifiedIdentifier().toString();
      if (imported.equals("java.awt.*")) {
        found(tree, Way.DESKTOP);
      }
      if (tree.isStatic()
          && (imported.endsWith(".LinkOpener.*") || imported.endsWith(".FileRevealer.*"))) {
        found(tree, Way.SYSTEM_OPENER);
      }
      return super.visitImport(tree, none);
    }

    @Override
    public Void visitIdentifier(IdentifierTree tree, Void none) {
      check(tree, tree.getName().toString());
      return super.visitIdentifier(tree, none);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree tree, Void none) {
      String name = tree.getIdentifier().toString();
      check(tree, name);
      String owner = tree.getExpression().toString();
      if (owner.equals("java.awt") && name.equals("Desktop")) {
        found(tree, Way.DESKTOP);
      }
      String type = owner.substring(owner.lastIndexOf('.') + 1);
      if (name.equals("SYSTEM") && (type.equals("LinkOpener") || type.equals("FileRevealer"))) {
        found(tree, Way.SYSTEM_OPENER);
      }
      return super.visitMemberSelect(tree, none);
    }

    @Override
    public Void visitMemberReference(MemberReferenceTree tree, Void none) {
      check(tree, tree.getName().toString());
      return super.visitMemberReference(tree, none);
    }
  }
}
