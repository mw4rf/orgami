package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.NotePreferences;

class EarlierNotesTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);

  private static FileOutline file(String name, String text) {
    return FileOutline.of(Files.file(ROOT.resolve(name).toString(), "", text));
  }

  private static List<String> tasks(String daily, int days, FileOutline... files) {
    NotePreferences preferences = Files.preferences("[notes.daily]\n" + daily).notes();
    return EarlierNotes.of(preferences, List.of(ROOT), List.of(files), TODAY, days).stream()
        .map(task -> task.day().getDayOfMonth() + " " + task.entry().title())
        .toList();
  }

  @Test
  void theOpenTasksWithoutDateAreListedFromTheOldestDay() {
    assertEquals(
        List.of("27 c", "27 a", "28 b"),
        tasks(
            "",
            30,
            file("journal/2024-02-28.org", "* TODO b\n"),
            file("journal/2024-02-27.org", "* TODO c\n* TODO a\n"),
            file("other.org", "* TODO x\n")));
  }

  @Test
  void whatIsPlannedDoneOrHiddenIsNot() {
    assertEquals(
        List.of("28 h", "28 i", "28 j <2024-03-01 Fri>"),
        tasks(
            "",
            30,
            file(
                "journal/2024-02-28.org",
                "* TODO a\nSCHEDULED: <2024-03-01 Fri>\n* TODO b\nDEADLINE: <2024-03-01 Fri>\n"
                    + "* TODO c\nSCHEDULED: <2024-02-20 Tue> DEADLINE: <2024-03-01 Fri>\n"
                    + "* DONE d\n* e\n* TODO f :ARCHIVE:\n* TODO COMMENT g\n"
                    + "* TODO h\nCLOSED: [2024-02-01 Thu]\n* TODO i\nText <2024-03-01 Fri>\n"
                    + "* TODO j <2024-03-01 Fri>\n")));
  }

  /** It goes with the one above, unless that one stays. */
  @Test
  void aTaskInAnotherOneIsNotListedTwice() {
    assertEquals(
        List.of("28 a", "28 e", "28 g", "28 i"),
        tasks(
            "",
            30,
            file(
                "journal/2024-02-28.org",
                "* TODO a\n** TODO b\n** c\n*** TODO d\n* DONE x\n** TODO e\n* y\n** TODO g\n"
                    + "* TODO z\nSCHEDULED: <2024-03-01 Fri>\n** TODO i\n")));
  }

  @Test
  void theDaysAreThoseBeforeToday() {
    FileOutline[] files = {
      file("journal/2024-02-26.org", "* TODO a\n"),
      file("journal/2024-02-27.org", "* TODO b\n"),
      file("journal/2024-02-28.org", "* TODO c\n"),
      file("journal/2024-02-29.org", "* TODO d\n"),
      file("journal/2024-03-01.org", "* TODO e\n")
    };
    assertEquals(List.of("28 c"), tasks("", 1, files));
    assertEquals(List.of("27 b", "28 c"), tasks("", 2, files));
    assertEquals(List.of("26 a", "27 b", "28 c"), tasks("", 3660, files));
    assertEquals(List.of(), tasks("mode = \"off\"", 30, files));
    assertThrows(IllegalArgumentException.class, () -> tasks("", 0, files));
  }

  /** {@code notes.daily.carry_over_days}: the least, what applies without the key, and the most. */
  @ParameterizedTest
  @CsvSource({"1, 1", ", 30", "3660, 3660"})
  void theFirstDayThatCounts(String written, int days) {
    int read =
        Files.preferences(written == null ? "" : "notes.daily.carry_over_days = " + written + "\n")
            .notes()
            .daily()
            .carryOverDays();
    LocalDate first = TODAY.minusDays(days);

    assertEquals(
        List.of(first.getDayOfMonth() + " in"),
        tasks(
            "",
            read,
            file("journal/" + first.minusDays(1) + ".org", "* TODO out\n"),
            file("journal/" + first + ".org", "* TODO in\n")));
  }

  /** The note is what is under the heading of the day; the heading is none of its tasks. */
  @Test
  void inADateTreeTheDayIsTheHeadingAbove() {
    assertEquals(
        List.of("27 b", "28 a", "28 c"),
        tasks(
            "mode = \"datetree\"",
            30,
            file(
                "journal.org",
                "* TODO x\n* 2024\n** 2024-02 February\n*** 2024-02-27 Tuesday\n**** TODO b\n"
                    + "*** TODO 2024-02-28 Wednesday\n"
                    + "**** TODO a\n***** TODO n\n**** Notes\n***** TODO c\n"
                    + "*** 2024-02-29 Thursday\n**** TODO y\n*** 2024-03-01 Friday\n"
                    + "**** TODO z\n* Elsewhere\n** 2024-02-28 Wednesday\n*** TODO w\n"),
            file("journal/2024-02-28.org", "* TODO v\n"),
            file("other.org", "* 2024\n** 2024-02 February\n*** 2024-02-28 Wednesday\n")));
  }
}
