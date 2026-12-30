package orgami.orgcore.fuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.inline.Link;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;
import orgami.orgcore.tree.Trees;

/** The properties of plan/TESTING.md §3 in the short form that every build runs. */
class PropertySuiteTest {
  /** Fixed, so that a build fails for a change of the code only. ./og fuzz takes other seeds. */
  private static final long SEED = 20261229;

  private static final int INPUTS = 4_000;

  @TempDir private Path directory;

  @ParameterizedTest
  @MethodSource("orgami.orgcore.Fixtures#all")
  void propertiesHoldForFixtures(String path) {
    new DocumentProperties().check(Fixtures.source(path), SyntaxSettings.DEFAULTS);
    new DocumentProperties().check(Fixtures.source(path), FuzzTarget.ODD_SETTINGS);
    CodecProperties.checkBytes(Fixtures.bytes(path));
  }

  @ParameterizedTest
  @ValueSource(strings = {"parser", "inline", "timestamp", "diary", "codec"})
  void propertiesHoldForGeneratedInputs(String target) {
    PrintStream silent = new PrintStream(OutputStream.nullOutputStream());
    Fuzzer fuzzer =
        new Fuzzer(List.of(FuzzTarget.named(target).orElseThrow()), SEED, directory, silent);

    assertEquals(List.of(), fuzzer.runInputs(INPUTS));
  }

  @Test
  void theSameSeedGivesTheSameInput() {
    for (FuzzTarget target : FuzzTarget.all()) {
      for (long seed = SEED; seed < SEED + 200; seed++) {
        assertEquals(target.input(seed), target.input(seed), target.name());
      }
    }
  }

  /**
   * The suite says nothing of what the grammar never writes. The fixtures, which the fuzzer also
   * takes, are left out here.
   */
  @Test
  void theGrammarWritesEveryKindOfNode() {
    Set<String> nodes = new TreeSet<>();
    Set<TokenKind> tokens = EnumSet.noneOf(TokenKind.class);
    Set<String> objects = new TreeSet<>();
    Set<String> timestamps = new TreeSet<>();
    Set<Link.Form> forms = EnumSet.noneOf(Link.Form.class);
    Set<Link.Kind> kinds = EnumSet.noneOf(Link.Kind.class);
    Set<LineEndings.Style> endings = EnumSet.noneOf(LineEndings.Style.class);
    DocumentProperties properties = new DocumentProperties();
    for (long seed = SEED; seed < SEED + INPUTS; seed++) {
      SourceText source = SourceText.of(OrgGrammar.document(new SplittableRandom(seed)));
      endings.add(source.lineEndings().style());
      Document document = properties.check(source, SyntaxSettings.DEFAULTS);
      Trees.walk(
          document,
          node -> {
            nodes.add(node.getClass().getSimpleName());
            if (node instanceof Token token) {
              tokens.add(token.kind());
            }
            return true;
          });
      for (InlineObject object : properties.inlineObjects(document)) {
        objects.add(object.getClass().getSimpleName());
        switch (object) {
          case Link link -> {
            forms.add(link.form());
            kinds.add(link.kind());
          }
          case InlineTimestamp stamp -> timestamps.add(stamp.value().getClass().getSimpleName());
          default -> {}
        }
      }
    }

    assertEquals(recordsOf(Node.class), nodes);
    assertEquals(EnumSet.allOf(TokenKind.class), tokens);
    assertEquals(recordsOf(InlineObject.class), objects);
    assertEquals(Set.of("DateRange", "DateStamp", "DiarySexp"), timestamps);
    assertEquals(EnumSet.allOf(Link.Form.class), forms);
    assertEquals(EnumSet.allOf(Link.Kind.class), kinds);
    assertEquals(EnumSet.allOf(LineEndings.Style.class), endings);
  }

  private static Set<String> recordsOf(Class<?> type) {
    Set<String> names = new TreeSet<>();
    if (type.isSealed()) {
      for (Class<?> permitted : type.getPermittedSubclasses()) {
        names.addAll(recordsOf(permitted));
      }
    } else {
      names.add(type.getSimpleName());
    }
    return names;
  }

  /** Both valid and invalid bytes are needed to check the decoder. */
  @Test
  void theGeneratedBytesAreOftenInvalid() {
    FuzzTarget codec = FuzzTarget.codec();
    int valid = 0;
    for (long seed = SEED; seed < SEED + 1_000; seed++) {
      byte[] bytes = codec.encode(codec.input(seed));
      String decoded = new String(bytes, StandardCharsets.UTF_8);
      valid += Arrays.equals(bytes, decoded.getBytes(StandardCharsets.UTF_8)) ? 1 : 0;
    }

    assertTrue(valid > 300 && valid < 900, "valid: " + valid);
  }
}
