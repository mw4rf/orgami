package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static orgami.checks.GeneralityGuard.Where.EVERYWHERE;
import static orgami.checks.GeneralityGuard.Where.IN_SENTENCES;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import orgami.checks.GeneralityGuard.Allowed;
import orgami.checks.GeneralityGuard.Finding;
import orgami.checks.GeneralityGuard.Report;

/**
 * Production code knows no name of the sample configurations (AGENTS.md §2 rule 7, DEC-026).
 *
 * <p>The names are read from the samples when the test runs; {@link GeneralityGuard} states what
 * counts as an appearance. A name of {@code demo.org} is never shown, only its kind and its rank.
 *
 * <p>A finding is a leak until shown otherwise: take the name out of the code. Only if the word is
 * there for a reason that has nothing to do with the sample does it get a line in {@link #ALLOWED}.
 * Never add a name there that a finding does not show: it comes from the demo file.
 */
class GeneralityTest {
  /** Names of the samples that are not specific to them, each with its reason. */
  static final List<Allowed> ALLOWED =
      List.of(
          // Org's vocabulary
          new Allowed("TODO", EVERYWHERE, "Org's default keyword, and #+TODO:"),
          new Allowed("DONE", EVERYWHERE, "Org's default keyword"),
          new Allowed(
              "NEXT",
              EVERYWHERE,
              "constant of JavaFX, and of the queries on dates; in Org's default of"
                  + " org-stuck-projects"),
          new Allowed("LOGBOOK", EVERYWHERE, "Org's drawer for clocks and notes"),
          new Allowed("PROPERTIES", EVERYWHERE, "Org's property drawer"),
          new Allowed("CATEGORY", EVERYWHERE, "Org's special property"),
          new Allowed("ID", EVERYWHERE, "property of org-id"),
          new Allowed("LAST_REPEAT", EVERYWHERE, "property that Org writes at a repetition"),
          new Allowed("STYLE", EVERYWHERE, "property of org-habit"),
          new Allowed("org_archive", EVERYWHERE, "Org's extension of an archive"),
          // Defaults and built-in views of plan/CONFIG.md and plan/UI.md
          new Allowed("org", EVERYWHERE, "Org itself, and the default root ~/org"),
          new Allowed("notes", EVERYWHERE, "default of notes.roots, and notes in general"),
          new Allowed("journal", EVERYWHERE, "default of notes.daily.directory, store's journal"),
          new Allowed("journal.org", EVERYWHERE, "default of notes.daily.datetree_file"),
          new Allowed("orgami.ics", EVERYWHERE, "default of ical.output"),
          new Allowed("Deadlines", EVERYWHERE, "built-in view"),
          new Allowed("dead:any and not done", EVERYWHERE, "query of the built-in view Deadlines"),
          // Words of the interface for what Org has
          new Allowed("agenda", EVERYWHERE, "Org's agenda"),
          new Allowed("Agenda", EVERYWHERE, "Org's agenda"),
          new Allowed("Notes", EVERYWHERE, "the notes of plan/UI.md"),
          new Allowed("Journal", EVERYWHERE, "daily notes, and the journal of the store"),
          new Allowed("Deadline", EVERYWHERE, "Org's DEADLINE"),
          new Allowed("Entries", EVERYWHERE, "what orgami calls Org's headings"),
          // iCalendar's vocabulary
          new Allowed("CANCELLED", EVERYWHERE, "STATUS of an event, RFC 5545 §3.8.1.11"),
          // Common words
          new Allowed("délai", IN_SENTENCES, "French for the delay of a timestamp"),
          new Allowed("client", IN_SENTENCES, "client of a network share"),
          new Allowed("recherches", IN_SENTENCES, "French for searches"),
          new Allowed("urgent", IN_SENTENCES, "English word"),
          new Allowed("important", IN_SENTENCES, "English word"),
          new Allowed("Hours", IN_SENTENCES, "English word"),
          new Allowed("Label", IN_SENTENCES, "class of JavaFX"),
          new Allowed("Case", IN_SENTENCES, "English word: letter case"),
          new Allowed("Waiting", IN_SENTENCES, "English word"),
          new Allowed("PT", IN_SENTENCES, "first word of a typeface, PT Serif"));

  private static final String EXAMPLES = "plan/examples/";
  private static final String SECOND_SAMPLE = "fixtures/second-sample/";

  private static List<SampleName> names;
  private static Report report;

  @BeforeAll
  static void scan() throws IOException {
    Path root = Repository.root();
    Path preferences = root.resolve(EXAMPLES + "preferences.toml");
    Path second = root.resolve(SECOND_SAMPLE + "preferences.toml");
    names = new ArrayList<>();
    names.addAll(SampleNames.ofPreferences("the preferences sample", preferences));
    names.addAll(SampleNames.ofPreferences("the second preferences sample", second));
    names.addAll(
        SampleNames.ofOrgFiles(
            "the second workspace",
            second,
            SampleNames.orgFiles(root.resolve(SECOND_SAMPLE + "workspace")),
            true));
    // Last, so that a name which is also in a public sample is reported from there.
    names.addAll(
        SampleNames.ofOrgFiles(
            "the demo file", preferences, List.of(root.resolve(EXAMPLES + "demo.org")), false));
    List<String> modules =
        Stream.of(ProductionModule.values()).map(module -> module.project).toList();
    report = new GeneralityGuard(names, ALLOWED).scan(root, modules);
  }

  @Test
  void productionCodeHasNoNameOfASample() {
    if (!report.findings().isEmpty()) {
      fail(
          "Names of the sample configurations in production code (DEC-026):\n  "
              + report.findings().stream()
                  .map(Object::toString)
                  .collect(Collectors.joining("\n  ")));
    }
  }

  /**
   * The documentation for the user is as general. One page is about the second sample, which is
   * invented: only the names of the other files are looked for there.
   */
  @Test
  void documentationHasNoNameOfASample() throws IOException {
    Path root = Repository.root();
    Path docs = root.resolve("docs");
    Path example = docs.resolve("adapting.md");
    List<Path> others;
    try (Stream<Path> files = Files.walk(docs)) {
      others = files.filter(Files::isRegularFile).filter(f -> !f.equals(example)).sorted().toList();
    }
    List<SampleName> withoutSecond =
        names.stream().filter(name -> !name.sample().startsWith("the second")).toList();
    List<Finding> found = new ArrayList<>();
    found.addAll(new GeneralityGuard(names, ALLOWED).scanFiles(root, docs, others).findings());
    found.addAll(
        new GeneralityGuard(withoutSecond, ALLOWED)
            .scanFiles(root, docs, List.of(example))
            .findings());

    assertEquals(
        "", found.stream().map(Object::toString).collect(Collectors.joining("\n")), "DEC-026");
  }

  /** An exception that nothing needs would hide a leak to come. */
  @Test
  void everyExceptionIsNeeded() {
    Set<String> unused =
        ALLOWED.stream().map(Allowed::name).collect(Collectors.toCollection(TreeSet::new));
    unused.removeAll(report.usedExceptions());

    assertEquals(Set.of(), unused, "remove them from ALLOWED");
  }

  /** Without this, a reader that finds nothing in a sample would leave the guard green. */
  @Test
  void everySampleGivesNamesOfTheExpectedKinds() {
    assertKinds(
        "the preferences sample",
        List.of("keyword", "tag", "property key", "view name", "template name", "area name"));
    assertKinds(
        "the second preferences sample",
        List.of("keyword", "tag", "property key", "view name", "template name", "area name"));
    assertKinds(
        "the second workspace", List.of("tag", "property key", "category", "link abbreviation"));
    assertKinds("the demo file", List.of("property key", "category", "drawer", "file or folder"));
  }

  @Test
  void aNameOfTheDemoFileIsNeverShown() {
    List<SampleName> hidden =
        names.stream().filter(name -> name.sample().equals("the demo file")).toList();

    assertTrue(!hidden.isEmpty() && hidden.stream().noneMatch(SampleName::isPublic));
  }

  private static void assertKinds(String sample, List<String> expected) {
    Set<String> found =
        names.stream()
            .filter(name -> name.sample().equals(sample))
            .map(SampleName::kind)
            .collect(Collectors.toSet());
    Set<String> missing = new TreeSet<>(expected);
    missing.removeAll(found);

    assertEquals(Set.of(), missing, "kinds without a name in " + sample);
  }
}
