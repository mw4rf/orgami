package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.journal.DayProperties.Change;
import orgami.engine.journal.DayProperties.Sum;
import orgami.engine.journal.DayProperties.Table;
import orgami.engine.journal.DayProperties.Value;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.SetProperty;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.properties.TypedValue;
import orgami.engine.report.Total;
import orgami.engine.view.ViewResult.Cell;
import orgami.engine.view.ViewResult.Column;

/** The bytes, on real files and against the oracle, are in {@code DayPropertyFilesTest}. */
class DayPropertiesTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate DAY = LocalDate.of(2024, 2, 27);
  private static final String ID = "11111111-1111-4111-8111-000000000001";
  private static final String TYPES =
      """
      [[property]]
      key = "Mood"
      type = "integer"
      [[property]]
      key = "Sleep"
      label = "Hours of sleep"
      type = "duration"
      [[property]]
      key = "Weight"
      type = "decimal"
      [[property]]
      key = "Sky"
      type = "enum"
      values = ["clear", "cloudy"]
      [[property]]
      key = "Since"
      type = "date"
      [[property]]
      key = "Remark"
      type = "text"
      """;
  private static final List<String> NAMES =
      List.of("Mood", "Sleep", "Weight", "Sky", "Since", "Remark");
  private static final String DRAWER =
      ":PROPERTIES:\n:ID:       "
          + ID
          + "\n:mood:     4\n:Sleep:    7:30\n:Weight:   .50\n:Sky:      foggy\n"
          + ":Since:    [2024-02-01 Thu]\n:END:\n";
  private static final String TREE = "notes.daily.mode = \"datetree\"\n";

  private static DayProperties properties(String preferences, Map<String, String> files) {
    WorkspaceIndex index =
        WorkspaceIndex.of(
            files.entrySet().stream()
                .map(file ->
                    FileIndex.of(
                        Files.file(
                            ROOT.resolve(file.getKey()).toString(),
                            preferences + TYPES,
                            file.getValue())))
                .toList());
    return new DayProperties(
        Files.preferences(preferences + TYPES),
        () -> ID,
        DAY.atTime(9, 5),
        DateNames.ENGLISH,
        index,
        List.of(ROOT));
  }

  private static Map<String, String> file(String text) {
    return Map.of("journal/2024-02-27.org", text);
  }

  private static Map<String, String> tree(String body) {
    return Map.of("journal.org", "* 2024\n** 2024-02 February\n*** 2024-02-27 Tuesday\n" + body);
  }

  private static Cell cell(String text, TypedValue value) {
    return new Cell(Optional.of(text), Optional.of(value));
  }

  private static final Cell NONE = new Cell(Optional.empty(), Optional.empty());

  private static List<Cell> expected() {
    return List.of(
        cell("4", new TypedValue.Whole(4)),
        cell("7:30", new TypedValue.Duration(27_000)),
        cell(".50", new TypedValue.Decimal(new BigDecimal("0.5"))),
        new Cell(Optional.of("foggy"), Optional.empty()),
        cell("[2024-02-01 Thu]", new TypedValue.Date(LocalDate.of(2024, 2, 1))),
        NONE);
  }

  @Test
  void theValuesOfAFileAndOfAHeadingAreTheSame() {
    List<Value> ofFile = properties("", file(DRAWER + "#+title: x\n")).of(DAY, NAMES);
    List<Value> ofHeading = properties(TREE, tree(DRAWER)).of(DAY, NAMES);
    assertEquals(expected(), ofFile.stream().map(Value::cell).toList());
    assertEquals(NAMES, ofFile.stream().map(Value::key).toList());
    assertEquals(ofFile, ofHeading);
  }

  /** What the inspector reads of an entry: its own property, and its definition. */
  @Test
  void theValuesAreThoseThatTheInspectorReads() {
    EntryInfo entry =
        FileOutline.of(Files.file("a.org", TYPES, "* a\n" + DRAWER)).entries().getFirst();
    for (Value value : properties("", file(DRAWER)).of(DAY, NAMES)) {
      Optional<String> own = entry.ownProperty(value.key()).map(found -> found.text());
      PropertyDefinition definition = PropertyDefinition.of(entry, value.key());
      assertEquals(definition, value.definition());
      assertEquals(own, value.cell().text());
      assertEquals(own.flatMap(definition::parse), value.cell().value());
    }
  }

  @Test
  void aDayWithoutNoteHasNoValueButItsDefinitions() {
    for (String mode : List.of("", TREE, "notes.daily.mode = \"off\"\n")) {
      List<Value> values = properties(mode, Map.of()).of(DAY, NAMES);
      assertEquals(6, values.size());
      assertTrue(values.stream().allMatch(value -> value.cell().equals(NONE)));
      assertEquals(Type.DURATION, values.get(1).definition().type());
    }
    // The template and the file of the tree say what a property may hold.
    String template = "notes.daily.template = [\"#+PROPERTY: Walk_ALL dam wood\"]\n";
    for (DayProperties one :
        List.of(
            properties(template, Map.of()),
            properties(TREE, Map.of("journal.org", "#+PROPERTY: Walk_ALL dam wood\n")))) {
      assertEquals(
          List.of("dam", "wood"), one.of(DAY, List.of("Walk")).getFirst().definition().values());
    }
  }

  /** The drawer of a heading in the file is not that of the day, and nothing is inherited. */
  @Test
  void onlyTheDrawerOfTheDayCounts() {
    assertEquals(NONE, mood(properties("", file("* a\n:PROPERTIES:\n:Mood: 1\n:END:\n"))));
    assertEquals(NONE, mood(properties("", file("#+PROPERTY: Mood 1\n"))));
    assertEquals(
        NONE,
        mood(
            properties(
                TREE,
                Map.of(
                    "journal.org",
                    ":PROPERTIES:\n:Mood: 1\n:END:\n* 2024\n:PROPERTIES:\n:Mood: 2\n:END:\n"
                        + "** 2024-02 February\n*** 2024-02-27 Tuesday\n**** a\n"
                        + ":PROPERTIES:\n:Mood: 3\n:END:\n"))));
  }

  private static Cell mood(DayProperties properties) {
    return properties.of(DAY, List.of("Mood")).getFirst().cell();
  }

  private static String day(String mood, String sleep) {
    return ":PROPERTIES:\n:Mood: " + mood + "\n:Sleep: " + sleep + "\n:END:\n";
  }

  private static Table table(DayProperties properties) {
    return properties.table(DAY.minusDays(1), DAY.plusDays(4), NAMES);
  }

  @Test
  void aRangeOfDaysAcrossTwoMonths() {
    Map<String, String> files =
        new TreeMap<>(
            Map.of(
                "journal/2024-02-27.org", day("4", "7:00"),
                "journal/2024-02-28.org", day("5", "7:30") + "text\n",
                "journal/2024-02-29.org", "#+title: x\n",
                "journal/2024-03-01.org", day("good", "8h"),
                "journal/2024-03-02.org", day("4", ""),
                "journal/2024-03-03.org", day("100", "100:00")));
    Table ofFiles = table(properties("", files));
    Table ofTree =
        table(
            properties(
                TREE,
                Map.of(
                    "journal.org",
                    "* 2024\n** 2024-02 February\n*** 2024-02-27 Tuesday\n"
                        + day("4", "7:00")
                        + "*** 2024-02-28 Wednesday\n"
                        + day("5", "7:30")
                        + "*** 2024-02-29 Thursday\n** 2024-03 March\n*** 2024-03-01 Friday\n"
                        + day("good", "8h")
                        + "*** 2024-03-02 Saturday\n"
                        + day("4", "")
                        + "*** 2024-03-03 Sunday\n"
                        + day("100", "100:00"))));
    assertEquals(ofFiles, ofTree);
    assertEquals(
        List.of(DAY.minusDays(1), DAY, DAY.plusDays(1), DAY.plusDays(2), DAY.plusDays(3)),
        ofFiles.days().stream().map(DayProperties.Day::date).limit(5).toList());
    assertEquals(LocalDate.of(2024, 3, 2), ofFiles.days().getLast().date());
    assertEquals(new Column("Sleep", "Hours of sleep", Type.DURATION), ofFiles.columns().get(1));
    assertEquals(cell("5", new TypedValue.Whole(5)), ofFiles.days().get(2).cells().getFirst());

    Sum mood = ofFiles.sums().get(0).orElseThrow();
    assertEquals(new Total(Type.INTEGER, 6, 3, BigDecimal.valueOf(13), List.of()), mood.total());
    assertEquals(1, mood.invalid());
    assertEquals("4.33", mood.total().mean().orElseThrow().format());
    Sum sleep = ofFiles.sums().get(1).orElseThrow();
    assertEquals("22:30", sleep.total().format());
    assertEquals(3, sleep.total().values());
    assertEquals(0, sleep.invalid());
    assertEquals("7:30", sleep.total().mean().orElseThrow().format());
    Sum weight = ofFiles.sums().get(2).orElseThrow();
    assertEquals(Optional.empty(), weight.total().mean());
    assertTrue(ofFiles.sums().subList(3, 6).stream().allMatch(Optional::isEmpty));
  }

  /** A sum over days is the one that the reports give for entries with the same values. */
  @Test
  void theSumIsThatOfTheReports() {
    List<String> texts = List.of("7:00", "1d", "x", "90", "", "0:20:10");
    StringBuilder entries = new StringBuilder();
    Map<String, String> files = new TreeMap<>();
    for (int i = 0; i < texts.size(); i++) {
      String drawer = ":PROPERTIES:\n:Sleep: " + texts.get(i) + "\n:END:\n";
      entries.append("* a\n").append(drawer);
      files.put("journal/" + DAY.minusDays(1).plusDays(i) + ".org", drawer);
    }
    String units = "[durations]\nhours_per_day = 7\n";
    Total report =
        Total.of(
            "Sleep",
            Type.DURATION,
            FileOutline.of(Files.file("a.org", units + TYPES, entries.toString())).entries());
    Sum sum = table(properties(units, files)).sums().get(1).orElseThrow();
    assertEquals(report.sum(), sum.total().sum());
    assertEquals(report.values(), sum.total().values());
    assertEquals(report.invalid().size(), sum.invalid());
    assertEquals(report.mean(), sum.total().mean());
  }

  @Test
  void aNoteThatIsThereGetsAnOperation() {
    DayProperties ofFile = properties("", file(DRAWER));
    // The key keeps the letter case of the file.
    assertEquals(
        Optional.of(
            new Change.OfFile(
                ROOT.resolve("journal/2024-02-27.org"),
                new SetProperty(PropertyHolder.FILE, "mood", "5"))),
        ofFile.set(DAY, "Mood", "5"));
    assertEquals(Optional.of(new Change.Unneeded()), ofFile.set(DAY, "Mood", "4"));
    assertEquals(
        new DeleteProperty(PropertyHolder.FILE, "Mood"),
        assertInstanceOf(Change.OfFile.class, ofFile.remove(DAY, "Mood").orElseThrow())
            .operation());
    assertEquals(Optional.of(new Change.Unneeded()), ofFile.remove(DAY, "Remark"));

    Change.OfHeading heading =
        assertInstanceOf(
            Change.OfHeading.class,
            properties(TREE, tree(DRAWER)).set(DAY, "Mood", "5").orElseThrow());
    assertEquals(new SetProperty(PropertyHolder.ENTRY, "mood", "5"), heading.operation());
    assertEquals("2024-02-27 Tuesday", heading.day().title());
  }

  @Test
  void aWrongValueIsRefusedWhereverTheDayIs() {
    Optional<Change> refused = Optional.of(new Change.Refused(Refusal.INVALID_PROPERTY_VALUE));
    for (DayProperties one :
        List.of(
            properties("", file(DRAWER)),
            properties("", Map.of()),
            properties(TREE, tree(DRAWER)),
            properties(TREE, tree("")),
            properties(TREE, Map.of()))) {
      assertEquals(refused, one.set(DAY, "Mood", "good"));
      assertEquals(refused, one.set(DAY, "Sky", "foggy too"));
      assertEquals(refused, one.set(DAY, "Sleep", "long"));
      assertEquals(
          Optional.of(new Change.Refused(Refusal.PROPERTY_VALUE_OF_SEVERAL_LINES)),
          one.set(DAY, "Remark", "a\nb"));
    }
  }

  private static String created(String preferences, String name, String value) {
    Change.InNewFile change =
        assertInstanceOf(
            Change.InNewFile.class,
            properties(preferences, Map.of()).set(DAY, name, value).orElseThrow());
    assertEquals(ROOT.resolve("journal/2024-02-27.org"), change.file());
    return assertInstanceOf(CreateFile.class, change.operation()).text();
  }

  @Test
  void aNewNoteHasThePropertyInItsTemplate() {
    String title = "#+title: 2024-02-27\n";
    assertEquals(
        ":PROPERTIES:\n:ID:       " + ID + "\n:Mood:     4\n:END:\n" + title,
        created("", "Mood", "4"));
    assertEquals(
        ":PROPERTIES:\n:Mood:     4\n:END:\n" + title,
        created("notes.file_id = false\n", "Mood", "4"));
    String own =
        "[notes]\nfile_id = false\n[notes.daily]\n"
            + "template = [\":PROPERTIES:\", \":mood: 3\", \":END:\", \"* Day\"]\n";
    assertEquals(":PROPERTIES:\n:mood:     4\n:END:\n* Day\n", created(own, "Mood", "4"));
    assertEquals(":PROPERTIES:\n:mood: 3\n:END:\n* Day\n", created(own, "Mood", "3"));
    // The values that the template itself lists count.
    String listed = "notes.daily.template = [\"#+PROPERTY: Walk_ALL dam wood\"]\n";
    assertTrue(created(listed, "Walk", "dam").contains(":Walk:     dam\n"));
    assertEquals(
        Optional.of(new Change.Refused(Refusal.INVALID_PROPERTY_VALUE)),
        properties(listed, Map.of()).set(DAY, "Walk", "sea"));
  }

  /** The rule that notes.file_id has (plan/CONFIG.md §10), with it and without it. */
  @Test
  void aTemplateWithoutPlaceForADrawerIsRefused() {
    for (String template : List.of("[]", "[\"* Day\"]")) {
      for (boolean id : List.of(true, false)) {
        String preferences =
            "[notes]\nfile_id = " + id + "\n[notes.daily]\ntemplate = " + template + "\n";
        assertEquals(
            Optional.of(new Change.Refused(Refusal.NO_TEXT_BEFORE_HEADLINES)),
            properties(preferences, Map.of()).set(DAY, "Mood", "4"),
            preferences);
      }
    }
    assertEquals(
        Optional.of(new Change.Refused(Refusal.NO_TEXT_BEFORE_HEADLINES)),
        properties("", file("* Day\n")).set(DAY, "Mood", "4"));
  }

  @Test
  void withoutANoteNothingIsRemovedNorCreated() {
    assertEquals(Optional.of(new Change.Unneeded()), properties("", Map.of()).remove(DAY, "Mood"));
    assertEquals(
        Optional.of(new Change.Unneeded()), properties(TREE, Map.of()).remove(DAY, "Mood"));
  }

  @Test
  void withoutNotesForDaysThereIsNothingToChange() {
    DayProperties off = properties("notes.daily.mode = \"off\"\n", file(DRAWER));
    assertEquals(Optional.empty(), off.set(DAY, "Mood", "4"));
    assertEquals(Optional.empty(), off.remove(DAY, "Mood"));
    assertTrue(table(off).days().stream().allMatch(day -> day.cells().getFirst().equals(NONE)));
  }

  @Test
  void aMeanIsOfWhatAddsUp() {
    assertThrows(
        IllegalArgumentException.class,
        () -> Total.ofValues(Type.INTEGER, 1, List.of(new TypedValue.Text("a"))));
    assertEquals(
        Optional.of(new TypedValue.Duration(26_400)),
        Total.ofValues(
                Type.DURATION,
                3,
                List.of(
                    new TypedValue.Duration(25_200),
                    new TypedValue.Duration(27_000),
                    new TypedValue.Duration(27_010)))
            .mean());
  }

  @Test
  void descriptionsSayNothingOfTheContent() {
    DayProperties one = properties("", file(DRAWER));
    String all =
        one
            + " "
            + one.of(DAY, NAMES)
            + table(one)
            + one.set(DAY, "Mood", "5")
            + properties("", Map.of()).set(DAY, "Remark", "secret")
            + properties(TREE, Map.of()).set(DAY, "Remark", "secret");
    for (String word : List.of("foggy", "7:30", "secret", "anna")) {
      assertFalse(all.contains(word), word);
    }
  }
}
