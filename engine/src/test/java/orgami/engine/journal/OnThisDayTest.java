package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.Preferences;

class OnThisDayTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final String TREE = "notes.daily.mode = \"datetree\"\n";
  private static final String JOURNAL =
      """
      * 2023
      ** 2023-02 February
      *** 2023-02-14 Tuesday
      * 2024
      ** 2024-02 February
      *** 2024-02-14 Wednesday
      *** 2024-02-29 Thursday
      * Other
      ** 2022-02-14 Not a day of the tree
      """;

  @Test
  void theLastYearIsFirst() {
    WorkspaceIndex index =
        files(
            "journal/2023-02-14.org",
            "journal/2009-02-14.org",
            "journal/2024-02-14.org",
            "journal/2024-02-15.org",
            "journal/2025-02-14.org",
            "2022-02-14.org");

    assertEquals(
        List.of("2023 2023-02-14.org", "2009 2009-02-14.org"), find("", index, "2024-02-14"));
    assertEquals(List.of(), find("", index, "2009-02-14"));
    assertEquals(List.of(), find("", index, "2024-02-16"));
  }

  @Test
  void aLeapDayHasTheNotesOfLeapYears() {
    WorkspaceIndex index =
        files(
            "journal/2020-02-29.org",
            "journal/2023-02-28.org",
            "journal/2023-03-01.org",
            "journal/2023-02-29.org",
            "journal/2024-02-28.org");

    assertEquals(List.of("2020 2020-02-29.org"), find("", index, "2024-02-29"));
    assertEquals(
        List.of("2024 2024-02-28.org", "2023 2023-02-28.org"), find("", index, "2025-02-28"));
    assertEquals(List.of("2023 2023-03-01.org"), find("", index, "2025-03-01"));
  }

  @Test
  void aDateTreeHasThemToo() {
    WorkspaceIndex index = index("journal.org", JOURNAL);

    assertEquals(List.of("2024 journal.org", "2023 journal.org"), find(TREE, index, "2026-02-14"));
    assertEquals(List.of("2024 journal.org"), find(TREE, index, "2028-02-29"));
    DailyNote note = all(TREE, index, "2026-02-14").notes().getFirst().note();
    assertEquals(
        "2024-02-14 Wednesday", assertInstanceOf(DailyNote.AtHeading.class, note).day().title());
  }

  @Test
  void thePreferencesMayWantNone() {
    WorkspaceIndex index = files("journal/2023-02-14.org");

    assertEquals(List.of(), find("ui.journal.on_this_day = false", index, "2024-02-14"));
    assertEquals(List.of(), find("notes.daily.mode = \"off\"", index, "2024-02-14"));
    assertEquals("OnThisDay[notes=1]", all("", index, "2024-02-14").toString());
  }

  private static List<String> find(String preferences, WorkspaceIndex index, String day) {
    return all(preferences, index, day).notes().stream()
        .map(past -> past.year() + " " + past.file().getFileName())
        .toList();
  }

  private static OnThisDay all(String preferences, WorkspaceIndex index, String day) {
    Preferences read = Files.preferences(preferences);
    return OnThisDay.of(
        index,
        List.of(ROOT),
        new NoteWriter(read, () -> "x"),
        LocalDate.parse(day),
        read,
        () -> false);
  }

  private static WorkspaceIndex files(String... names) {
    return WorkspaceIndex.of(Stream.of(names).map(name -> file(name, "Text.\n")).toList());
  }

  private static WorkspaceIndex index(String name, String text) {
    return WorkspaceIndex.of(List.of(file(name, text)));
  }

  private static FileIndex file(String name, String text) {
    return FileIndex.of(Files.file(ROOT.resolve(name).toString(), "", text));
  }
}
