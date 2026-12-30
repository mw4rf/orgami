package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.preferences.PreferenceProblem.Severity;

/** The names that a user writes are never changed: a problem says what is in the way. */
class WrittenNamesTest {
  private static final String CHARACTER =
      "the name of a file cannot have the character %s on Windows";
  private static final String DEVICE =
      "%s is a name that Windows keeps for a device, not for a file";

  private static List<PreferenceProblem> problems(String text) {
    return new PreferencesReader().read(text).problems();
  }

  private static void assertProblem(String text, Severity severity, String expected) {
    List<PreferenceProblem> found = problems(text);
    assertEquals(1, found.size(), text);
    assertEquals(expected, found.getFirst().what().english());
    assertEquals(severity, found.getFirst().severity());
  }

  /** Whatever they name is a new file. */
  @ParameterizedTest
  @ValueSource(strings = {"notes", "notes.daily", "notes.weekly", "notes.monthly", "notes.yearly"})
  void aPatternThatNotEverySystemTakesIsAnError(String table) {
    String key = table + ".file_name = ";
    assertProblem(key + "'{yyyy}: a.org'", Severity.ERROR, CHARACTER.formatted(":"));
    assertProblem(key + "'{yyyy}?.org'", Severity.ERROR, CHARACTER.formatted("?"));
    assertProblem(key + "'Con.{yyyy}.org'", Severity.ERROR, DEVICE.formatted("Con"));
    assertProblem(
        key + "'{yyyy}.org '",
        Severity.ERROR,
        "the name of a file cannot end with a dot or a space on Windows");
    assertProblem(
        key + "'" + "a".repeat(260) + "'",
        Severity.ERROR,
        "the name of a file cannot have more than 255 bytes");
  }

  @Test
  void theFoldersOfAPatternAreLookedAtToo() {
    assertProblem(
        "notes.daily.file_name = 'aux/{dd}.org'", Severity.ERROR, DEVICE.formatted("aux"));
    assertEquals(List.of(), problems("notes.daily.file_name = '../{yyyy}/./{MM}-{dd}.org'"));
  }

  /** What they name may be there, and is used as it is. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          ical.output = '~/a: b/nul.ics'            | nul
          archive.location = 'x/con.org::* Old'     | con
          notes.daily.datetree_file = 'x/LPT1.org'  | LPT1
          notes.yearly.datetree_file = 'aux.org'    | aux
          capture.template = [{ name = "a", target = { file = 'prn.org' } }]     | prn
          capture.template = [{ name = "a", target = { datetree = 'com9.org' } }] | com9
          """)
  void thePathOfAFileIsAWarning(String text, String word) {
    assertProblem(text, Severity.WARNING, DEVICE.formatted(word));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "archive.location = '%s_archive::'",
        "archive.location = '::* Con: a?'",
        "archive.location = '100%%.org::'",
        "ical.output = '~/a.ics'",
        // Files that are there.
        "notes.daily.also_named = ['{yyyy}: a.org']"
      })
  void whatNamesNoSuchFileIsLeftAlone(String text) {
    assertEquals(List.of(), problems(text));
  }
}
