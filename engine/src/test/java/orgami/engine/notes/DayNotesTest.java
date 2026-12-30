package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** To which day an entry belongs, against where the note of the day is said to be. */
class DayNotesTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final Path OTHER = Path.of("/home/anna/wo{rk}").toAbsolutePath();
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  private static DayNotes notes(String daily) {
    return DayNotes.of(Files.preferences("[notes.daily]\n" + daily).notes(), List.of(ROOT, OTHER));
  }

  private static OrgFile file(Path path, String text) {
    return Files.file(path.toString(), "", text);
  }

  private static Optional<LocalDate> ofFile(String daily, Path path) {
    return notes(daily).dayOf(file(path, "* TODO a\n"), 0);
  }

  @Test
  void aFileIsOfTheDayOfItsName() {
    assertEquals(Optional.of(DAY), ofFile("", ROOT.resolve("journal").resolve("2024-02-29.org")));
    assertEquals(Optional.of(DAY), ofFile("", OTHER.resolve("journal").resolve("2024-02-29.org")));
    assertEquals(Optional.empty(), ofFile("", ROOT.resolve("2024-02-29.org")));
    assertEquals(Optional.empty(), ofFile("", ROOT.resolve("journal").resolve("2024-02-30.org")));
    assertEquals(Optional.empty(), ofFile("", ROOT.resolve("journal").resolve("2024-02-29.txt")));
    assertEquals(
        Optional.empty(),
        ofFile("mode = \"off\"", ROOT.resolve("journal").resolve("2024-02-29.org")));
  }

  /** Names may have folders, words twice, and braces of their own. */
  @ParameterizedTest
  @CsvSource({
    "{yyyy}/{MM}/{dd}.org, 2024/02/29.org, true",
    "{yyyy}/{yyyy}-{MM}-{dd}.org, 2024/2024-02-29.org, true",
    "{yyyy}/{yyyy}-{MM}-{dd}.org, 2023/2024-02-29.org, false",
    "../{dd}{MM}{yyyy}.org, ../29022024.org, true",
    "{{{yyyy}{MM}{dd}}}.org, {20240229}.org, true",
    "{yyyy}-{MM}.org, 2024-02.org, false"
  })
  void theWordsOfTheNameAreRead(String pattern, String name, boolean found) {
    Path path = ROOT.resolve("d").resolve(name).normalize();
    assertEquals(
        found ? Optional.of(DAY) : Optional.empty(),
        ofFile("directory = \"d\"\nfile_name = \"" + pattern + "\"", path));
  }

  @Test
  void theOtherNamesCountToo() {
    assertEquals(
        Optional.of(DAY),
        ofFile("also_named = [\"{yyyy}{MM}{dd}.org\"]", ROOT.resolve("journal/20240229.org")));
  }

  private static final String TREE =
      "* Before\n* 2024\n** 2024-02 February\n*** 2024-02-29 Thursday\n**** TODO a\n"
          + "***** TODO 2024-03-01 b\n****** c\n*** Not a day\n**** d\n"
          + "* Copy\n*** 2024-02-29 Thursday\n**** e\n";

  @Test
  void inADateTreeItIsWhatIsUnderTheHeadingOfTheDay() {
    DayNotes notes = notes("mode = \"datetree\"");
    OrgFile file = file(ROOT.resolve("journal.org"), TREE);
    List<Integer> of =
        IntStream.range(0, file.document().allEntries().size())
            .filter(entry -> notes.dayOf(file, entry).equals(Optional.of(DAY)))
            .boxed()
            .toList();
    // The heading of the day is the note itself, and a heading elsewhere is no day.
    assertEquals(List.of(4, 5, 6), of);
    assertEquals(Optional.of(DAY), notes.dayUnder(file, 3));
    assertEquals(Optional.empty(), notes.dayUnder(file, 2));
    assertEquals(Optional.empty(), notes.dayOf(file(ROOT.resolve("other.org"), TREE), 4));
  }

  /** The reverse of what tells where the note of a day is. */
  @ParameterizedTest
  @CsvSource({
    "'mode = \"datetree\"', journal.org",
    "'', journal/2024-02-29.org",
    "'also_named = [\"{dd}.{MM}.{yyyy}.org\"]', journal/29.02.2024.org"
  })
  void theNoteOfTheDayIsTheOneFound(String daily, String name) {
    Preferences preferences = Files.preferences("[notes.daily]\n" + daily);
    OrgFile file = file(ROOT.resolve(name), TREE);
    DailyNote note =
        new NoteWriter(preferences, () -> "")
            .daily(WorkspaceIndex.of(List.of(FileIndex.of(file))), List.of(ROOT), DAY)
            .orElseThrow();
    OptionalInt heading =
        note instanceof DailyNote.AtHeading(var entry)
            ? OptionalInt.of(file.document().allEntries().indexOf(entry.entry()))
            : OptionalInt.of(0);
    assertEquals(
        Optional.of(DAY),
        DayNotes.of(preferences.notes(), List.of(ROOT)).dayUnder(file, heading.getAsInt()));
  }
}
