package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DateMark.Kind;
import orgami.app.model.DateMark.Tone;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.Notice;
import orgami.app.model.ListItem.TotalRow;
import orgami.app.model.TitleRun.Style;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.theme.Tint;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.query.GroupKey;
import orgami.engine.query.QueryError;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;
import orgami.engine.view.WorkspaceAgenda;

/** The lists show what the engine found, on the demonstration file and on small texts. */
@ExtendWith(HeadlessFx.class)
class ViewRowsTest {
  private final Preferences preferences = SampleAgenda.preferences();
  private final Messages messages = Messages.load(Language.ENGLISH);
  private final ViewRows rows = new ViewRows(preferences, messages, SampleAgenda.TODAY);

  // --- Groups ----------------------------------------------------------------

  /** Each group of the engine is a title with its count, followed by its rows in order. */
  @ParameterizedTest
  @EnumSource(
      value = NamedGroup.class,
      names = {"DAY", "CATEGORY", "TAG", "KEYWORD", "PARENT", "FILE"})
  void groupsAndCountsAreThoseOfTheEngine(NamedGroup groupBy) {
    ViewResult result =
        SampleAgenda.evaluate(SampleAgenda.view("todo:any", groupBy), SampleAgenda.demo());
    AgendaList list = rows.of(result);

    List<List<Object>> expected = new ArrayList<>();
    for (ViewResult.Group group : result.blocks().getFirst().groups()) {
      List<Object> entries = new ArrayList<>(List.of(group.rows().size()));
      group.rows().forEach(row -> entries.add(row.entry()));
      expected.add(entries);
    }
    List<List<Object>> shown = new ArrayList<>();
    for (ListItem item : list.items()) {
      switch (item) {
        case GroupTitle title -> shown.add(new ArrayList<>(List.of(title.rows())));
        case EntryRow row -> shown.getLast().add(row.entry());
        default -> throw new AssertionError("" + item);
      }
    }
    assertTrue(expected.size() > 1 || groupBy == NamedGroup.FILE, "" + expected.size());
    assertEquals(expected, shown);
  }

  @Test
  void theViewsOfTheSampleHaveTheirTitlesAndCounts() {
    assertEquals(
        List.of(
            "# Procedural deadlines",
            "Sunday 14 February 2027: 1",
            "Friday 16 April 2027: 1",
            "Friday 7 May 2027: 1",
            "Friday 16 July 2027: 1"),
        titles(show("Deadlines")));
    assertEquals(
        List.of(
            "# Upcoming hearings", "Tuesday 23 February 2027: 1", "Monday 13 September 2027: 1"),
        titles(show("Hearings")));
    assertEquals(List.of("# Waiting for others", "ALBA/FERRAND: 1"), titles(show("Waiting")));
  }

  @Test
  void tagsGiveTheNamesOfTheirGroups() {
    ViewResult result =
        SampleAgenda.evaluate(SampleAgenda.view("todo:any", NamedGroup.TAG), SampleAgenda.demo());
    List<String> names =
        rows.of(result).items().stream()
            .filter(GroupTitle.class::isInstance)
            .map(item -> ((GroupTitle) item).name())
            .toList();

    assertEquals(
        result.blocks().getFirst().groups().stream()
            .map(group -> group.key() instanceof GroupKey.Named(String name) ? name : "None")
            .toList(),
        names);
    assertTrue(names.containsAll(List.of("audience", "None")), names.toString());
  }

  @Test
  void monthsAndPropertiesNameTheirGroups() {
    FileOutline file =
        SampleAgenda.outline(
            SampleAgenda.preferences(),
            """
            * TODO a
            DEADLINE: <2027-02-14 Sun>
            :PROPERTIES:
            :Client: Dupont
            :END:
            * TODO b
            """);
    assertEquals(
        List.of("February 2027", "No date"),
        groups(SampleAgenda.view("todo:any", NamedGroup.MONTH), file));
    assertEquals(
        List.of("Dupont", "None"),
        groups(SampleAgenda.view("todo:any", new ViewPreferences.PropertyGroup("client")), file));
  }

  private List<String> groups(ViewPreferences view, FileOutline file) {
    return rows.of(SampleAgenda.evaluate(view, file)).items().stream()
        .filter(GroupTitle.class::isInstance)
        .map(item -> ((GroupTitle) item).name())
        .toList();
  }

  @Test
  void aSumAddsATotalToEachGroupAndToTheBlock() {
    ViewResult result = SampleAgenda.evaluate(SampleAgenda.view("To bill"), SampleAgenda.demo());
    AgendaList list = rows.of(result);

    TotalRow total = (TotalRow) list.items().getLast();
    assertEquals("Total, Hours", total.label());
    assertEquals("65", total.value());
    assertEquals(
        result.blocks().get(1).groups().stream()
            .map(group -> Optional.of(messages.decimal(group.total().orElseThrow().format())))
            .toList(),
        list.items().stream()
            .filter(item -> item instanceof GroupTitle title && title.block() == 1)
            .map(item -> ((GroupTitle) item).total())
            .toList());
    // The columns belong to the first block.
    assertEquals(
        List.of("Hours", "Label"),
        ((BlockTitle) list.items().getFirst())
            .columns().stream().map(ListItem.Column::label).toList());
    assertEquals(List.of(), list.columnsAt(list.size() - 1));
    EntryRow first = firstRow(list);
    assertEquals(2, first.cells().size());
    assertTrue(first.cells().getFirst().number());
    assertFalse(first.cells().getLast().number());
    // The title of the group says it.
    assertTrue(
        list.items().stream()
            .noneMatch(item -> item instanceof EntryRow row && row.category().isPresent()));
  }

  // --- Rows ------------------------------------------------------------------

  /** The expectation is read from the preferences, not written here. */
  @Test
  void keywordsHaveTheColoursOfThePreferences() {
    AgendaList list =
        rows.of(
            SampleAgenda.evaluate(
                SampleAgenda.view("todo:any", NamedGroup.NONE), SampleAgenda.demo()));

    assertTrue(list.keywords().size() >= 3, "" + list.keywords().size());
    for (ListItem.KeywordMark keyword : list.keywords()) {
      Optional<String> color = preferences.todo().keywords().get(keyword.word()).color();
      assertTrue(color.isPresent(), keyword.word());
      assertEquals(Tint.of(color, Tint.NEUTRAL), keyword.tint(), keyword.word());
    }
    // Different colours, or a lookup that always gives the same one would pass.
    assertTrue(list.keywords().stream().map(ListItem.KeywordMark::tint).distinct().count() > 2);
  }

  @Test
  void aKeywordOfTheFileWithoutColourHasTheOneOfItsState() {
    List<EntryRow> shown = entries("#+TODO: LATER | GONE\n* LATER a\n* GONE b\n");

    assertEquals(
        List.of(Tint.OPEN, Tint.DONE),
        shown.stream().map(row -> row.keyword().orElseThrow().tint()).toList());
    assertEquals(List.of(false, true), shown.stream().map(EntryRow::done).toList());
  }

  @Test
  void titlesLoseTheirMarkup() {
    EntryRow row =
        entries(
                "* TODO [#A] Call *the /new/ court*, [[https://example.org][its site]] and =x= ~y~ [1/2] :a:\n")
            .getFirst();

    assertEquals("Call the new court, its site and x y [1/2]", row.plainTitle());
    assertEquals("A", row.priority().orElseThrow().text());
    assertTrue(row.priority().orElseThrow().highest());
    assertEquals(
        List.of(
            new TitleRun("Call ", Set.of()),
            new TitleRun("the ", Set.of(Style.BOLD)),
            new TitleRun("new", Set.of(Style.BOLD, Style.ITALIC)),
            new TitleRun(" court", Set.of(Style.BOLD)),
            new TitleRun(", ", Set.of()),
            new TitleRun("its site", Set.of(Style.LINK)),
            new TitleRun(" and ", Set.of()),
            new TitleRun("x", Set.of(Style.CODE)),
            new TitleRun(" ", Set.of()),
            new TitleRun("y", Set.of(Style.CODE)),
            new TitleRun(" ", Set.of()),
            new TitleRun("[1/2]", Set.of(Style.ANNOTATION))),
        row.title());
  }

  @Test
  void anEntryWithoutTitleSaysSo() {
    assertEquals("Untitled", entries("* TODO\n").getFirst().plainTitle());
  }

  @Test
  void datesHaveTheirWordsAndTheirUrgency() {
    List<EntryRow> shown =
        entries(
            """
            * TODO past
            DEADLINE: <2026-11-30 Mon> SCHEDULED: <2026-12-01 Tue 9:30>
            * TODO near
            DEADLINE: <2026-12-16 Wed>
            * TODO far
            DEADLINE: <2026-12-17 Thu>
            * TODO today
            DEADLINE: <2026-12-02 Wed> SCHEDULED: <2026-12-02 Wed 14:00-15:00>
            * DONE finished
            CLOSED: [2026-12-01 Tue 10:00] DEADLINE: <2026-11-30 Mon>
            * DONE only closed
            CLOSED: [2026-12-01 Tue 10:00]
            """);

    assertEquals(
        List.of(
            "SCHEDULED LATE Yesterday 9:30, DEADLINE OVERDUE 2 days ago",
            "DEADLINE SOON 16 Dec",
            "DEADLINE NORMAL 17 Dec",
            "SCHEDULED NORMAL Today 14:00, DEADLINE SOON Today",
            "DEADLINE NORMAL 2 days ago",
            "CLOSED NORMAL Yesterday 10:00"),
        shown.stream()
            .map(row ->
                row.dates().stream()
                    .map(date -> date.kind() + " " + date.tone() + " " + date.text())
                    .collect(Collectors.joining(", ")))
            .toList());
    assertEquals(
        "Scheduled Wednesday 2 December 2026 14:00–15:00",
        shown.get(3).date(Kind.SCHEDULED).orElseThrow().description());
    assertEquals(
        List.of("Deadline Monday 30 November 2026, overdue", "Deadline Monday 30 November 2026"),
        List.of(
            shown.get(0).date(Kind.DEADLINE).orElseThrow().description(),
            shown.get(4).date(Kind.DEADLINE).orElseThrow().description()));
  }

  @Test
  void theDayOfTheGroupIsNotRepeated() {
    AgendaList list =
        rows.of(
            SampleAgenda.evaluate(
                SampleAgenda.view("dead:any", NamedGroup.DAY),
                SampleAgenda.outline(
                    preferences,
                    """
                    * TODO a
                    DEADLINE: <2027-04-16 Fri>
                    * TODO b
                    DEADLINE: <2027-04-16 Fri 9:00-10:00>
                    """)));

    assertEquals(
        Set.of("Deadline", "9:00–10:00"),
        list.items().stream()
            .filter(EntryRow.class::isInstance)
            .map(item -> ((EntryRow) item).date(Kind.DEADLINE).orElseThrow().text())
            .collect(Collectors.toSet()));
    assertTrue(
        list.items().stream()
            .filter(EntryRow.class::isInstance)
            .allMatch(item -> ((EntryRow) item).dates().getFirst().tone() == Tone.NORMAL));
  }

  @Test
  void clockedTimesAndChangesOfStateHaveADate() {
    AgendaPreferences logged =
        preferences.agenda().withLogMode(EnumSet.of(LogRecordKind.CLOCK, LogRecordKind.STATE));
    List<FileOutline> files =
        List.of(
            SampleAgenda.outline(
                preferences,
                """
                * TODO a
                CLOCK: [2026-12-02 Wed 09:00]--[2026-12-02 Wed 10:30] =>  1:30
                * TODO b
                - State "TODO"       from "DONE"       [2026-12-02 Wed 11:15]
                """));
    WorkspaceAgenda agenda = WorkspaceAgenda.of(files, logged);
    ViewResult result =
        new ViewEvaluator(preferences, agenda::items)
            .evaluate(
                new ViewPreferences(
                    "Log",
                    Optional.empty(),
                    List.of(
                        new ViewPreferences.Block(
                            "",
                            "",
                            Optional.of(NamedSpan.DAY),
                            NamedGroup.NONE,
                            List.of(),
                            List.of(),
                            Optional.empty()))),
                files,
                SampleAgenda.TODAY);

    assertEquals(
        List.of(
            "Today 9:00, Clocked Wednesday 2 December 2026 9:00–10:30",
            "Today 11:15, State changed Wednesday 2 December 2026 11:15"),
        rows.of(result).items().stream()
            .map(item -> ((EntryRow) item).date(Kind.OTHER).orElseThrow())
            .map(date -> date.text() + ", " + date.description())
            .toList());
  }

  // --- Problems --------------------------------------------------------------

  @Test
  void aMistakeInAViewIsShownInItsPlace() {
    AgendaList list =
        rows.of(
            SampleAgenda.evaluate(
                SampleAgenda.view("(todo:any", NamedGroup.NONE), SampleAgenda.demo()));

    Notice notice = (Notice) list.items().getFirst();
    assertEquals(Notice.Kind.PROBLEM, notice.kind());
    assertTrue(
        notice.text().startsWith("The query of this list is not valid: a parenthesis is not"),
        notice.text());
  }

  @ParameterizedTest
  @EnumSource
  void everyMistakeOfAQueryHasItsWords(Language language) {
    for (QueryError.Kind kind : QueryError.Kind.values()) {
      assertFalse(Messages.load(language).text(kind.key()).isBlank());
    }
  }

  @Test
  void aViewWithoutEntriesIsEmpty() {
    assertEquals(
        0,
        rows.of(
                SampleAgenda.evaluate(
                    SampleAgenda.view("tag:nothing", NamedGroup.DAY), SampleAgenda.demo()))
            .size());
  }

  @Test
  void titlesAreNotParsedOnTheJavafxThread() {
    ViewResult result = SampleAgenda.evaluate(SampleAgenda.view("Waiting"), SampleAgenda.demo());

    assertThrows(IllegalStateException.class, () -> HeadlessFx.call(() -> rows.of(result)));
  }

  /** Nothing that describes a line for a log has a text of the file (plan/TESTING.md §7). */
  @Test
  void descriptionsHaveNoContent() {
    String secret = "Confidential";
    ViewPreferences view = SampleAgenda.view("todo:any", NamedGroup.CATEGORY);
    AgendaList list =
        rows.of(
            SampleAgenda.evaluate(
                view,
                SampleAgenda.outline(
                    preferences,
                    "#+CATEGORY: Confidential\n* TODO Confidential =Confidential= :Confidential:\n")));

    assertEquals(2, list.size());
    for (ListItem item : list.items()) {
      assertFalse(item.toString().contains(secret), item.getClass().getSimpleName());
    }
    EntryRow row = firstRow(list);
    assertFalse((row.title() + "" + row.tags() + row.keyword()).contains(secret));
  }

  private AgendaList show(String view) {
    return rows.of(SampleAgenda.evaluate(SampleAgenda.view(view), SampleAgenda.demo()));
  }

  @Test
  void aTaskThatHasToWaitIsMarked() {
    Preferences waiting =
        new PreferencesReader().read("todo.enforce_dependencies = true").preferences();
    AgendaList list =
        new ViewRows(waiting, messages, SampleAgenda.TODAY)
            .of(
                new ViewEvaluator(waiting, (files, first, last, today) -> List.of())
                    .evaluate(
                        SampleAgenda.view("todo:any", NamedGroup.NONE),
                        List.of(SampleAgenda.outline(waiting, "* TODO a\n** TODO b\n")),
                        SampleAgenda.TODAY));
    assertEquals(
        List.of(true, false),
        list.items().stream().map(item -> ((EntryRow) item).blocked()).toList());
    assertEquals(
        List.of(false, false),
        entries("* TODO a\n** TODO b\n").stream().map(EntryRow::blocked).toList());
  }

  private List<EntryRow> entries(String text) {
    return rows
        .of(
            SampleAgenda.evaluate(
                SampleAgenda.view("todo:any", NamedGroup.NONE),
                SampleAgenda.outline(preferences, text)))
        .items()
        .stream()
        .map(EntryRow.class::cast)
        .toList();
  }

  private static EntryRow firstRow(AgendaList list) {
    return (EntryRow) list.items().get(list.nextRow(0, 1));
  }

  private static List<String> titles(AgendaList list) {
    return list.items().stream()
        .filter(item -> !(item instanceof EntryRow))
        .map(item ->
            switch (item) {
              case BlockTitle block -> "# " + block.title();
              case GroupTitle group -> group.name() + ": " + group.rows();
              default -> "" + item;
            })
        .toList();
  }

  /** 2 December 2026 is the first Wednesday of its month. */
  @Test
  void theDatesOfTheDiaryShowTheirDay() {
    FileOutline file =
        SampleAgenda.outline(
            preferences,
            """
            * Club
            %%(diary-float t 3 1) Meeting
            * TODO Bill
            DEADLINE: <%%(diary-float t 3 1)>
            """);
    List<FileOutline> files = List.of(file);
    WorkspaceAgenda agenda = WorkspaceAgenda.of(files, preferences.agenda());
    ViewResult result =
        new ViewEvaluator(preferences, agenda::items)
            .evaluate(
                new ViewPreferences(
                    "Days",
                    Optional.empty(),
                    List.of(
                        new ViewPreferences.Block(
                            "",
                            "",
                            Optional.of(new AgendaPreferences.Days(1)),
                            NamedGroup.DAY,
                            List.of(),
                            List.of(),
                            Optional.empty()))),
                files,
                SampleAgenda.TODAY);
    List<EntryRow> found =
        rows.of(result).items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .toList();

    assertEquals(
        List.of("Bill", "Meeting"), found.stream().map(EntryRow::plainTitle).sorted().toList());
    for (EntryRow row : found) {
      assertEquals(1, row.dates().size());
      assertEquals(Optional.empty(), row.dates().getFirst().stamp());
      assertFalse(row.dates().getFirst().toString().contains("%%"));
    }
  }
}
