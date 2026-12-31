package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;
import static orgami.app.shell.EntryWindow.oracle;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ChoiceButton;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;

/** Typed properties in the inspector and in the lists, down to the bytes of the files. */
@ExtendWith(HeadlessFx.class)
class TypedPropertiesTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow window;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = LocalDate.of(2024, 2, 29);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void open(String text, String settings) {
    window = EntryWindow.of(files, messages, text, settings);
  }

  private static String property(String key, String type, String more) {
    return "[[property]]\nkey = \"" + key + "\"\ntype = \"" + type + "\"\n" + more + "\n";
  }

  private static String entry(String title, String... lines) {
    return "* TODO " + title + "\n:PROPERTIES:\n" + String.join("\n", lines) + "\n:END:\n";
  }

  private List<String> keys() {
    return window.model().properties().stream().map(Property::key).toList();
  }

  // --- The bytes that Emacs writes (plan/FIDELITY.md F09) ----------------------

  /** The first ones with a declared type, the others without any. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "property-create-after-planning",
        "property-create-before-logbook",
        "property-hostile-crlf",
        "property-adapt-indentation",
        "property-append",
        "property-indented-drawer",
        "property-delete-last"
      })
  void theFileIsWhatEmacsWritesAndOneUndoGivesItsBytesBack(String name) throws Exception {
    String input = oracle(name, "input.org");
    String expected = oracle(name, "expected.org");
    boolean typed = input.contains("Effort") || expected.contains("Effort");
    open(
        input,
        (name.equals("property-adapt-indentation") ? "format.adapt_indentation = true\n" : "")
            + (typed ? property("Effort", "duration", "label = \"Time\"") : ""));
    window.select("Walk");
    switch (name) {
      case "property-append" -> add("C", "3");
      case "property-indented-drawer" -> add("B", "2");
      case "property-delete-last" ->
          window.press(window.find(Button.class, "Delete the property Time"));
      default -> {
        window.choose("Add a property", "Time");
        window.type("Time", "60");
      }
    }
    window.awaitFile(expected);
    window.run(CommandId.UNDO);
    window.awaitFile(input);
    assertTrue(fx(() -> window.window.commands().get(CommandId.UNDO).disabled().get()));
    assertEquals(List.of(), fx(() -> window.window.banners().banners()));
  }

  private void add(String key, String value) {
    window.choose("Add a property", "Other…");
    window.type("Name of the property", key);
    window.type(key, value);
  }

  // --- Editors by type ---------------------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "text|any thing |any thing",
        "integer|1.5|",
        "integer|12|12",
        "decimal|1,5|",
        "decimal|1.50|1.5",
        "duration|soon|",
        "duration|90min|1:30",
        "date|fri|2024-03-01",
        "date|+3d|2024-03-03",
        "date|14:00|",
        "date|fri 14:00|",
        "date|2024-02-30|",
        "date|2024-12-02|2024-12-02",
        "url|example.org|",
        "url|https://example.org/a|https://example.org/a"
      })
  void aValueIsWrittenOnlyIfItMatchesTheType(String line) {
    String[] parts = line.split("\\|", -1);
    open("* TODO A\n", property("X", parts[0], ""));
    window.select("A");
    window.choose("Add a property", "X");
    window.type("X", parts[1]);
    if (parts[2].isEmpty()) {
      assertTrue(window.says(messages.text("property.invalid." + parts[0])));
      assertEquals("* TODO A\n", files.read(window.file));
      assertTrue(fx(() -> window.window.commands().get(CommandId.UNDO).disabled().get()));
    } else {
      window.awaitFile(entry("A", ":X:        " + parts[2]));
    }
  }

  /** Two days of eight hours are not turned into the hours that they are today. */
  @ParameterizedTest
  @CsvSource({"24, 2d, 48:00", "8, 2d, 2d", "8, 90min, 1:30"})
  void aDurationInDaysIsWrittenAsItWasTyped(int hours, String typed, String expected) {
    open("* TODO A\n", property("X", "duration", "") + "[durations]\nhours_per_day = " + hours);
    window.select("A");
    window.choose("Add a property", "X");
    window.type("X", typed);
    window.awaitFile(entry("A", ":X:        " + expected));
  }

  @Test
  void anEnumerationHasTheValuesOfTheFileAndMayBeOpen() {
    open(
        "#+PROPERTY: SIZE_ALL small large\n#+PROPERTY: TASTE_ALL sweet sour :ETC\n* TODO A\n",
        property("SIZE", "enum", "values = [\"none\"]")
            + property("TASTE", "enum", "values = [\"none\"]"));
    window.select("A");
    window.choose("Add a property", "SIZE");
    assertEquals(List.of("small", "large"), window.choices("SIZE"));
    assertTrue(window.look(TextField.class, "SIZE").isEmpty());
    window.choose("Add a property", "TASTE");
    assertEquals(List.of("sweet", "sour"), window.choices("Suggested values: TASTE"));
    window.type("TASTE", "bitter");
    HeadlessFx.waitUntil("typed", () -> files.read(window.file).contains(":TASTE:    bitter\n"));
    HeadlessFx.waitUntil("shown", () -> keys().equals(List.of("TASTE")));
    window.choose("Suggested values: TASTE", "sour");
    HeadlessFx.waitUntil("chosen", () -> files.read(window.file).contains(":TASTE:    sour\n"));
  }

  @Test
  void anIdentifierIsShownAndNotChanged() {
    String text = entry("A", ":CASE:     7a1c52b0-0c1f-4b5d-9d7e-0e8f5c2b7a11");
    open(text, property("CASE", "uuid", "") + property("OTHER", "uuid", ""));
    window.select("A");
    assertTrue(window.find(TextField.class, "CASE").isDisabled());
    assertTrue(window.find(Button.class, "Delete the property CASE").isDisabled());
    assertEquals(List.of("Other…"), window.choices("Add a property"));
  }

  @Test
  void aValueOfTheFileThatDoesNotMatchIsShownWithANoticeAndStays() {
    String text = entry("A", ":COST: much", ":SIZE: huge");
    open(text, property("COST", "decimal", "") + property("SIZE", "enum", "values = [\"small\"]"));
    window.select("A");
    assertEquals("much", window.find(TextField.class, "COST").getText());
    assertEquals("huge", window.find(ChoiceButton.class, "SIZE").getText());
    for (String type : List.of("decimal", "enum")) {
      assertTrue(
          window.says(
              messages.text("property.mismatch", messages.text("property.invalid." + type))));
    }
    HeadlessFx.run(() -> window.find(TextField.class, "COST").requestFocus());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(text, files.read(window.file));
  }

  // --- Values from above ---------------------------------------------------------

  private static final String FAMILY =
      """
      #+PROPERTY: SITE north
      * TODO Parent *one*
      :PROPERTIES:
      :CLIENT: Dupont
      :COST: 10
      :LOGGING: logdone
      :END:
      ** TODO Child
      """;

  private static final String FAMILY_TYPES =
      property("CLIENT", "text", "inherit = true")
          + property("SITE", "text", "inherit = true")
          + property("COST", "decimal", "");

  @Test
  void anInheritedValueSaysWhereItIsFromAndIsChangedOnTheEntryItself() {
    open(FAMILY, FAMILY_TYPES);
    window.select("Child");
    // COST does not inherit; LOGGING does in Org, whatever the preferences say.
    assertEquals(List.of("CLIENT", "SITE", "LOGGING"), keys());
    assertEquals(
        List.of("from Parent one", "from the settings of the file", "from Parent one"),
        window.model().properties().stream().map(one -> one.origin().orElse("")).toList());
    assertTrue(window.says("from Parent one"));
    assertEquals("Dupont", window.find(TextField.class, "CLIENT").getText());
    assertFalse(fx(() -> window.find(Button.class, "Delete the property CLIENT").isVisible()));

    window.type("CLIENT", "Durand");
    String own = FAMILY + ":PROPERTIES:\n:CLIENT:   Durand\n:END:\n";
    window.awaitFile(own);
    HeadlessFx.waitUntil("own", () -> window.model().properties().getFirst().origin().isEmpty());
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(fx(() -> window.find(Button.class, "Delete the property CLIENT").isVisible()));

    window.press(window.find(Button.class, "Delete the property CLIENT"));
    window.awaitFile(FAMILY);
    HeadlessFx.waitUntil("back", () -> window.model().properties().getFirst().origin().isPresent());
    assertEquals("Dupont", window.model().properties().getFirst().value());
  }

  @Test
  void withDefaultPreferencesNothingOfAnEntryAboveIsShown() {
    open(FAMILY.replace(":LOGGING: logdone\n", ""), "");
    window.select("Child");
    assertEquals(List.of(), keys());
    assertTrue(fx(() -> window.scene.getRoot().lookupAll(".column-label").isEmpty()));
    assertTrue(window.rows().stream().allMatch(row -> row.cells().isEmpty()));
  }

  // --- Columns ---------------------------------------------------------------

  private static final String COLUMNS =
      """
      [[view]]
      name = "Columns"
      [[view.block]]
      query = "done or not done"
      columns = ["COST", "TIME", "DAY", "SITE", "SIZE"]
      """;

  private static final String COLUMN_TYPES =
      property("COST", "decimal", "label = \"Cost\"")
          + property("TIME", "duration", "label = \"Time\"")
          + property("DAY", "date", "label = \"Day\"")
          + property("SITE", "url", "label = \"Site\"")
          + property("SIZE", "enum", "label = \"Size\"\nvalues = [\"small\", \"large\"]");

  private static final String COLUMN_FILE =
      entry(
              "A",
              ":COST: 12.50",
              ":TIME: 90",
              ":DAY: 2024-03-01",
              ":SITE: https://www.example.org/a/rather/long/address/of/a/page/",
              ":SIZE: small")
          + entry("B", ":COST: much", ":SIZE: large")
          + "* TODO C\n";

  @ParameterizedTest
  @EnumSource
  void columnsShowTheirValuesByType(Language language) {
    messages = Messages.load(language);
    window = EntryWindow.of(files, messages, COLUMN_FILE, COLUMN_TYPES + COLUMNS, "Columns");
    // The columns that do not fit beside the titles are left out.
    window.run(CommandId.TOGGLE_SIDEBAR);
    window.run(CommandId.TOGGLE_INSPECTOR);
    boolean english = language == Language.ENGLISH;
    List<List<String>> shown =
        window.rows().stream()
            .map(row -> row.cells().stream().map(cell -> cell.text()).toList())
            .toList();
    assertEquals(
        List.of(
            List.of(
                english ? "12.5" : "12,5",
                "1:30",
                english ? "Tomorrow" : "Demain",
                "example.org/a/rather/long/address/of/a/page",
                "small"),
            List.of("much", "", "", "", "large"),
            List.of("", "", "", "", "")),
        shown);

    EntryRow first = window.rows().getFirst();
    assertTrue(first.description().contains(messages.text("cell.described", "Time", "1:30")));
    assertTrue(first.description().contains("https://www.example.org/a/rather/long/address/"));
    EntryRow second = window.rows().get(1);
    String mismatch = messages.text("property.mismatch", messages.text("property.invalid.decimal"));
    assertTrue(second.description().contains(mismatch));
    assertFalse(second.description().contains("Day"));

    List<Label> cells = cells();
    Label address = cells.get(3);
    assertTrue(address.isTextTruncated());
    assertEquals(
        "https://www.example.org/a/rather/long/address/of/a/page/", address.getTooltip().getText());
    assertEquals("much\n" + mismatch, cells.get(5).getTooltip().getText());
    assertEquals(null, cells.get(6).getTooltip());
    // Only what is wider than the bound is cut.
    assertEquals(1, cells.stream().filter(Label::isTextTruncated).count());
    assertTrue(columnNames().stream().noneMatch(Label::isTextTruncated));
    Snapshots.save("property-columns-" + language.name().toLowerCase(Locale.ROOT), window.scene);
  }

  /** The cells in sight, row by row. */
  private List<Label> cells() {
    return labels(".row-cell");
  }

  private List<Label> columnNames() {
    return labels(".column-label");
  }

  private List<Label> labels(String style) {
    return fx(() ->
        window.list().lookupAll(style).stream()
            .filter(EntryWindow::isInSight)
            .map(Label.class::cast)
            .sorted(
                Comparator.comparingDouble((Label label) -> label.localToScene(0, 0).getY())
                    .thenComparingDouble(label -> label.localToScene(0, 0).getX()))
            .toList());
  }

  /** The same words, at the same place, for a value, for the total of a group and for the whole. */
  @ParameterizedTest
  @CsvSource({"duration, 1:30, 26:30, 28:00", "decimal, 1.5, 26.25, 27.75"})
  void aTotalLinesUpWithTheColumnThatItAddsUp(String type, String one, String two, String all) {
    messages = Messages.load(Language.FRENCH);
    window =
        EntryWindow.of(
            files,
            messages,
            """
            * TODO A
            :PROPERTIES:
            :TIME: %s
            :END:
            * TODO B
            :PROPERTIES:
            :TIME: %s
            :END:
            """
                .formatted(one, two),
            property("TIME", type, "label = \"T\"")
                + "[[view]]\nname = \"Sums\"\n[[view.block]]\nquery = \"todo:any\"\n"
                + "group_by = \"category\"\ncolumns = [\"TIME\", \"NOTE\"]\nsum = \"TIME\"\n",
            "Sums");
    HeadlessFx.awaitLayout(window.scene);
    List<Label> times = cells().stream().filter(cell -> !cell.getText().isEmpty()).toList();
    assertEquals(
        List.of(messages.decimal(one), messages.decimal(two)),
        times.stream().map(Label::getText).toList());
    List<Label> totals =
        fx(() ->
            window.scene.getRoot().lookupAll(".line-value").stream()
                .map(Label.class::cast)
                .filter(label -> label.isVisible() && !label.getText().isEmpty())
                .toList());
    assertTrue(totals.size() >= 2);
    Snapshots.save("property-totals-" + type, window.scene);
    double end = times.getFirst().getLayoutX() + times.getFirst().getWidth();
    for (Label total : totals) {
      assertEquals(messages.decimal(all), total.getText());
      assertEquals(end, total.getLayoutX() + total.getWidth(), 0.01);
      assertTrue(total.getWidth() <= times.getFirst().getWidth());
    }
  }

  /** Counts and places only: the texts of the demonstration stay out of the tests. */
  @Test
  void theColumnsOfTheSampleAreAlignedAndAsWideAsTheirContent() {
    files.today = LocalDate.of(2026, 12, 2);
    window = EntryWindow.demo(files, messages, "To bill");
    List<Label> names = columnNames();
    assertEquals(2, names.size());
    List<Label> cells = cells();
    assertTrue(cells.size() >= 4);
    assertEquals(0, cells.size() % 2);
    for (int i = 0; i < cells.size(); i++) {
      Label name = names.get(i % 2);
      assertEquals(name.getLayoutX(), cells.get(i).getLayoutX(), "cell " + i);
      assertEquals(name.getWidth(), cells.get(i).getWidth(), "cell " + i);
      assertFalse(cells.get(i).isTextTruncated(), "cell " + i);
    }
    assertTrue(names.getFirst().getWidth() < names.getLast().getWidth());
  }

  // --- What it looks like ------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshotsOfTheEditors(Language language) {
    messages = Messages.load(language);
    open(
        """
        #+PROPERTY: SITE north
        #+PROPERTY: TASTE_ALL sweet sour :ETC
        * Garden of Dupont
        :PROPERTIES:
        :CLIENT: Dupont
        :END:
        ** TODO Water the plants
        :PROPERTIES:
        :TIME: 1:30
        :COST: much
        :SIZE: small
        :TASTE: sweet
        :DAY: 2024-03-01
        :CASE: 7a1c52b0-0c1f-4b5d-9d7e-0e8f5c2b7a11
        :END:
        """,
        FAMILY_TYPES.replace(property("COST", "decimal", ""), "")
            + COLUMN_TYPES.replace("SITE", "PAGE")
            + property("CASE", "uuid", "label = \"Case\""));
    window.select("Water the plants");
    assertEquals(List.of("TIME", "COST", "SIZE", "TASTE", "DAY", "CASE", "CLIENT", "SITE"), keys());
    assertEquals(Optional.empty(), window.model().properties().getFirst().origin());
    HeadlessFx.run(() -> {
      var scroll = (ScrollPane) window.scene.lookup(".inspector-pane").lookup(".scroll-pane");
      scroll.setVvalue(0.5);
    });
    HeadlessFx.awaitLayout(window.scene);
    Snapshots.save("property-editors-" + language.name().toLowerCase(Locale.ROOT), window.scene);
  }
}
