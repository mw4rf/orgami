package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The calendars and the reminders of the system are only read (DEC-040, DEC-052): no selector that
 * changes one is in the sources that speak to EventKit.
 *
 * <p><b>Seen:</b> the string literals of every file of {@code orgami.app.platform} that is named
 * after EventKit, or that has the name of the framework or of one of its classes in a literal: one
 * that contains a word that changes something, in any case, and any setter ({@code setNotes:}).
 * <b>Not seen:</b> a selector put together from pieces, and one that changes something by another
 * word.
 */
class CalendarSelectorsTest {
  private static final String PLATFORM = "app/src/main/java/orgami/app/platform";

  private static final List<String> FORBIDDEN =
      List.of("save", "remove", "commit", "reset", "delete", "setcompleted", "settitle");

  /** That of the notification center, which no longer tells of changes then. */
  private static final String EXCEPTION = "removeObserver:";

  /** A setter of Objective-C, whatever it sets: {@code setNotes:}. */
  private static final Pattern SETTER = Pattern.compile("set[A-Z]\\w*:");

  /** The framework, or a class of it: {@code EKEventStore}. */
  private static final Pattern EVENT_KIT = Pattern.compile("EventKit|EK[A-Z]\\w*");

  private record Report(List<String> findings, List<String> files) {}

  @TempDir private Path directory;

  @Test
  void noSourceNamesASelectorThatWrites() throws IOException {
    Report report = scan(Repository.root());

    assertEquals(List.of(), report.findings());
    // It does not pass on nothing.
    assertTrue(
        report.files().contains(PLATFORM + "/MacEventKit.java"), () -> report.files().toString());
  }

  @Test
  void findsWhatWrites() throws IOException {
    write(
        "MacEventKit.java",
        """
        class MacEventKit {
          void a() {
            run(store, "saveEvent:span:commit:error:", event);
            run(store, "removeReminder:commit:error:", reminder);
            run(store, "commit:", error);
            run(store, "reset");
            run(reminder, "setCompleted:", true);
            run(reminder, "setTitle:", title);
            run(center, "removeObserver:name:object:", observer);
            run(store, "deleteAll");
          }
        }
        """);
    write(
        "MacLists.java", "class MacLists { Object a = send(named(\"EKReminder\"), \"save\"); }\n");
    write("EventKitNames.java", "class EventKitNames { String a = \"unsafeReset:\"; }\n");
    write(
        "MacReminders.java",
        "class MacReminders { String a = \"EKReminder\", b = \"setNotes:\"; }\n");

    assertEquals(
        List.of(
            "EventKitNames.java:1",
            "MacEventKit.java:3",
            "MacEventKit.java:4",
            "MacEventKit.java:5",
            "MacEventKit.java:6",
            "MacEventKit.java:7",
            "MacEventKit.java:8",
            "MacEventKit.java:9",
            "MacEventKit.java:10",
            "MacLists.java:1",
            "MacReminders.java:1"),
        scan(directory).findings().stream()
            .map(finding -> finding.substring(PLATFORM.length() + 1))
            .toList());
  }

  @Test
  void leavesWhatReads() throws IOException {
    write(
        "MacEventKit.java",
        """
        class MacEventKit {
          // "saveEvent:span:error:" in a comment is no selector.
          void a() {
            run(center, "removeObserver:", observer);
            send(store, "eventsMatchingPredicate:", predicate);
            flag(reminder, "isCompleted");
          }
        }
        """);
    // It does not speak to EventKit: the title is that of an item of a menu.
    write("MacMenu.java", "class MacMenu { Object a = send(item, \"setTitle:\"); }\n");

    assertEquals(new Report(List.of(), List.of(PLATFORM + "/MacEventKit.java")), scan(directory));
  }

  private void write(String name, String text) throws IOException {
    Path path = directory.resolve(PLATFORM).resolve(name);
    Files.createDirectories(path.getParent());
    Files.writeString(path, text);
  }

  private static Report scan(Path root) throws IOException {
    List<Path> sources;
    try (Stream<Path> all = Files.walk(root.resolve(PLATFORM))) {
      sources = all.filter(file -> file.toString().endsWith(".java")).sorted().toList();
    }
    List<String> findings = new ArrayList<>();
    List<String> files = new ArrayList<>();
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    try (StandardJavaFileManager manager =
        compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
      JavacTask task =
          (JavacTask)
              compiler.getTask(
                  null, manager, null, null, null, manager.getJavaFileObjectsFromPaths(sources));
      Trees trees = Trees.instance(task);
      for (CompilationUnitTree unit : task.parse()) {
        Path source = Path.of(unit.getSourceFile().toUri());
        String file = root.relativize(source).toString().replace('\\', '/');
        boolean[] speaks = {source.getFileName().toString().contains("EventKit")};
        List<String> found = new ArrayList<>();
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitLiteral(LiteralTree tree, Void none) {
            if (tree.getValue() instanceof String text) {
              speaks[0] |= EVENT_KIT.matcher(text).matches();
              if (isForbidden(text)) {
                long position = trees.getSourcePositions().getStartPosition(unit, tree);
                found.add(file + ":" + unit.getLineMap().getLineNumber(position));
              }
            }
            return null;
          }
        }.scan(unit, null);
        if (speaks[0]) {
          files.add(file);
          findings.addAll(found);
        }
      }
    }
    return new Report(findings, files);
  }

  private static boolean isForbidden(String text) {
    String small = text.toLowerCase(Locale.ROOT);
    return !text.equals(EXCEPTION)
        && (FORBIDDEN.stream().anyMatch(small::contains) || SETTER.matcher(text).matches());
  }
}
