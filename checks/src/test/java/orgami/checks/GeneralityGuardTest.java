package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static orgami.checks.GeneralityGuard.Where.EVERYWHERE;
import static orgami.checks.GeneralityGuard.Where.IN_SENTENCES;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.checks.GeneralityGuard.Allowed;
import orgami.checks.GeneralityGuard.Report;

/** Tests of the generality guard itself, on a small sample and temporary source trees. */
class GeneralityGuardTest {
  private static final String PREFERENCES =
      """
      [[todo.sequence]]
      active = ["TODO", "SOWN"]
      done = ["DONE"]
      [todo.keyword.SOWN]
      key = "s"
      requires = ["Seed_lot"]
      [tags]
      persistent = ["orchard", "semé", "urgent"]
      [[property]]
      key = "Seed_lot"
      label = "Lot of seeds"
      type = "enum"
      values = ["spring lot"]
      [[view]]
      name = "Seedlings"
      key = "v"
        [[view.block]]
        title = "Beds to water"
        query = "todo:SOWN"
      [[capture.template]]
      name = "New bed"
      target = { file = "garden/beds.org", outline = ["Raised beds"] }
      [[workspace.area]]
      name = "Garden"
      paths = ["garden/**"]
      """;
  private static final String ORG =
      """
      #+CATEGORY: greenhouse
      #+LINK: seedbank https://example.org/
      #+FILETAGS: :allotment:
      * TODO A headline that is no name                                 :compost:
      :PROPERTIES:
      :Row_width: 30
      :CATEGORY: cloche
      :CUSTOM_ID: first-row
      :END:
      :WEATHER:
      :END:
      #+NAME: rainfall
      | 1 |
      A [[file:plans/plot.org][link]].
      """;
  private static final List<Allowed> ALLOWED =
      List.of(
          new Allowed("TODO", EVERYWHERE, "test"),
          new Allowed("CATEGORY", EVERYWHERE, "test"),
          new Allowed("urgent", IN_SENTENCES, "test"));

  @TempDir Path root;
  private Path preferences;
  private Path org;

  @BeforeEach
  void writeSample() throws IOException {
    preferences = write("sample/preferences.toml", PREFERENCES);
    org = write("sample/garden.org", ORG);
  }

  @ParameterizedTest
  @CsvSource({
    "SOWN, keyword 2",
    "orchard, tag 1",
    "Seed_lot, property key 1",
    "SEED_LOT, property key 1",
    "Lot of seeds, property label 1",
    "spring lot, property value 1",
    "Seedlings, view name 1",
    "Beds to water, block title 1",
    "todo:SOWN, query 1",
    "New bed, template name 1",
    "Raised beds, heading of a target 1",
    "beds.org, file or folder 2",
    "Garden, area name 1",
  })
  void findsANameOfThePreferences(String name, String label) throws IOException {
    write("m/src/main/java/A.java", "class A {\n  String a = \"" + name + "\";\n}\n");

    assertEquals(
        "m/src/main/java/A.java:2: value: " + label + " of the sample",
        withoutText(findings().stream().filter(f -> f.contains(label)).toList()));
  }

  @ParameterizedTest
  @CsvSource({
    "compost, tag 2",
    "allotment, tag 1",
    "Row_width, property key 1",
    "greenhouse, category 1",
    "cloche, category 2",
    "seedbank, link abbreviation 1",
    "WEATHER, drawer 1",
    "rainfall, element name 1",
    "first-row, custom identifier 1",
    "plans, file or folder 1",
  })
  void findsANameOfAnOrgFileWithoutShowingIt(String name, String label) throws IOException {
    write("m/src/main/java/A.java", "class A {\n  String a = \"" + name + "\";\n}\n");

    assertEquals(
        List.of("m/src/main/java/A.java:2: value: " + label + " of the Org file"), findings());
  }

  @Test
  void findsANameInEveryPartOfEveryKindOfFile() throws IOException {
    write(
        "m/src/main/java/A.java",
        """
        /** Of the
         * orchard. */
        class A { // orchard
          int a = B.SOWN; String c = "x tag:orchard";
          String d = \"""
              a "quoted" \\\""" text
              orchard\""";
          char e = '"'; int orchard;
        }
        """);
    write(
        "m/src/main/resources/m.properties",
        "# orchard\na.orchard=x\nb = two \\\n  lines, orchard\nc=sem\\u00e9\n");
    write("m/src/main/resources/s.css", "/* a\n Seedlings */\n.tag-orchard { a: \"orchard\" }\n");
    write("m/src/main/resources/list.txt", "a\nthe orchard\n");
    write("m/src/main/resources/orchard/x.bin", "");

    assertEquals(
        List.of(
            "m/src/main/java/A.java:2: comment: tag 1",
            "m/src/main/java/A.java:3: comment: tag 1",
            "m/src/main/java/A.java:4: code: keyword 2",
            "m/src/main/java/A.java:4: value: tag 1",
            "m/src/main/java/A.java:7: value: tag 1",
            "m/src/main/java/A.java:8: code: tag 1",
            "m/src/main/resources/list.txt:2: value: tag 1",
            "m/src/main/resources/m.properties:1: comment: tag 1",
            "m/src/main/resources/m.properties:2: code: tag 1",
            "m/src/main/resources/m.properties:3: value: tag 1",
            "m/src/main/resources/m.properties:5: value: tag 2",
            "m/src/main/resources/orchard/x.bin:0: path: tag 1",
            "m/src/main/resources/s.css:2: comment: view name 1",
            "m/src/main/resources/s.css:3: code: tag 1",
            "m/src/main/resources/s.css:3: value: tag 1"),
        findings().stream().map(finding -> finding.replaceFirst(" of the .*", "")).toList());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "TODO", // allowed everywhere
        "CATEGORY",
        "orchards", // inside a longer word
        "SOWN_AT",
        "RESOWN",
        "resemé",
        "Orchard", // another letter case
        "s", // too short to be recognised
        "an urgent matter", // a common word in a sentence
        "A headline that is no name",
      })
  void acceptsWhatIsNoNameOfTheSample(String text) throws IOException {
    write("m/src/main/java/A.java", "/** " + text + " */ class A { String a = \"" + text + "\"; }");

    assertEquals(List.of(), findings());
  }

  @ParameterizedTest
  @ValueSource(strings = {"urgent", "tag:urgent", "a :urgent: b"})
  void findsACommonWordThatIsUsedAsAName(String text) throws IOException {
    write("m/src/main/java/A.java", "class A { String a = \"" + text + "\"; }");

    assertEquals(1, findings().size());
  }

  @Test
  void saysWhichExceptionsWereNeeded() throws IOException {
    write("m/src/main/java/A.java", "/** An urgent TODO. */ class A {}");

    assertEquals(Set.of("TODO", "urgent"), report().usedExceptions());
  }

  @Test
  void readsOnlyProductionFiles() throws IOException {
    write("m/src/main/java/A.java", "class A {}");
    write("m/src/test/java/B.java", "class orchard {}");

    assertEquals(List.of(), findings());
  }

  @Test
  void failsWithoutSourcesOrWithAnInvalidSample() throws IOException {
    assertThrows(IOException.class, this::findings);

    Path invalid = write("sample/invalid.toml", "[tags]\nunknown = 1\n");
    assertThrows(
        IllegalStateException.class, () -> SampleNames.ofPreferences("the sample", invalid));
  }

  @Test
  void aHiddenNameIsInNoText() {
    SampleName name = new SampleName("tag", 3, "the file", "orchard", false);

    assertFalse((name.label() + name).contains("orchard"));
  }

  private List<String> findings() throws IOException {
    return report().findings().stream().map(Object::toString).toList();
  }

  private Report report() throws IOException {
    List<SampleName> names =
        Stream.concat(
                SampleNames.ofPreferences("the sample", preferences).stream(),
                SampleNames.ofOrgFiles("the Org file", preferences, List.of(org), false).stream())
            .toList();
    return new GeneralityGuard(names, ALLOWED).scan(root, List.of("m"));
  }

  /** Returns the only finding, without the name that it shows. */
  private static String withoutText(List<String> findings) {
    assertEquals(1, findings.size());
    return findings.getFirst().replaceFirst(" \\(.*\\)$", "");
  }

  private Path write(String path, String content) throws IOException {
    Path file = root.resolve(path);
    Files.createDirectories(file.getParent());
    return Files.writeString(file, content);
  }
}
