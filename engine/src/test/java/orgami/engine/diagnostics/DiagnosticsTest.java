package orgami.engine.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.engine.Files;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** Places are written "line:column-column", from 1 for the line and from 0 for the columns. */
class DiagnosticsTest {
  /** The columns were counted by a script that shares nothing with the engine. */
  @Test
  void eachDiagnosticHasItsPlace() {
    List<Diagnostic> found =
        found(
            Files.resource("/synthetic/diagnostics.toml"),
            Files.resource("/synthetic/diagnostics.org"));

    assertEquals(
        List.of(
            "INVALID_PROPERTY 2:8-12",
            "SETUP_FILE_IGNORED 6:13-29",
            "INVALID_PROPERTY 8:18-22",
            "INVALID_PROPERTY 11:20-24",
            "PROBABLE_KEYWORD 13:2-6",
            "PROBABLE_KEYWORD 14:2-6",
            "UNKNOWN_TAG 14:68-75",
            "INVALID_PROPERTY 19:8-11",
            "DAY_NAME_MISMATCH 23:23-26",
            "DAY_NAME_MISMATCH 25:43-46",
            "DAY_NAME_MISMATCH 27:21-24",
            "DAY_NAME_MISMATCH 27:57-61",
            "PLANNING_IN_BODY 31:2-37",
            "DUPLICATE_ID 36:5-41",
            "DUPLICATE_ID 40:5-41",
            "PLANNING_LETTER_CASE 43:0-54",
            "PLANNING_LETTER_CASE 45:28-54",
            "PRIORITY_LETTER_CASE 46:2-6",
            "UNKNOWN_TAG 47:19-24",
            "DAY_NAME_MISMATCH 48:20-23",
            "PLANNING_IN_BODY 50:0-27",
            "DIARY_EXPRESSION 51:0-21"),
        found.stream().map(DiagnosticsTest::place).toList());
    // These have tests of their own.
    assertEquals(
        EnumSet.complementOf(
            EnumSet.of(Kind.UNREADABLE_HABIT, Kind.TAG_EXPRESSION, Kind.GROUP_CONTAINS_ITSELF)),
        found.stream().map(Diagnostic::kind).collect(Collectors.toSet()));
  }

  /** plan/examples/DEMO-NOTES.md: one line shaped like planning, and six French day names. */
  @Test
  void theDemoFileHasTheDiagnosticsOfItsNotes() {
    List<Diagnostic> found =
        found(Files.resource("/demo/preferences.toml"), Files.resource("/demo/demo.org"));

    assertEquals(List.of(419), lines(found, Kind.PLANNING_IN_BODY));
    assertEquals(List.of(284, 290, 290, 1124, 1129, 1129), lines(found, Kind.DAY_NAME_MISMATCH));
    assertEquals(
        Set.of(Kind.PLANNING_IN_BODY, Kind.DAY_NAME_MISMATCH, Kind.PROBABLE_KEYWORD),
        found.stream().map(Diagnostic::kind).collect(Collectors.toSet()));
  }

  @Test
  void aDismissedWordIsNoProbableKeyword() {
    String preferences = Files.resource("/demo/preferences.toml");
    String dismissed = "\n[diagnostics]\nnot_keywords = [\"ALBA\", \"CPH\"]\n";
    String demo = Files.resource("/demo/demo.org");

    Set<String> words =
        found(preferences + dismissed, demo).stream()
            .filter(diagnostic -> diagnostic.kind() == Kind.PROBABLE_KEYWORD)
            .map(d -> demo.substring(d.span().start(), d.span().end()))
            .collect(Collectors.toSet());

    assertEquals(Set.of("CNALBA"), words);
  }

  /** 2026-12-02 is a Wednesday. */
  @ParameterizedTest
  @CsvSource({
    "en, Wed, true",
    "en, wed., true",
    "en, mer., false",
    "en, Wednesday, false",
    "fr, mer., true",
    "fr, Mer, true",
    "fr, Wed, false",
    "de, Mi, true",
  })
  void aDayNameIsThatOfTheLanguage(String language, String name, boolean right) {
    List<Diagnostic> found =
        found(
            "format.day_names = \"" + language + "\"",
            "* a <2026-12-02 " + name + ">\n* b <2026-12-02>\n* c <2026-12-02 10:00 +1w>\n");

    assertEquals(right ? List.of() : List.of(1), lines(found, Kind.DAY_NAME_MISMATCH));
  }

  /** Java has no data for this one, and would give English names. */
  @Test
  void nothingIsSaidOfALanguageThatJavaDoesNotKnow() {
    assertEquals(List.of(), found("format.day_names = \"tlh\"", "* a <2026-12-02 Ven>\n"));
  }

  @Test
  void aTextThatIsNoTimestampHasNoWrongDayName() {
    assertEquals(
        List.of(),
        found(
            "",
            """
            # <2026-12-02 Mon>
            #+begin_example
            <2026-12-02 Mon>
            DEADLINE: <2026-12-02 Mon>
            #+end_example
            * a =<2026-12-02 Mon>=
            """));
  }

  /** The agenda does not list them, but the user reads them. */
  @Test
  void theTimestampsOfKeywordLinesAreRead() {
    assertEquals(
        List.of(1, 3),
        lines(
            found(
                "",
                "#+DATE: <2026-12-02 Mon>\n* a\n  #+PLOT: x [2026-12-02 Tue]--[2026-12-03 Thu]\n"
                    + "#+DATE: <2026-12-02 Wed>\n"),
            Kind.DAY_NAME_MISMATCH));
  }

  @Test
  void theFileTagsAreComparedWithTheOfferedOnes() {
    assertEquals(
        List.of("UNKNOWN_TAG 2:15-16", "UNKNOWN_TAG 2:19-21", "UNKNOWN_TAG 4:12-13"),
        found("", "#+TAGS: a\n#+filetags: :a:b: :cc:ARCHIVE:\n* x\n#+FILETAGS: d\n").stream()
            .map(DiagnosticsTest::place)
            .toList());
    assertEquals(List.of(), found("", "#+FILETAGS: :b:\n"));
  }

  /** The first word decides for the whole line, and a word without date hides none. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "SCHEDULED: <2026-12-02> DEADLINE: <2026-12-03> |",
        "SCHEDULED: <2026-12-02> deadline: |",
        "scheduled: |",
        "scheduled: DEADLINE: <2026-12-03> | 2:11-33",
        "Closed: [2026-12-02] | 2:0-20",
        "CLOSED: [2026-12-02] deadline: <2026-12-03> SCHEDULED: <2026-12-03> | 2:21-43",
      })
  void theDatesThatTheAgendaMissesAreReported(String line, String place) {
    assertEquals(
        place == null ? List.of() : List.of("PLANNING_LETTER_CASE " + place),
        found("", "* TODO a\n" + line + "\n").stream().map(DiagnosticsTest::place).toList());
  }

  @Test
  void theDatesBeforeTheFirstHeadlineAreRead() {
    assertEquals(
        List.of(
            "DAY_NAME_MISMATCH 1:12-15", "PLANNING_IN_BODY 2:0-27", "DAY_NAME_MISMATCH 2:23-26"),
        found("", "<2026-12-02 Mon>\nSCHEDULED: <2026-12-02 Tue> \n").stream()
            .map(DiagnosticsTest::place)
            .toList());
  }

  @Test
  void aDiagnosticHasNoContentAndAKeyThatExplainsIt() {
    Diagnostic found = found("", "SCHEDULED: <2026-12-02 Secret>\n").getFirst();

    assertFalse(found.toString().contains("Secret"));
    assertEquals("diagnostic.planning-in-body", found.kind().key());
    assertEquals(Kind.values().length, Stream.of(Kind.values()).map(Kind::key).distinct().count());
  }

  /** What Org refuses, only as long as a list has the entry (oracle agenda/habits-refused.org). */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "* TODO a | <2026-12-02 .+2d> | habit |",
        "* TODO a | <2026-12-02 .+2d/4d> | habit |",
        "* TODO a | <2026-12-02> | other |",
        "* TODO a | <2026-12-02> | habit | 4",
        "* TODO a | <%%(diary-float t 3 2)> | habit | 4",
        "* a | <2026-12-02> | habit | 4",
        "* TODO a | <2026-12-02 .+2h> | habit | 4",
        "* TODO a | <2026-12-02 .+4d/2d> | habit | 4",
        "* DONE a | <2026-12-02> | habit |",
        "* TODO a :ARCHIVE: | <2026-12-02> | habit |",
        "* COMMENT a | <2026-12-02> | habit |",
      })
  void aHabitThatOrgRefusesIsReported(String headline, String date, String style, Integer line) {
    String text =
        headline + "\nSCHEDULED: " + date + "\n:PROPERTIES:\n:STYLE: " + style + "\n:END:\n";

    assertEquals(
        line == null ? List.of() : List.of(line), lines(found("", text), Kind.UNREADABLE_HABIT));
  }

  @Test
  void groupsOfTagsThatEmacsReadsOtherwise() {
    assertEquals(
        List.of("TAG_EXPRESSION 1:14-19", "TAG_EXPRESSION 2:8-16"),
        found("", "#+TAGS: [ g : {p.+} ]\n#+TAGS: {q_.}(k) x\n").stream()
            .map(DiagnosticsTest::place)
            .toList());
    // One of the two groups is in the preferences.
    assertEquals(
        List.of("GROUP_CONTAINS_ITSELF 2:10-14", "GROUP_CONTAINS_ITSELF 3:10-11"),
        found(
                "[[tags.group]]\nparent = \"b\"\ntags = [\"a\"]\n",
                "#+TAGS: [ x : a ]\n#+TAGS: { a(k) : b }\n#+TAGS: [ c\n#+TAGS: : c ]\n")
            .stream()
            .map(DiagnosticsTest::place)
            .toList());
  }

  private static List<Diagnostic> found(String preferences, String text) {
    Preferences read = Files.preferences(preferences);
    OrgFile file = Files.file("x.org", preferences, text);
    FileIndex index = FileIndex.of(file);
    return WorkspaceDiagnostics.of(WorkspaceIndex.of(List.of(index)), read).all();
  }

  private static String place(Diagnostic diagnostic) {
    assertEquals(diagnostic.start().line(), diagnostic.end().line());
    return diagnostic.kind()
        + " "
        + (diagnostic.start().line() + 1)
        + ":"
        + diagnostic.start().column()
        + "-"
        + diagnostic.end().column();
  }

  private static List<Integer> lines(List<Diagnostic> found, Kind kind) {
    return found.stream()
        .filter(diagnostic -> diagnostic.kind() == kind)
        .map(diagnostic -> diagnostic.start().line() + 1)
        .toList();
  }

  /** The order of the arguments can make a date that there is not. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "%%(diary-float t 4 2) x | |",
        "<%%(diary-float t 4 2)> | |",
        "%%(diary-float t 4) x | | 2",
        "<%%(secret 4)> | | 2",
        "%%(diary-float t 4) x | agenda.skip_deadline_if_done = true | 2",
      })
  void theExpressionsThatAreNotReadAreReported(String line, String preferences, Integer place) {
    assertEquals(
        place == null ? List.of() : List.of(place),
        lines(
            found(preferences == null ? "" : preferences, "* a\n" + line + "\n"),
            Kind.DIARY_EXPRESSION));
  }

  /** Whatever finds it, of a file or of all of them, and nothing else goes with it. */
  @ParameterizedTest
  @EnumSource
  void aKindThatIsOffIsNotListed(Kind kind) {
    String preferences =
        Files.resource("/synthetic/diagnostics.toml")
            + "\n[[tags.group]]\nparent = \"loop\"\ntags = [\"other\"]\n";
    String text =
        "#+TAGS: [ g : {p.+} ]\n#+TAGS: [ other : loop ]\n"
            + Files.resource("/synthetic/diagnostics.org")
            + "* TODO h\nSCHEDULED: <2026-12-02 Wed>\n:PROPERTIES:\n:STYLE: habit\n:END:\n";
    List<Diagnostic> all = found(preferences, text);
    assertTrue(all.stream().anyMatch(one -> one.kind() == kind));

    List<Diagnostic> found =
        found(
            preferences.replace(
                "[diagnostics]\n", "[diagnostics]\noff = [\"" + kind.word() + "\"]\n"),
            text);

    assertEquals(
        all.stream().filter(one -> one.kind() != kind).map(DiagnosticsTest::place).toList(),
        found.stream().map(DiagnosticsTest::place).toList());
  }
}
