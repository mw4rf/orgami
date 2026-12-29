package orgami.checks;

import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Finds log lines that could hold a text of the user's files (AGENTS.md §2 rule 2, §4).
 *
 * <p>The compiler does the first half: {@code orgami.store.Log} takes a message and values of type
 * {@code LogValue}, which can be made from codes, numbers, durations, classes, exceptions (their
 * class only) and paths (their hash only). This guard does the rest, on the syntax tree of every
 * Java file below {@code <module>/src/main}:
 *
 * <ul>
 *   <li>the message is a literal, or literals put together, so that no text is joined to it, and
 *       has a place for each value;
 *   <li>{@code LogValue.key}, the one factory that takes a text, is only used on the expressions of
 *       a reviewed list, and never by a method reference;
 *   <li>no class but those of the log itself names another way to log.
 * </ul>
 *
 * <p><b>Seen:</b> calls on a variable, a field or a parameter declared with the type {@code Log},
 * and on {@code Log.of(...)}. <b>Not seen:</b> what an expression of the reviewed list holds when
 * the program runs (its form is checked then, but a single word of a file has it too); a call on a
 * {@code Log} that another method returns or that is declared with {@code var}; what goes to the
 * console without a log, by {@code System.out} and {@code System.err} or by the JVM for an
 * exception that nobody catches; what JavaFX logs. None of these last goes to the log file.
 */
final class LogGuard {
  /**
   * A reviewed use of {@code LogValue.key}.
   *
   * @param file name of the Java file
   * @param expression the argument, as it is written
   * @param reason why it holds no text of a file
   */
  record Key(String file, String expression, String reason) {}

  /** What is wrong, at a line. Never shows the text of the file. */
  record Finding(String file, long line, String problem) {
    @Override
    public String toString() {
      return file + ":" + line + ": " + problem;
    }
  }

  /**
   * @param logCalls how many lines are logged in all
   * @param usedKeys the exceptions that something needs
   */
  record Report(List<Finding> findings, int logCalls, Set<Key> usedKeys) {}

  /** The log itself. */
  private static final Set<String> LOG_CLASSES = Set.of("Log.java", "LogFile.java");

  private static final Set<String> LEVELS = Set.of("error", "warning", "info", "debug");
  private static final Pattern PLACE = Pattern.compile("\\{([0-9]+)}");

  private final List<Key> keys;

  LogGuard(List<Key> keys) {
    this.keys = List.copyOf(keys);
  }

  /** Scans the production sources of some modules, which are directories below {@code root}. */
  Report scan(Path root, List<String> modules) throws IOException {
    List<Path> files = new ArrayList<>();
    for (String module : modules) {
      try (Stream<Path> tree = Files.walk(root.resolve(module).resolve("src/main"))) {
        tree.filter(file -> file.toString().endsWith(".java")).sorted().forEach(files::add);
      }
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
      JavacTask task =
          (JavacTask)
              compiler.getTask(
                  null, manager, null, null, null, manager.getJavaFileObjectsFromPaths(files));
      Trees trees = Trees.instance(task);
      Scan scan = new Scan(root, trees);
      for (CompilationUnitTree unit : task.parse()) {
        scan.read(unit);
      }
      return new Report(List.copyOf(scan.findings), scan.calls, Set.copyOf(scan.used));
    }
  }

  private final class Scan extends TreeScanner<Void, Void> {
    private final Path root;
    private final Trees trees;
    private final List<Finding> findings = new ArrayList<>();
    private final Set<Key> used = new HashSet<>();
    private int calls;

    // Of the file that is read.
    private CompilationUnitTree unit;
    private String path;
    private String name;
    private final Set<String> logs = new HashSet<>();

    Scan(Path root, Trees trees) {
      this.root = root;
      this.trees = trees;
    }

    void read(CompilationUnitTree next) {
      unit = next;
      Path file = Path.of(next.getSourceFile().toUri());
      path = root.relativize(file).toString().replace('\\', '/');
      name = file.getFileName().toString();
      logs.clear();
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitVariable(VariableTree variable, Void none) {
          if (variable.getType() != null && lastName(variable.getType()).equals("Log")) {
            logs.add(variable.getName().toString());
          }
          return super.visitVariable(variable, none);
        }
      }.scan(next, null);
      scan(next, null);
    }

    private void found(Tree at, String problem) {
      long position = trees.getSourcePositions().getStartPosition(unit, at);
      findings.add(new Finding(path, unit.getLineMap().getLineNumber(position), problem));
    }

    @Override
    public Void visitImport(ImportTree tree, Void none) {
      String imported = tree.getQualifiedIdentifier().toString();
      if (isOtherLogger(imported) || imported.startsWith("java.lang.System.")) {
        checkOther(tree);
      }
      return null;
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree tree, Void none) {
      String text = tree.toString();
      if (isOtherLogger(text)
          || text.matches("(java\\.lang\\.)?System\\.(getLogger|Logger|LoggerFinder)")) {
        checkOther(tree);
      }
      return super.visitMemberSelect(tree, none);
    }

    private boolean isOtherLogger(String text) {
      return text.startsWith("java.util.logging") || text.equals("sun.util.logging");
    }

    private void checkOther(Tree at) {
      if (!LOG_CLASSES.contains(name)) {
        found(at, "another way to log than orgami.store.Log");
      }
    }

    @Override
    public Void visitMemberReference(MemberReferenceTree tree, Void none) {
      if (tree.getName().contentEquals("key")
          && lastName(tree.getQualifierExpression()).equals("LogValue")) {
        found(tree, "LogValue::key hides what it is used on");
      }
      if (LEVELS.contains(tree.getName().toString()) && isLog(tree.getQualifierExpression())) {
        found(tree, "a method reference hides the message");
      }
      return super.visitMemberReference(tree, none);
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree call, Void none) {
      if (call.getMethodSelect() instanceof MemberSelectTree method) {
        String called = method.getIdentifier().toString();
        if (LEVELS.contains(called) && isLog(method.getExpression())) {
          calls++;
          checkMessage(call);
        } else if (called.equals("key") && lastName(method.getExpression()).equals("LogValue")) {
          checkKey(call);
        }
      }
      return super.visitMethodInvocation(call, none);
    }

    private boolean isLog(ExpressionTree receiver) {
      return receiver instanceof MethodInvocationTree made
              && made.getMethodSelect() instanceof MemberSelectTree method
              && method.getIdentifier().contentEquals("of")
              && lastName(method.getExpression()).equals("Log")
          || logs.contains(lastName(receiver));
    }

    private void checkMessage(MethodInvocationTree call) {
      StringBuilder message = new StringBuilder();
      if (!isLiteral(call.getArguments().getFirst(), message)) {
        found(call, "the message is not a literal");
        return;
      }
      Set<Integer> places = new HashSet<>();
      Matcher matcher = PLACE.matcher(message);
      while (matcher.find()) {
        places.add(Integer.valueOf(matcher.group(1)));
      }
      int values = call.getArguments().size() - 1;
      if (places.size() != values || places.stream().anyMatch(place -> place >= values)) {
        found(call, "the message has not one place for each value");
      }
    }

    private boolean isLiteral(ExpressionTree tree, StringBuilder message) {
      return switch (tree) {
        case LiteralTree literal -> {
          message.append(literal.getValue());
          yield literal.getValue() instanceof String;
        }
        case BinaryTree sum when sum.getKind() == Tree.Kind.PLUS ->
            isLiteral(sum.getLeftOperand(), message) && isLiteral(sum.getRightOperand(), message);
        case ParenthesizedTree inner -> isLiteral(inner.getExpression(), message);
        default -> false;
      };
    }

    private void checkKey(MethodInvocationTree call) {
      String expression = call.getArguments().getFirst().toString();
      List<Key> reviewed =
          keys.stream()
              .filter(key -> key.file().equals(name) && key.expression().equals(expression))
              .toList();
      if (reviewed.isEmpty()) {
        found(call, "LogValue.key on an expression that is not reviewed");
      }
      used.addAll(reviewed);
    }
  }

  /** The last name of {@code a.b.C}, {@code this.c} or {@code c}; empty for anything else. */
  private static String lastName(Tree tree) {
    return switch (tree) {
      case IdentifierTree identifier -> identifier.getName().toString();
      case MemberSelectTree select -> select.getIdentifier().toString();
      default -> "";
    };
  }
}
