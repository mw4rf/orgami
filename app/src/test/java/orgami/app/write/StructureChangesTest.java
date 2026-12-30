package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.write.StructureChanges.Run;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/** Which entries a command takes, and which of them are neighbours. */
class StructureChangesTest {
  private static List<EntryInfo> file(String name, String levels) {
    String text =
        String.join(
            "",
            IntStream.range(0, levels.length())
                .mapToObj(i -> "*".repeat(levels.charAt(i) - '0') + " n" + i + "\n")
                .toList());
    return FileOutline.of(
            new SettingsReader(Preferences.DEFAULTS)
                .read(Path.of("/x", name).toAbsolutePath(), SourceText.of(text)))
        .entries();
  }

  private static List<EntryInfo> places(List<EntryInfo> file, String places) {
    return Arrays.stream(places.split(" ")).map(Integer::parseInt).map(file::get).toList();
  }

  /** The levels of the entries of a file, the places selected, what the run is and its steps. */
  @ParameterizedTest
  @CsvSource({
    "1231121, 0,     0-3, 0,  1",
    "1231121, 3,     3-4, -3, 2",
    "1231121, 0 3,   0-4, 0,  2",
    // The order of a list, and children that go with their parent.
    "1231121, 4 3,   3-6, -3, 1",
    "1231121, 0 1 3, 0-4, 0,  2",
    "1231121, 6,     6-7, -2, 0",
    "12221,   2 3,   2-4, -1, 0",
    "12221,   1 2 3, 1-4, 0,  0",
    // Not one after the other, not of one level, not under one entry.
    "1231121, 0 4,   ,    0,  0",
    "12221,   1 3,   ,    0,  0",
    "12221,   3 4,   ,    0,  0",
    "121,     1 2,   ,    0,  0",
    "1212,    1 3,   ,    0,  0",
    "321,     0 1,   ,    0,  0",
  })
  void aRunIsNeighboursOfOneLevel(
      String levels, String selected, String expected, int before, int after) {
    Optional<Run> run = Run.of(places(file("a.org", levels), selected));
    assertEquals(
        Optional.ofNullable(expected), run.map(found -> found.first() + "-" + found.end()));
    run.ifPresent(found -> {
      assertEquals(before, found.step(false));
      assertEquals(after, found.step(true));
    });
  }

  @Test
  void entriesOfTwoFilesAreNoRun() {
    assertEquals(
        Optional.empty(),
        Run.of(List.of(file("a.org", "11").getFirst(), file("b.org", "11").getLast())));
    assertEquals(Optional.empty(), Run.of(List.of()));
  }

  @Test
  void whatIsInAnotherOneIsNotTakenTwice() {
    List<EntryInfo> a = file("a.org", "12312");
    List<EntryInfo> b = file("b.org", "11");
    List<EntryInfo> selected =
        List.of(b.get(1), a.get(4), a.get(2), a.get(0), a.get(4), b.get(0), a.get(1));
    assertEquals(
        List.of(b.get(0), b.get(1), a.get(0), a.get(4)),
        StructureChanges.outermost(selected).stream().map(SelectedEntry::info).toList());
  }
}
