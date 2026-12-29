package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.oracle.SyntaxDump.Element;
import orgami.oracle.SyntaxDump.Headline;
import orgami.oracle.SyntaxDump.InlineObject;
import orgami.oracle.SyntaxDump.Place;

/** The dumps of the syntax family are readable and complete. Needs no Emacs. */
class SyntaxDumpTest {
  private static final String HEADER = "source: x.org\nprofile: p\nactive: A B\ndone:\n";
  private static final Pattern STARS = Pattern.compile("(\\*+) ");

  @Test
  void readsEveryField() {
    SyntaxDump dump =
        SyntaxDump.parse(
            "# comment\n"
                + HEADER
                + "element: keyword 1-1\n"
                + "\nheadline: 2\nline: 3\nkeyword: A\npriority: 5\ncomment: yes\n"
                + "title: a \\\\u0009 b\\u0009c\ntags: :x::é:\nCLOSED: [1]\nSCHEDULED: <2>\n"
                + "properties: ID id\ncomponents-priority:\ncomponents-title: COMMENT a\n"
                + "object: bold 3:3-3:5\n"
                + "element: drawer 4-6\nelement: paragraph 5-5\n"
                + "object: link 5:1-5:9 bracket file a b\nobject: code 5:2-5:4\n"
                + "\nheadline: 1\nline: 7\ntitle:\nproperties:\n");

    assertEquals(
        new SyntaxDump(
            "x.org",
            "p",
            List.of("A", "B"),
            List.of(),
            List.of(new Element("keyword", 1, 1, List.of())),
            List.of(
                new Headline(
                    2,
                    3,
                    Optional.of("A"),
                    Optional.of("5"),
                    true,
                    "a \\u0009 b\tc",
                    List.of("x", "", "é"),
                    Map.of("CLOSED", "[1]", "SCHEDULED", "<2>"),
                    Optional.of(List.of("ID", "id")),
                    Map.of("priority", "", "title", "COMMENT a"),
                    List.of(
                        new InlineObject(
                            "bold", new Place(3, 3), new Place(3, 5), Optional.empty())),
                    List.of(
                        new Element("drawer", 4, 6, List.of()),
                        new Element(
                            "paragraph",
                            5,
                            5,
                            List.of(
                                new InlineObject(
                                    "link",
                                    new Place(5, 1),
                                    new Place(5, 9),
                                    Optional.of("bracket file a b")),
                                new InlineObject(
                                    "code", new Place(5, 2), new Place(5, 4), Optional.empty()))))),
                new Headline(
                    1,
                    7,
                    Optional.empty(),
                    Optional.empty(),
                    false,
                    "",
                    List.of(),
                    Map.of(),
                    Optional.of(List.of()),
                    Map.of(),
                    List.of(),
                    List.of()))),
        dump);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\nheadline: 1\nline: 1\n",
        "\nheadline: 0\nline: 1\ntitle: t\n",
        "\nheadline: 1\nline: x\ntitle: t\n",
        "\nheadline: 1\nline: 1\ntitle: t\nkeyword: A\n",
        "\nheadline: 1\nline: 1\ntitle: t\ntitle: t\n",
        "\nheadline: 1\nline: 1\ntitle: t\nunknown: t\n",
        "\nheadline: 1\nline: 1\ntitle: t\ntags: x\n",
        "\nheadline: 1\nline: 1\ntitle: \\n\n",
        "\nheadline: 1\nline: 1\ntitle: t\nelement: drawer 1\n",
        "\nheadline: 1\nline: 1\ntitle: t\nobject: bold 1-1\n",
        "\nheadline: 1\nline: 1\ntitle: t\nobject: bold 1:1-1:3 plain file a\n",
        "\nheadline: 1\nline: 1\ntitle: t\nobject: link 1:1-1:3\n",
        "\nheadline: 1\nline: 1\ntitle: t\n\n",
        "\nheadline: 1\nline: 1\ntitle: t",
      })
  void refusesWhatItDoesNotKnow(String text) {
    assertThrows(IllegalArgumentException.class, () -> SyntaxDump.parse(HEADER + text));
  }

  @Test
  void everySourceHasOneDumpAndEveryDumpHasASource() throws IOException {
    List<String> sources = SyntaxSource.all().stream().map(SyntaxSource::name).toList();

    assertTrue(sources.contains("fixtures/demo/demo.org"));
    assertEquals(
        new TreeSet<>(sources),
        new TreeSet<>(SyntaxSource.dumped()),
        "run ./og oracle --update (oracle/README.md)");
  }

  /**
   * The dump lists the headlines of its source, all of them. A line that starts with stars and a
   * space is a headline wherever it is (plan/ORG-FORMAT.md §1), so counting them needs no parser.
   */
  @ParameterizedTest
  @MethodSource("orgami.oracle.SyntaxSource#all")
  void dumpIsComplete(SyntaxSource source) throws IOException {
    SyntaxDump dump = source.dump();

    assertEquals(source.name(), dump.source());
    assertEquals(
        levelsByLine(Files.readString(source.file(), StandardCharsets.UTF_8)),
        dump.headlines().stream().map(h -> h.line() + ":" + h.level()).toList(),
        "lines and levels of the headlines");
  }

  private static List<String> levelsByLine(String text) {
    List<String> found = new ArrayList<>();
    String[] lines = text.replaceFirst("^\\uFEFF", "").split("\n", -1);
    for (int i = 0; i < lines.length; i++) {
      Matcher stars = STARS.matcher(lines[i]);
      if (stars.lookingAt()) {
        found.add((i + 1) + ":" + stars.group(1).length());
      }
    }
    return found;
  }
}
