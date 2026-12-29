package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.operations.CaptureEntry.Position;
import orgami.engine.operations.CaptureEntry.Target;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.StructureDigest.Property;
import orgami.store.WriteResult;

/** What Emacs has no equivalent of in a capture, and what orgami refuses. */
class CaptureEntryTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Target PLAN = new Target.UnderOutline(List.of("Plan"));

  /** Returns the new text, or what the operation answers instead. */
  private static Object result(Operation operation, String preferences, String text) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return switch (Harness.run(operation, Harness.file(read, text), 0, read, NOW)) {
      case Harness.Result.Written(var after, var _) -> after.text();
      case Harness.Result.Unwritten(Outcome.Refused(Refusal reason, int _)) -> reason;
      case Harness.Result.Unwritten(Outcome outcome) -> outcome;
      case Harness.Result.Stopped(var failures) -> failures;
    };
  }

  private static Object capture(NewEntry entry, String preferences, String text) {
    return result(new CaptureEntry(PLAN, Position.FIRST, entry), preferences, text);
  }

  private static NewEntry entry(
      String title, Optional<PlannedDate> scheduled, List<Property> properties, String body) {
    return new NewEntry(
        Optional.empty(),
        Optional.empty(),
        title,
        List.of(),
        scheduled,
        Optional.empty(),
        properties,
        body);
  }

  private static NewEntry with(String key, String value) {
    return entry("New", Optional.empty(), List.of(new Property(key, value)), "");
  }

  private static NewEntry body(String text) {
    return entry("New", Optional.empty(), List.of(), text);
  }

  private static Optional<PlannedDate> date(int year, int month, int day) {
    return Optional.of(PlannedDate.of(When.day(new OrgDate(year, month, day))));
  }

  /** The title of each headline, in order, after a capture by date on 5 March. */
  private static List<String> byDate(NewEntry entry, String text) {
    Object after = result(new CaptureEntry(PLAN, Position.BY_DATE_DESC, entry), "", text);
    return ((String) after)
        .lines()
        .filter(line -> line.startsWith("*"))
        .map(line -> line.replaceFirst("\\*+ (?:(?:TODO|DONE) )?", ""))
        .toList();
  }

  private static final NewEntry MARCH_5 = entry("New", date(2024, 3, 5), List.of(), "");

  @Test
  void byDateGoesFromTheLatestToTheEarliest() {
    String text =
        """
        * Plan
        ** TODO a
        SCHEDULED: <2024-03-09 Sat>
        *** child
        SCHEDULED: <2024-01-01 Mon>
        ** TODO b
        SCHEDULED: <2024-03-01 Fri>
        * End
        """;
    assertEquals(List.of("Plan", "a", "child", "New", "b", "End"), byDate(MARCH_5, text));
    NewEntry latest = entry("New", date(2024, 4, 1), List.of(), "");
    assertEquals(List.of("Plan", "New", "a", "child", "b", "End"), byDate(latest, text));
    NewEntry earliest = entry("New", date(2024, 2, 1), List.of(), "");
    assertEquals(List.of("Plan", "a", "child", "b", "New", "End"), byDate(earliest, text));
  }

  @Test
  void byDateKeepsTheOrderOfOneDay() {
    String text =
        """
        * Plan
        ** a
        SCHEDULED: <2024-03-05 Tue 18:00>
        ** b
        SCHEDULED: <2024-03-05 Tue 08:00>
        ** c
        SCHEDULED: <2024-03-04 Mon>
        """;
    assertEquals(List.of("Plan", "a", "b", "New", "c"), byDate(MARCH_5, text));
  }

  @Test
  void byDatePutsWhatHasNoDateFirst() {
    String text =
        """
        * Plan
        ** a
        ** b
        [2024-01-01 Mon]
        ** c
        SCHEDULED: <2024-03-09 Sat>
        """;
    assertEquals(List.of("Plan", "a", "b", "New", "c"), byDate(NewEntry.titled("New"), text));
    assertEquals(List.of("Plan", "a", "b", "c", "New"), byDate(MARCH_5, text));
  }

  @Test
  void byDateComesBeforeTheClosedOnes() {
    String closed =
        """
        * Plan
        ** TODO a
        SCHEDULED: <2024-03-09 Sat>
        ** DONE b
        SCHEDULED: <2024-03-08 Fri>
        ** DONE c
        """;
    assertEquals(List.of("Plan", "a", "New", "b", "c"), byDate(MARCH_5, closed));
    assertEquals(
        List.of("Plan", "New", "a"),
        byDate(NewEntry.titled("New"), "* Plan\n** DONE a\nSCHEDULED: <2024-03-09 Sat>\n"));
  }

  /** The scheduled date, else the deadline, else the first active timestamp. */
  @Test
  void byDateReadsTheFirstActiveDate() {
    String text =
        """
        * Plan
        ** a
        DEADLINE: <2024-01-01 Mon> SCHEDULED: <2024-03-09 Sat>
        ** b
        DEADLINE: <2024-03-08 Fri>
        ** c
        [2024-03-01 Fri] <2024-03-07 Thu>--<2024-03-08 Fri>
        ** d <2024-03-04 Mon>
        """;
    assertEquals(
        List.of("Plan", "a", "b", "c", "New", "d <2024-03-04 Mon>"), byDate(MARCH_5, text));
    assertEquals(
        List.of("Plan", "a", "b", "c", "New", "d <2024-03-04 Mon>"),
        byDate(body("At <2024-03-05 Tue>."), text));
  }

  @Test
  void byDateWorksAtTheTopLevelAndWithoutSiblings() {
    CaptureEntry top = new CaptureEntry(new Target.TopLevel(), Position.BY_DATE_DESC, MARCH_5);
    String stamp = "* New\nSCHEDULED: <2024-03-05 Tue>\n";
    assertEquals(
        "* a\n<2024-03-09 Sat>\n" + stamp + "* b\n<2024-03-01 Fri>\n",
        result(top, "", "* a\n<2024-03-09 Sat>\n* b\n<2024-03-01 Fri>\n"));
    assertEquals(List.of("Plan", "New"), byDate(MARCH_5, "* Plan\nText.\n"));
  }

  @Test
  void theTextOfTheParentStays() {
    String text = "* Plan\nSCHEDULED: <2024-03-05 Tue>\n:LOGBOOK:\n:END:\nText.";
    for (Position position : Position.values()) {
      assertEquals(
          text + "\n** New\n",
          result(new CaptureEntry(PLAN, position, NewEntry.titled("New")), "", text));
    }
  }

  @Test
  void refusesATargetThatIsNotOneHeading() {
    NewEntry entry = NewEntry.titled("New");
    assertEquals(Refusal.TARGET_NOT_FOUND, capture(entry, "", "* Other\n** Plan\n"));
    assertEquals(Refusal.SEVERAL_TARGETS, capture(entry, "", "* Plan\n* TODO Plan\n"));
    // The tree would be under a heading that is not there.
    CaptureEntry tree =
        new CaptureEntry(
            new Target.InDateTree(LocalDate.of(2024, 2, 29), List.of()), Position.FIRST, entry);
    assertEquals(
        Refusal.TARGET_NOT_FOUND, result(tree, "", ":PROPERTIES:\n:DATE_TREE: t\n:END:\n* a\n"));
    CaptureEntry old =
        new CaptureEntry(
            new Target.InDateTree(LocalDate.of(999, 1, 1), List.of()), Position.FIRST, entry);
    assertEquals(Refusal.INVALID_DATE, result(old, "", "* a\n"));
  }

  @Test
  void refusesAHeadlineThatIsNotTheOneMeant() {
    String text = "* Plan\n";
    for (String title : List.of("TODO x", "x :a:", "[#A] x", "COMMENT x")) {
      assertEquals(
          Refusal.HEADLINE_READ_DIFFERENTLY, capture(NewEntry.titled(title), "", text), title);
    }
    assertEquals(Refusal.TITLE_OF_SEVERAL_LINES, capture(NewEntry.titled("a\n* b"), "", text));
    NewEntry unknown =
        new NewEntry(
            Optional.of("NONE"),
            Optional.empty(),
            "New",
            List.of(),
            Optional.empty(),
            Optional.empty(),
            List.of(),
            "");
    assertEquals(Refusal.UNKNOWN_STATE, capture(unknown, "", text));
  }

  /** Found by the fuzzer (seed 6000014827): without its tab the title above would be a keyword. */
  @Test
  void refusesToMakeATaskOfTheHeadlineAbove() {
    CaptureEntry tree =
        new CaptureEntry(
            new Target.InDateTree(LocalDate.of(2024, 2, 29), List.of()),
            Position.FIRST,
            NewEntry.titled("New"));
    assertEquals(Refusal.HEADLINE_READ_DIFFERENTLY, result(tree, "", "* TODO\t\n"));
    CreateDay day = new CreateDay(LocalDate.of(2024, 2, 29));
    assertEquals(Refusal.HEADLINE_READ_DIFFERENTLY, result(day, "", "* TODO\t\n"));
    assertEquals(
        "* a\n* 2024\n** 2024-02 February\n*** 2024-02-29 Thursday\n", result(day, "", "* a\t\n"));
    assertEquals(
        "* a\n* 2024\n** 2024-02 February\n*** 2024-02-29 Thursday\n**** New\n",
        result(tree, "", "* a\t\n"));
  }

  @Test
  void refusesPropertiesAsTheirOwnOperationDoes() {
    String text = "* Plan\n:PROPERTIES:\n:ID: x\n:END:\n";
    assertEquals(Refusal.INVALID_PROPERTY_NAME, capture(with("a b", "1"), "", text));
    assertEquals(Refusal.PROPERTY_IS_STATE, capture(with("TODO", "DONE"), "", text));
    assertEquals(Refusal.PROPERTY_VALUE_OF_SEVERAL_LINES, capture(with("A", "1\n2"), "", text));
    assertEquals(Refusal.INVALID_PROPERTY_VALUE, capture(with("Effort", "soon"), "", text));
    assertEquals(Refusal.INVALID_ID, capture(with("ID", "a b"), "", text));
    assertEquals(Refusal.ID_ALREADY_USED, capture(with("ID", "x"), "", text));
    assertEquals(
        text + "** New\n:PROPERTIES:\n:ID:       y\n:END:\n", capture(with("ID", "y"), "", text));
  }

  @Test
  void refusesDatesThatDoNotExist() {
    assertEquals(
        Refusal.INVALID_DATE,
        capture(entry("New", date(2024, 2, 30), List.of(), ""), "", "* Plan\n"));
  }

  @Test
  void refusesATextThatIsSomethingElse() {
    String text = "* TODO Plan\n";
    for (String body : List.of("SCHEDULED: <2024-02-29 Thu>", ":PROPERTIES:\n:A: 1\n:END:")) {
      assertEquals(Refusal.BODY_READ_DIFFERENTLY, capture(body(body), "", text), body);
    }
    assertEquals(Refusal.BODY_CHANGES_KEYWORDS, capture(body("#+TODO: A | B"), "", text));
    assertEquals(Refusal.CARRIAGE_RETURN, capture(body("a\rb"), "", text));
    assertEquals("* TODO Plan\n** New\na\nb\n", capture(body("a\r\nb\r\n"), "", text));
    assertEquals(Refusal.COOKIES_IN_BODY, capture(body("- a [1/2]"), "", text));
    assertEquals(
        Refusal.UNUSUAL_INDENTATION,
        capture(body("[fn:1] note"), "format.adapt_indentation = true", text));
  }

  /** What is shown before is what is written. */
  @Test
  void previewHasTheLinesThatAreWritten() {
    CaptureEntry capture =
        new CaptureEntry(
            new Target.InDateTree(LocalDate.of(2024, 2, 29), List.of()),
            Position.LAST,
            entry("New", date(2024, 3, 5), List.of(new Property("A", "1")), "Text.\n\n"));
    String text = "* 2024\n";
    CaptureEntry.Preview preview = preview(capture, text).orElseThrow();
    assertEquals(List.of("** 2024-02 February", "*** 2024-02-29 Thursday"), preview.created());
    assertEquals(
        text
            + String.join(
                "\n", Stream.concat(preview.created().stream(), preview.lines().stream()).toList())
            + "\n",
        result(capture, "", text));
    CaptureEntry missing = new CaptureEntry(PLAN, Position.LAST, NewEntry.titled("New"));
    assertEquals(Optional.empty(), preview(missing, text));
  }

  private static Optional<CaptureEntry.Preview> preview(CaptureEntry capture, String text) {
    return capture.preview(
        new Situation(
            Harness.file(Preferences.DEFAULTS, text),
            OptionalInt.empty(),
            Preferences.DEFAULTS,
            NOW));
  }

  @TempDir Path directory;

  /** Emacs creates the directory; orgami does not (plan/FIDELITY.md, deviations). */
  @Test
  void refusesANewFileInANewDirectory() {
    CaptureEntry capture =
        new CaptureEntry(new Target.TopLevel(), Position.FIRST, NewEntry.titled("New"));
    try (Session session = Session.of(directory, Preferences.DEFAULTS, "* A\n")) {
      Map<String, String> before = Session.tree(session.org);
      WriteResult result =
          session
              .coordinator
              .submit(session.request(FileChange.onFile("sub/new.org", capture), NOW))
              .join();
      assertInstanceOf(WriteResult.Refused.class, result);
      assertEquals(before, Session.tree(session.org));
      assertFalse(Files.exists(session.org.resolve("sub")));
    }
  }

  @Test
  void descriptionsHaveNoContent() {
    String text =
        new CaptureEntry(
                new Target.UnderOutline(List.of("secret")),
                Position.FIRST,
                entry("secret", Optional.empty(), List.of(new Property("secret", "x")), "secret"))
            .toString();
    assertFalse(text.contains("secret"), text);
    Target tree = new Target.InDateTree(LocalDate.of(2024, 2, 29), List.of("secret"));
    assertFalse(tree.toString().contains("secret"));
    assertTrue(new CaptureEntry.Preview(List.of("secret"), List.of()).toString().contains("1"));
    assertFalse(
        new CaptureEntry.Preview(List.of("secret"), List.of("secret"))
            .toString()
            .contains("secret"));
    assertThrows(IllegalArgumentException.class, () -> new Target.UnderOutline(List.of()));
  }
}
