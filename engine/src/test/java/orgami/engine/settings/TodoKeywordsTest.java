package orgami.engine.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;

/** The neighbours of a state, as the source of {@code org-todo} gives them. */
class TodoKeywordsTest {
  private static final String SEQUENCES = "#+TODO: A B | C D\n#+TODO: E | F\n";
  private static final String TYPES = "#+TYP_TODO: Ann Ben | Gone Left\n#+TODO: E | F\n";
  private static final String OPEN = "#+TODO: A B |\n#+TODO: E | F\n";
  private static final String SAME = "#+TODO: S A | X\n#+TYP_TODO: S B | Y Z\n";

  @ParameterizedTest
  @CsvSource(
      nullValues = "-",
      value = {
        "-, A",
        "A, B",
        "B, C",
        "C, D",
        "D, -",
        "E, F",
        "F, -",
        "unknown, A",
      })
  void nextInASequence(String current, String next) {
    assertNext(SEQUENCES, current, next);
  }

  /** From any type the task is done, also from a done state that is not the last one. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "-",
      value = {"-, Ann", "Ann, Gone", "Ben, Gone", "Gone, Gone", "Left, -", "E, F"})
  void nextInASetOfTypes(String current, String next) {
    assertNext(TYPES, current, next);
  }

  /** Without a done state of its own, a sequence runs into the next one. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "-",
      value = {"A, B", "B, E", "E, F"})
  void nextInASequenceWithoutDoneState(String current, String next) {
    assertNext(OPEN, current, next);
  }

  /** The set of types comes first, so its rules hold for the keywords of the other one. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "-",
      value = {"S, Y", "B, Y", "A, Y", "X, -"})
  void sequencesWithTheSameFirstKeyword(String current, String next) {
    assertNext(SAME, current, next);
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "-",
      value = {"-, A, F", "A, B, -", "D, E, C", "F, -, E"})
  void neighboursInTheWholeList(String current, String following, String preceding) {
    TodoKeywords keywords = keywords(SEQUENCES);

    assertEquals(Optional.ofNullable(following), keywords.following(Optional.ofNullable(current)));
    assertEquals(Optional.ofNullable(preceding), keywords.preceding(Optional.ofNullable(current)));
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "-",
      value = {"-, C", "A, C", "D, C", "E, F"})
  void finished(String current, String done) {
    assertEquals(Optional.of(done), keywords(SEQUENCES).finished(Optional.ofNullable(current)));
  }

  @Test
  void aFileWithoutKeywordsHasNoState() {
    TodoKeywords none = keywords("#+TODO:\n");

    assertEquals(Optional.empty(), none.next(Optional.empty()));
    assertEquals(Optional.empty(), none.following(Optional.empty()));
    assertEquals(Optional.empty(), none.finished(Optional.empty()));
  }

  private static void assertNext(String lines, String current, String next) {
    assertEquals(Optional.ofNullable(next), keywords(lines).next(Optional.ofNullable(current)));
  }

  private static TodoKeywords keywords(String lines) {
    return Files.file("x.org", "", lines).settings().keywords();
  }
}
