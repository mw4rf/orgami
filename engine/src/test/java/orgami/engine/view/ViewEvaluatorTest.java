package orgami.engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.GroupKey;
import orgami.engine.query.QueryError;
import orgami.engine.view.AgendaItem.Kind;
import orgami.engine.view.ViewResult.Group;
import orgami.engine.view.ViewResult.Row;
import orgami.orgcore.text.Span;

/** 2026-12-02 is a Wednesday. */
class ViewEvaluatorTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
  private static final AgendaSource NO_AGENDA =
      (_, _, _, _) -> {
        throw new AssertionError("no block asks for the agenda");
      };

  private static final String SAMPLE = Files.resource("/demo/preferences.toml");

  // --- The demonstration file ------------------------------------------------

  /** The lines were found by a script that shares nothing with the engine. */
  @Test
  void theViewsOfTheSampleEvaluateOnTheDemoFile() {
    Preferences sample = Files.preferences(SAMPLE);
    List<FileOutline> files = List.of(FileOutline.of(Files.demo()));
    ViewEvaluator evaluator = new ViewEvaluator(sample, NO_AGENDA);
    List<String> shown = new ArrayList<>();
    for (ViewPreferences view : sample.views()) {
      ViewResult result = evaluator.evaluate(view, files, TODAY);
      for (ViewResult.Block block : result.blocks()) {
        assertEquals(List.of(), block.problems(), view.name());
        shown.add(view.name() + "/" + block.title() + ": " + lines(block));
      }
    }

    String toBill =
        "ALBA-LIT/YVON 1, ALBA-VDB 1, ALBA/BRUNET 2, ALBA/ODT 1, ALBA01 1, ALBA01/ENQUETE_CSE 2,"
            + " ALBA01/KERMADEC 2, CNALBA 1, CNALBA-Conseil 6";
    assertEquals(
        List.of(
            "Hearings/Upcoming hearings: 2027-02-23 [307], 2027-09-13 [663]",
            "Deadlines/Procedural deadlines: 2027-02-14 [687], 2027-04-16 [681],"
                + " 2027-05-07 [675], 2027-07-16 [669]",
            "Waiting/Waiting for others: ALBA/FERRAND [317]"),
        shown.subList(0, 3));
    assertEquals(
        toBill,
        evaluator
            .evaluate(sample.views().get(3), files, TODAY)
            .blocks()
            .getFirst()
            .groups()
            .stream()
            .map(group -> name(group.key()) + " " + group.rows().size())
            .collect(Collectors.joining(", ")));
  }

  @Test
  void theCellsOfARowAreTheTypedPropertiesOfTheColumns() {
    Preferences sample = Files.preferences(SAMPLE);
    ViewResult.Block block =
        new ViewEvaluator(sample, NO_AGENDA)
            .evaluate(sample.views().get(3), List.of(FileOutline.of(Files.demo())), TODAY)
            .blocks()
            .getFirst();

    assertEquals(
        List.of(
            new ViewResult.Column("BILL_TIME", "Hours", Type.DECIMAL),
            new ViewResult.Column("PELIKAN_BILLING_LABEL", "Label", Type.ENUM)),
        block.columns());
    Row first =
        block.groups().stream()
            .flatMap(group -> group.rows().stream())
            .filter(row -> row.entry().line() + 1 == 16)
            .findFirst()
            .orElseThrow();
    assertEquals(
        List.of(
            new ViewResult.Cell(
                Optional.of("2"), Optional.of(new TypedValue.Decimal(java.math.BigDecimal.TWO))),
            new ViewResult.Cell(
                Optional.of("Visioconférence"),
                Optional.of(new TypedValue.Choice("Visioconférence")))),
        first.cells());
  }

  // --- Built-in views --------------------------------------------------------

  @Test
  void theBuiltInViewsAreWrittenAsThoseOfAUser() {
    List<ViewPreferences> views = Views.of(Preferences.DEFAULTS);

    assertEquals(
        List.of("Today", "Upcoming", "Deadlines", "Stuck Projects"),
        views.stream().map(ViewPreferences::name).toList());
    // Put in a preferences file, the same text gives the same views.
    assertEquals(views, Files.preferences(Views.BUILT_IN).views());
  }

  @Test
  void aViewOfTheUserReplacesTheBuiltInOneOfTheSameName() {
    Preferences sample = Files.preferences(SAMPLE);

    List<ViewPreferences> views = Views.of(sample);

    assertEquals(
        List.of(
            "Today", "Upcoming", "Deadlines", "Stuck Projects", "Hearings", "Waiting", "To bill"),
        views.stream().map(ViewPreferences::name).toList());
    assertEquals(sample.views().get(1), views.get(2));
  }

  /** An agenda that has one item on each of the days it is asked for. */
  @Test
  void theBuiltInAgendaViewsAskForTheirDays() {
    FileOutline file = outline("one.org", "* TODO a\n");
    AgendaSource daily =
        (files, first, last, today) ->
            first
                .datesUntil(last.plusDays(1))
                .map(day -> item(files.getFirst().entries().getFirst(), day, Kind.SCHEDULED))
                .toList();
    ViewEvaluator evaluator = new ViewEvaluator(Preferences.DEFAULTS, daily);
    List<ViewPreferences> views = Views.of(Preferences.DEFAULTS);

    List<Group> today =
        evaluator.evaluate(views.get(0), List.of(file), TODAY).blocks().getFirst().groups();
    assertEquals(1, today.size());
    assertEquals(
        TODAY, today.getFirst().rows().getFirst().item().flatMap(AgendaItem::day).orElseThrow());

    List<Group> upcoming =
        evaluator.evaluate(views.get(1), List.of(file), TODAY).blocks().getFirst().groups();
    assertEquals(
        TODAY.datesUntil(TODAY.plusDays(14)).map(GroupKey.Day::new).toList(),
        upcoming.stream().map(Group::key).toList());
  }

  // --- Agenda blocks ---------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "day | 2026-12-02 | 2026-12-02",
        "week | 2026-11-29 | 2026-12-05",
        "fortnight | 2026-11-29 | 2026-12-12",
        "month | 2026-12-01 | 2026-12-31",
        "year | 2026-01-01 | 2026-12-31",
        "7 | 2026-12-02 | 2026-12-08",
      })
  void aSpanHasItsDays(String span, LocalDate first, LocalDate last) {
    String value = span.matches("\\d+") ? span : "\"" + span + "\"";
    List<List<LocalDate>> asked = new ArrayList<>();
    AgendaSource source =
        (_, from, to, today) -> {
          asked.add(List.of(from, to, today));
          return List.of();
        };

    evaluate("agenda.week_start = \"sunday\"\n" + view("agenda = " + value), source, "* a\n");

    assertEquals(List.of(List.of(first, last, TODAY)), asked);
  }

  /** The items come in the order of the source, and the query leaves some out. */
  @Test
  void theItemsOfTheAgendaAreGroupedByTheirDay() {
    AgendaSource source =
        (files, first, _, _) -> {
          List<EntryInfo> entries = files.getFirst().entries();
          return List.of(
              item(entries.get(2), first, Kind.DEADLINE_WARNING),
              item(entries.get(0), first, Kind.SCHEDULED),
              item(entries.get(1), first, Kind.TIMESTAMP),
              item(entries.get(0), first.plusDays(1), Kind.RANGE));
        };

    ViewResult.Block block =
        evaluate(
            view("agenda = 2\nquery = \"not done\"\ngroup_by = \"day\""),
            source,
            "* TODO a\n* DONE b\n* c\n");

    assertEquals("2026-12-02 [3, 1], 2026-12-03 [1]", lines(block));
    assertEquals(
        List.of(Kind.DEADLINE_WARNING, Kind.SCHEDULED),
        block.groups().getFirst().rows().stream()
            .map(row -> row.item().orElseThrow().kind())
            .toList());
  }

  private static AgendaItem item(EntryInfo entry, LocalDate day, Kind kind) {
    return new AgendaItem(
        entry,
        Optional.of(day),
        kind,
        Optional.empty(),
        new Span(0, 0),
        Optional.empty(),
        Optional.of(day),
        false,
        Optional.empty(),
        0,
        Optional.empty(),
        Optional.empty());
  }

  // --- Groups and order ------------------------------------------------------

  private static final String TASKS =
      """
      * TODO [#C] beta :x:y:
      SCHEDULED: <2026-12-04 Fri 10:00> DEADLINE: <2026-12-20 Sun>
      :PROPERTIES:
      :Effort: 2:00
      :END:
      * DONE Alpha :y:
      SCHEDULED: <2026-12-04 Fri 9:00>
      :PROPERTIES:
      :Effort: 90
      :CATEGORY: Zoo
      :END:
      ** delta
      Some <2026-12-01 Tue> day.
      ** TODO [#A] gamma
      SCHEDULED: <2026-12-04 Fri> DEADLINE: <2026-12-03 Thu>
      :PROPERTIES:
      :Effort: soon
      :END:
      * COMMENT epsilon
      * zeta :ARCHIVE:
      ** eta
      """;

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "none | everything [1, 6, 12, 14]",
        "category | tasks [1], Zoo [6, 12, 14]",
        "keyword | DONE [6], TODO [1, 14], missing [12]",
        "tag | x [1], y [1, 6, 12, 14]",
        "parent | 6 [12, 14], missing [1, 6]",
        "file | tasks.org [1, 6, 12, 14]",
        "day | 2026-12-01 [12], 2026-12-04 [1, 6, 14]",
        "month | 2026-12 [1, 6, 12, 14]",
        "property:effort | 1:30 [6], 2:00 [1], soon [14], missing [12]",
      })
  void rowsAreGrouped(String groupBy, String expected) {
    ViewResult.Block block =
        evaluate(
            EFFORT + view("query = \"todo:any or todo:none\"\ngroup_by = \"" + groupBy + "\""),
            NO_AGENDA,
            TASKS);

    assertEquals(expected, lines(block));
  }

  /** The days are those of the query, as for the grouping by day. */
  @Test
  void monthsAreInOrder() {
    assertEquals(
        "2026-11 [3], 2027-01 [1], missing [5]",
        lines(
            evaluate(
                view("query = \"dead:any or c\"\ngroup_by = \"month\""),
                NO_AGENDA,
                "* a\nSCHEDULED: <2026-12-04 Fri> DEADLINE: <2027-01-04 Mon>\n"
                    + "* b\nDEADLINE: <2026-11-04 Wed>\n* c\n")));
  }

  /** What the query asks for decides, but not what it leaves out. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "dead:any | 2026-12-03 [14], 2026-12-20 [1]",
        "sched:any and dead:any | 2026-12-04 [1, 14]",
        "todo:TODO and not dead:2027 | 2026-12-04 [1, 14]",
        "beta or delta or dead:none and Alpha | 2026-12-01 [12], 2026-12-04 [1, 6]",
      })
  void theDayIsTheOneOfTheQuery(String query, String expected) {
    assertEquals(
        expected,
        lines(evaluate(view("query = \"" + query + "\"\ngroup_by = \"day\""), NO_AGENDA, TASKS)));
  }

  @Test
  void anEntryWithoutDayIsInTheLastGroup() {
    assertEquals(
        "2026-12-04 [3], missing [1, 2]",
        lines(
            evaluate(
                view("query = \"todo:none\"\ngroup_by = \"day\""),
                NO_AGENDA,
                "* a\n* b <2026-02-30 Mon>\n* c <2026-12-04 Fri>\n")));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "'title' | 6 1 12 14",
        "'-title' | 14 12 1 6",
        "'priority', 'title' | 14 6 12 1",
        "'scheduled' | 14 6 1 12",
        "'-scheduled' | 1 6 14 12",
        "'deadline' | 14 1 6 12",
        "'-deadline' | 1 14 6 12",
        "'closed' | 1 6 12 14",
        "'category', '-title' | 1 14 12 6",
        "'keyword' | 6 1 14 12",
        "'Effort' | 6 1 12 14",
        "'-effort' | 1 6 12 14",
      })
  void rowsAreSorted(String sort, String expected) {
    ViewResult.Block block =
        evaluate(
            view("query = \"todo:any or todo:none\"\nsort = [" + sort + "]"), NO_AGENDA, TASKS);

    assertEquals("everything [" + expected.replace(" ", ", ") + "]", lines(block));
  }

  /** Only a block that names no order has it, and the agenda keeps its own. */
  @Test
  void theUsualOrderIsForTheBlocksThatNameNone() {
    String usual = "lists.default_sort = [\"-title\"]\n";
    String tasks = "* TODO b\nSCHEDULED: <2026-11-12 Thu>\n* TODO c\n* TODO a\n";
    String query = "query = \"todo:any\"";
    assertEquals("everything [1, 3, 4]", lines(evaluate(view(query), NO_AGENDA, tasks)));
    assertEquals("everything [3, 1, 4]", lines(evaluate(usual + view(query), NO_AGENDA, tasks)));
    assertEquals(
        "everything [4, 1, 3]",
        lines(evaluate(usual + view(query + "\nsort = [\"title\"]"), NO_AGENDA, tasks)));

    List<AgendaItem> items = new ArrayList<>();
    AgendaSource source =
        (outlines, _, _, _) -> {
          outlines
              .getFirst()
              .entries()
              .forEach(entry -> items.add(item(entry, TODAY, Kind.SCHEDULED)));
          return items;
        };
    assertEquals(
        List.of(1, 3, 4),
        evaluate(usual + view("agenda = \"day\""), source, tasks).groups().stream()
            .flatMap(group -> group.rows().stream())
            .map(row -> row.entry().line() + 1)
            .toList());
  }

  @Test
  void filesAreInTheOrderOfTheCaller() {
    Preferences preferences = Files.preferences(view("query = \"a\""));

    ViewResult result =
        new ViewEvaluator(preferences, NO_AGENDA)
            .evaluate(
                preferences.views().getFirst(),
                List.of(outline("b.org", "* a\n"), outline("a.org", "\n* a\n")),
                TODAY);

    assertEquals("everything [1, 2]", lines(result.blocks().getFirst()));
  }

  // --- Problems --------------------------------------------------------------

  @Test
  void anInvalidQueryIsAProblemOfItsBlockOnly() {
    Preferences preferences =
        Files.preferences(
            view("title = \"One\"\nquery = \"a and tags:x\"")
                + "[[view.block]]\nquery = \"a\"\nsort = [\"size\", \"title\"]\n");

    ViewResult result =
        new ViewEvaluator(preferences, NO_AGENDA)
            .evaluate(preferences.views().getFirst(), List.of(outline("a.org", "* a\n")), TODAY);

    assertEquals(
        List.of(
            new ViewResult.Block(
                "One",
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                List.of(
                    new ViewProblem.BadQuery(
                        new QueryError(QueryError.Kind.UNKNOWN_FILTER, 6, 5))))),
        result.blocks().subList(0, 1));
    assertEquals(
        List.of(new ViewProblem.UnknownSort("size")), result.blocks().getLast().problems());
    assertEquals("everything [1]", lines(result.blocks().getLast()));
  }

  @Test
  void whatIsWrongWithTheProjectsIsAProblemOfTheListsThatAskForThem() {
    String match = "projects.match = \"todo:TODO stuck\"\n";
    ViewProblem bad =
        new ViewProblem.BadProjects(new QueryError(QueryError.Kind.PROJECT_IN_ITSELF, 10, 5));
    String nothing = "projects.next_keywords = []\nprojects.next_text = \" \"\n";

    assertEquals(List.of(bad), problems(match, "not (a or stuck)"));
    assertEquals(List.of(bad), problems(match, "project"));
    assertEquals(List.of(), problems(match, "a"));
    assertEquals(List.of(new ViewProblem.NoNextAction()), problems(nothing, "stuck"));
    assertEquals(List.of(), problems("projects.next_text = \"x\"\n", "stuck"));
  }

  private static List<ViewProblem> problems(String projects, String query) {
    Preferences preferences = Files.preferences(projects + view("query = \"" + query + "\""));
    ViewResult.Block block =
        new ViewEvaluator(preferences, NO_AGENDA)
            .evaluate(preferences.views().getFirst(), List.of(outline("a.org", "* a\n")), TODAY)
            .blocks()
            .getFirst();
    assertTrue(block.problems().isEmpty() || block.groups().isEmpty());
    return block.problems();
  }

  /** The reader makes none, but it must not list every entry. */
  @Test
  void aBlockWithNeitherQueryNorAgendaHasNoRow() {
    ViewPreferences view =
        new ViewPreferences(
            "V",
            Optional.empty(),
            List.of(
                new ViewPreferences.Block(
                    "",
                    "",
                    Optional.empty(),
                    ViewPreferences.NamedGroup.NONE,
                    List.of(),
                    List.of(),
                    Optional.empty())));

    ViewResult.Block block =
        new ViewEvaluator(Preferences.DEFAULTS, NO_AGENDA)
            .evaluate(view, List.of(outline("a.org", "* a\n")), TODAY)
            .blocks()
            .getFirst();

    assertEquals(
        List.of(new ViewProblem.BadQuery(new QueryError(QueryError.Kind.EMPTY, 0, 0))),
        block.problems());
    assertEquals(List.of(), block.groups());
  }

  @Test
  void aValueThatDoesNotMatchItsTypeIsShownAsText() {
    ViewResult.Block block =
        evaluate(
            EFFORT + view("query = \"todo:TODO or delta\"\ncolumns = [\"Effort\"]"),
            NO_AGENDA,
            TASKS);

    List<ViewResult.Cell> cells =
        block.groups().getFirst().rows().stream().map(row -> row.cells().getFirst()).toList();
    assertEquals(new ViewResult.Cell(Optional.empty(), Optional.empty()), cells.get(1));
    assertEquals(new ViewResult.Cell(Optional.of("soon"), Optional.empty()), cells.get(2));
    assertEquals(
        List.of(false, false, true), cells.stream().map(ViewResult.Cell::isInvalid).toList());
  }

  /** Its next day from today on; the last one if all are past. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "group_by = 'day' | "
            + "2026-11-05 [7], 2026-12-02 [5], 2026-12-05 [3], 2026-12-10 [1], missing [9]",
        "group_by = 'month' | 2026-11 [7], 2026-12 [1, 3, 5], missing [9]",
        "sort = ['scheduled'] | everything [7, 5, 3, 1, 9]",
        "sort = ['-scheduled'] | everything [1, 3, 5, 7, 9]",
      })
  void aComputedDateIsOnItsNextDay(String how, String expected) {
    assertEquals(
        expected,
        lines(
            evaluate(
                view("query = \"sched:any\"\n" + how.replace('\'', '"')),
                NO_AGENDA,
                """
                * second Thursday
                SCHEDULED: <%%(diary-float t 4 2)>
                * date
                SCHEDULED: <2026-12-05 Sat>
                * today
                SCHEDULED: <%%(diary-float t 3 1)>
                * past
                SCHEDULED: <%%(diary-block 11 1 2026 11 5 2026)>
                * unread
                SCHEDULED: <%%(my-days)>
                """)));
  }

  private static final String EFFORT = "[[property]]\nkey = \"Effort\"\ntype = \"duration\"\n";

  // --- Helpers ---------------------------------------------------------------

  private static String view(String block) {
    return "[[view]]\nname = \"V\"\n[[view.block]]\n" + block + "\n";
  }

  private static ViewResult.Block evaluate(String text, AgendaSource source, String tasks) {
    Preferences preferences = Files.preferences(text);
    ViewResult result =
        new ViewEvaluator(preferences, source)
            .evaluate(preferences.views().getFirst(), List.of(outline("tasks.org", tasks)), TODAY);
    assertEquals(1, result.blocks().size());
    assertTrue(result.blocks().getFirst().problems().isEmpty());
    return result.blocks().getFirst();
  }

  private static FileOutline outline(String path, String text) {
    return FileOutline.of(Files.file(path, "", text));
  }

  /** Returns the groups with the lines of their entries, from 1. */
  private static String lines(ViewResult.Block block) {
    return block.groups().stream()
        .map(group ->
            name(group.key())
                + " "
                + group.rows().stream().map(row -> row.entry().line() + 1).toList())
        .collect(Collectors.joining(", "));
  }

  private static String name(GroupKey key) {
    return switch (key) {
      case GroupKey.Everything _ -> "everything";
      case GroupKey.Day(LocalDate date) -> date.toString();
      case GroupKey.Named(String name) -> name;
      case GroupKey.InFile(java.nio.file.Path path) -> path.toString();
      case GroupKey.Under(EntryInfo parent) -> Integer.toString(parent.line() + 1);
      case GroupKey.Missing _ -> "missing";
      case GroupKey.Month(YearMonth month) -> month.toString();
      case GroupKey.Value(TypedValue value) -> value.format();
    };
  }
}
