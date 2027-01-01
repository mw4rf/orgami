package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The one test that runs native code asks the system for names and for two states, and can do
 * nothing else (DEC-052, {@code SAFETY.md} §10): all that it names is in the lists below.
 *
 * <p>The lists are of what is allowed. A change of that test that needs one more name needs the
 * owner's rule to allow it first. <b>Not seen:</b> what the methods that it calls do themselves.
 */
class NativeNamesGuardTest {
  private static final String TEST =
      "app/src/test/java/orgami/app/platform/EventKitNamesOnThisSystemTest.java";

  private static final Set<String> IMPORTS =
      Set.of(
          "org.junit.jupiter.api.Assertions.assertAll",
          "org.junit.jupiter.api.Assertions.assertEquals",
          "org.junit.jupiter.api.Assertions.assertTrue",
          "java.util.ArrayList",
          "java.util.List",
          "orgami.app.platform.EventKit.Entity",
          "org.junit.jupiter.api.Test",
          "org.junit.jupiter.api.condition.EnabledIfSystemProperty",
          "org.junit.jupiter.api.condition.EnabledOnOs",
          "org.junit.jupiter.api.condition.OS");

  /** What reaches orgami, and through it the system. */
  private static final Set<String> OF_ORGAMI =
      Set.of(
          // The table, which calls nothing.
          "EventKitNames",
          "values",
          "number",
          "owner",
          "selector",
          "ofClass",
          // The runtime, which is asked and sends nothing.
          "MacRuntime",
          "classNamed",
          "hasClass",
          "hasClassMethod",
          "hasInstanceMethod",
          // EventKit, without a store.
          "MacEventKit",
          "missingWithoutStore",
          "status",
          "Entity",
          "EVENTS",
          "REMINDERS");

  /** Java, JUnit and the variables of the test. None may have the name of a method of orgami. */
  private static final Set<String> OTHERS =
      Set.of(
          "Test",
          "EnabledOnOs",
          "OS",
          "MAC",
          "EnabledIfSystemProperty",
          "named",
          "matches",
          "List",
          "ArrayList",
          "Integer",
          "Boolean",
          "of",
          "add",
          "length",
          "stream",
          "map",
          "toList",
          "filter",
          "count",
          "System",
          "out",
          "println",
          "assertAll",
          "assertEquals",
          "assertTrue",
          "kit",
          "production",
          "classes",
          "classMethods",
          "instanceMethods",
          "row",
          "controls",
          "known",
          "unknown",
          "events",
          "reminders");

  /** Its texts: the property, the labels of what it prints, and the names of the controls. */
  private static final Set<String> TEXTS =
      Set.of(
          "orgami.native.names",
          "ask",
          "names: rows=",
          " classes=",
          " classMethods=",
          " instanceMethods=",
          " controls=",
          " events=",
          " reminders=",
          "EKEventStore",
          "EKEvent",
          "OrgamiNoSuchClass",
          "orgamiNoSuchClassMethod",
          "orgamiNoSuchMethod:");

  /** It runs on macOS only, and only when it is asked for. */
  private static final Set<String> CONDITIONS =
      Set.of(
          "@EnabledOnOs(OS.MAC)",
          "@EnabledIfSystemProperty(named = \"orgami.native.names\", matches = \"ask\")");

  @Test
  void theTestNamesNothingOutsideTheList() throws IOException {
    String source = Files.readString(Repository.root().resolve(TEST));
    assertEquals(List.of(), findings(source));
    // It does not pass on nothing.
    assertTrue(source.contains("kit.status(Entity.EVENTS)"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "MacEventKit.newStore();",
        "kit.store();",
        "kit.missing();",
        "MacEventKit.missingOfStore();",
        "MacRuntime.hasClass(EventKitNames.STORE_NEW.owner());",
        "MacRuntime.send(MacRuntime.classNamed(row.owner()), row.selector());",
        "MacRuntime.answers(MacRuntime.classNamed(row.owner()), row.selector());",
        "kit.ask(Entity.EVENTS, null);",
        "kit.calendars(Entity.EVENTS);",
        "kit.read(null, null, null);",
        "kit.readReminders(null, null);",
        "kit.watch(null);",
        "kit.renew();",
        "kit.info(\"\");",
        "assertAll(kit::renew);",
        "new MacCalendar();",
        "new MacReminders();",
        "NativeTrials.values();",
        "orgami.app.platform.EventKitNames.values();",
        "Class.forName(\"\");",
        "kit.n\\u0065wStore();",
        "MacRuntime.hasClass(\"EKReminder\");",
      })
  void findsWhatIsNotAllowed(String statement) {
    assertEquals(List.of(), findings(sample("", "kit.status(Entity.EVENTS);")));
    assertFalse(findings(sample("", statement)).isEmpty(), statement);
  }

  @Test
  void findsAnImportThatIsNotAllowed() {
    assertEquals(
        List.of("import java.lang.foreign.*", "import orgami.app.platform.MacRuntime.send"),
        findings(
            sample(
                """
                import java.lang.foreign.*;
                import static orgami.app.platform.MacRuntime.send;
                """,
                "kit.status(Entity.EVENTS);")));
  }

  @Test
  void findsATestThatAlwaysRuns() {
    assertEquals(
        List.of("conditions of Sample"), findings("@EnabledOnOs(OS.MAC) class Sample { }"));
    assertEquals(
        List.of("conditions of Inner"), findings(sample("", "class Inner { @Test void b() { } }")));
  }

  private static String sample(String imports, String statement) {
    return imports
        + String.join("\n", CONDITIONS)
        + " class Sample { void a() { "
        + statement
        + " } }";
  }

  private static List<String> findings(String source) {
    List<String> findings = new ArrayList<>();
    for (CompilationUnitTree unit : parse(source)) {
      for (ImportTree one : unit.getImports()) {
        String name = one.getQualifiedIdentifier().toString();
        if (!IMPORTS.contains(name)) {
          findings.add("import " + name);
        }
      }
      new TreeScanner<Void, Void>() {
        private void named(CharSequence name) {
          if (!OF_ORGAMI.contains(name.toString()) && !OTHERS.contains(name.toString())) {
            findings.add(name.toString());
          }
        }

        /** Each class, for one inside another would run by itself. */
        @Override
        public Void visitClass(ClassTree tree, Void none) {
          Set<String> conditions =
              tree.getModifiers().getAnnotations().stream()
                  .map(one -> one.toString().replace("()", ""))
                  .collect(Collectors.toSet());
          if (!conditions.equals(CONDITIONS)) {
            findings.add("conditions of " + tree.getSimpleName());
          }
          return super.visitClass(tree, none);
        }

        @Override
        public Void visitIdentifier(IdentifierTree tree, Void none) {
          named(tree.getName());
          return null;
        }

        @Override
        public Void visitLiteral(LiteralTree tree, Void none) {
          if (tree.getValue() instanceof String text && !TEXTS.contains(text)) {
            findings.add("a text");
          }
          return null;
        }

        @Override
        public Void visitMemberSelect(MemberSelectTree tree, Void none) {
          named(tree.getIdentifier());
          return super.visitMemberSelect(tree, none);
        }

        @Override
        public Void visitMemberReference(MemberReferenceTree tree, Void none) {
          named(tree.getName());
          return super.visitMemberReference(tree, none);
        }
      }.scan(unit.getTypeDecls(), null);
    }
    return findings;
  }

  private static Iterable<? extends CompilationUnitTree> parse(String source) {
    JavaFileObject file =
        new SimpleJavaFileObject(URI.create("string:///Sample.java"), JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
          }
        };
    try {
      return ((JavacTask)
              ToolProvider.getSystemJavaCompiler()
                  .getTask(null, null, null, null, null, List.of(file)))
          .parse();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
