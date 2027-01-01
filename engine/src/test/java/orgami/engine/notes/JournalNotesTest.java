package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.JournalNotes.Of;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreatePeriod;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** All the notes of the journal at once, against what finds one of them. */
class JournalNotesTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final Path OTHER = Path.of("/home/anna/work").toAbsolutePath();

  private static OrgFile file(Path path, String text) {
    return Files.file(path.toString(), "", text);
  }

  private static JournalNotes notes(String preferences) {
    return JournalNotes.of(Files.preferences(preferences).notes(), List.of(ROOT, OTHER));
  }

  /** Headings of days, months, weeks and years in any order, some twice, some of no day. */
  private static String tree(Random random) {
    StringBuilder text = new StringBuilder();
    if (random.nextInt(4) == 0) {
      text.append("* Kept here\n:PROPERTIES:\n:DATE_TREE: t\n:END:\n");
    } else if (random.nextInt(12) == 0) {
      text.append(":PROPERTIES:\n:DATE_TREE: t\n:END:\n");
    }
    for (int i = 0; i < 60; i++) {
      int year = 2025 + random.nextInt(3);
      int month = 1 + random.nextInt(13);
      String title =
          switch (random.nextInt(6)) {
            case 0 -> Integer.toString(year);
            case 1 -> "%d-%02d Month".formatted(year, month);
            case 2 -> "%d-W%02d".formatted(year, 1 + random.nextInt(54));
            case 3 -> "Something";
            default -> "%d-%02d-%02d Day".formatted(year, month, 1 + random.nextInt(31));
          };
      text.append("*".repeat(1 + random.nextInt(4))).append(' ').append(title).append('\n');
    }
    return text.toString();
  }

  @Test
  void onePassFindsTheHeadingsThatAreFoundOneByOne() {
    int found = 0;
    for (int seed = 0; seed < 300; seed++) {
      Random random = new Random(seed);
      OrgFile file = file(ROOT.resolve("journal.org"), tree(random));
      SortedMap<LocalDate, Integer> days = new TreeMap<>();
      for (LocalDate day = LocalDate.of(2024, 12, 1); day.getYear() < 2029; day = day.plusDays(1)) {
        OptionalInt at = CreateDay.find(file, day);
        if (at.isPresent()) {
          days.put(day, at.getAsInt());
        }
      }
      assertEquals(days, CreateDay.all(file), "seed " + seed);
      found += days.size();
      for (NotePeriod period : NotePeriod.values()) {
        SortedMap<LocalDate, Integer> periods = new TreeMap<>();
        for (LocalDate day = LocalDate.of(2024, 12, 1);
            day.getYear() < 2029;
            day = day.plusDays(1)) {
          LocalDate start = period.start(day);
          CreatePeriod.find(file, period, start).ifPresent(at -> periods.put(start, at));
        }
        assertEquals(periods, CreatePeriod.all(file, period), "seed " + seed + " " + period);
        found += periods.size();
      }
    }
    assertTrue(found > 500, found + " headings");
  }

  @ParameterizedTest
  @CsvSource({
    "'mode = \"datetree\"'",
    "''",
    "'also_named = [\"{dd}.{MM}.{yyyy}.org\"]'",
    "'mode = \"off\"'"
  })
  void theWrittenDaysAreThoseOfWhichTheNoteIsFound(String daily) {
    Preferences preferences = Files.preferences("[notes.daily]\n" + daily);
    List<FileIndex> files = new ArrayList<>();
    for (String name :
        List.of(
            "journal/2024-02-29.org",
            "journal/29.02.2024.org",
            "journal/01.03.2024.org",
            "journal/2024-02-30.org",
            "2024-03-02.org")) {
      files.add(FileIndex.of(file(ROOT.resolve(name), "A word.\n")));
    }
    files.add(FileIndex.of(file(OTHER.resolve("journal/2024-03-05.org"), "A word.\n")));
    files.add(
        FileIndex.of(
            file(OTHER.resolve("journal.org"), "* 2024\n** 2024-03 M\n*** 2024-03-05 T\n")));
    files.add(
        FileIndex.of(
            file(ROOT.resolve("journal.org"), "* 2024\n** 2024-02 F\n*** 2024-02-29 T\n")));
    WorkspaceIndex index = WorkspaceIndex.of(files);
    NoteWriter writer = new NoteWriter(preferences, () -> "");
    Map<LocalDate, DailyNote> expected = new TreeMap<>();
    LocalDate first = LocalDate.of(2024, 2, 1);
    for (LocalDate day : writer.days(index, List.of(ROOT, OTHER), first, first.plusDays(60))) {
      expected.put(day, writer.daily(index, List.of(ROOT, OTHER), day).orElseThrow());
    }
    assertEquals(expected, writer.written(index, List.of(ROOT, OTHER)));
    assertEquals(daily.contains("off"), expected.isEmpty());
  }

  @ParameterizedTest
  @CsvSource({
    "weekly, '{xxxx}-W{ww}.org', 2027-W05.org, 2027-02-01",
    "weekly, '{xxxx}-W{ww}.org', 2025-W53.org, ",
    "weekly, '{yyyy}{MM}{dd}.org', 20270201.org, 2027-02-01",
    "weekly, '{yyyy}{MM}{dd}.org', 20270202.org, ",
    "monthly, '{yyyy}/{MM}.org', 2027/02.org, 2027-02-01",
    "monthly, '{yyyy}/{MM}.org', 2027/13.org, ",
    "yearly, 'year {yyyy}.org', year 2027.org, 2027-01-01",
    "yearly, 'year {yyyy}.org', 2027.org, "
  })
  void aFileIsOfThePeriodOfItsName(String period, String name, String path, LocalDate day) {
    JournalNotes notes =
        notes("[notes." + period + "]\nmode = \"file\"\nfile_name = \"" + name + "\"\n");
    assertEquals(
        Optional.ofNullable(day), notes.file(OTHER.resolve("journal").resolve(path)).map(Of::day));
    assertEquals(Optional.empty(), notes("").file(OTHER.resolve("journal").resolve(path)));
  }

  @Test
  void inADateTreeAnEntryIsOfTheNearestNoteAboveIt() {
    String text =
        "* Garden\n* 2027\n** 2027-02 February\n*** Seeds\n*** 2027-02-03 Wednesday\n**** Call\n"
            + "** 2027-W05\n*** Review\n";
    FileOutline file = FileOutline.of(file(ROOT.resolve("journal.org"), text));
    String daily = "[notes.daily]\nmode = \"datetree\"\n";
    assertEquals(
        Map.of(
            "2027-02-03 Wednesday", new Of(Optional.empty(), LocalDate.of(2027, 2, 3)),
            "Call", new Of(Optional.empty(), LocalDate.of(2027, 2, 3))),
        titles(notes(daily).entries(file)));
    Map<String, Of> all =
        titles(
            notes(
                    daily
                        + "[notes.monthly]\nmode = \"datetree\"\n[notes.weekly]\n"
                        + "mode = \"datetree\"\n")
                .entries(file));
    assertEquals(new Of(Optional.of(NotePeriod.MONTH), LocalDate.of(2027, 2, 1)), all.get("Seeds"));
    assertEquals(new Of(Optional.of(NotePeriod.WEEK), LocalDate.of(2027, 2, 1)), all.get("Review"));
    assertEquals(new Of(Optional.empty(), LocalDate.of(2027, 2, 3)), all.get("Call"));
    assertEquals(null, all.get("Garden"));
    assertEquals(null, all.get("2027"));
  }

  private static Map<String, Of> titles(Map<EntryInfo, Of> found) {
    return found.entrySet().stream()
        .collect(Collectors.toMap(one -> one.getKey().title(), Map.Entry::getValue));
  }
}
