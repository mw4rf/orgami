package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.query.Query.And;
import orgami.engine.query.Query.Keyword;
import orgami.engine.query.Query.Not;
import orgami.engine.query.Query.Or;
import orgami.engine.query.Query.State;
import orgami.engine.query.Query.State.Status;
import orgami.engine.query.Query.Tag;
import orgami.engine.query.Query.Text;
import orgami.engine.query.QueryError.Kind;

class QueryParserTest {
  private static final List<TypedProperty> PROPERTIES =
      List.of(
          property("Hours", Type.DECIMAL),
          property("Due", Type.DATE),
          property("Owner", Type.TEXT));

  private static final Query A = new Text("a");
  private static final Query B = new Text("b");
  private static final Query C = new Text("c");

  private static TypedProperty property(String key, Type type) {
    return new TypedProperty(key, key, type, List.of(), false, false);
  }

  private static Query parse(String text) {
    return assertInstanceOf(ParsedQuery.Valid.class, QueryParser.parse(text, PROPERTIES), text)
        .query();
  }

  @Test
  void andBindsMoreThanOr() {
    assertEquals(new Or(List.of(A, new And(List.of(B, C)))), parse("a or b and c"));
    assertEquals(new Or(List.of(new And(List.of(A, B)), C)), parse("a and b or c"));
    assertEquals(new Or(List.of(new And(List.of(A, B)), C)), parse("a b or c"));
    assertEquals(new And(List.of(new Or(List.of(A, B)), C)), parse("(a or b) and c"));
  }

  @Test
  void notBindsMoreThanAnd() {
    assertEquals(new And(List.of(new Not(A), B)), parse("not a and b"));
    assertEquals(new Not(new And(List.of(A, B))), parse("not (a and b)"));
    assertEquals(new Not(new Not(A)), parse("not not a"));
    assertEquals(new And(List.of(A, new Not(B))), parse("a not(b)"));
  }

  @Test
  void aSeriesIsOneConditionAndParenthesesAreKept() {
    assertEquals(new And(List.of(A, B, C)), parse("a and b c"));
    assertEquals(new Or(List.of(A, B, C)), parse("a or b or c"));
    assertEquals(new And(List.of(A, new And(List.of(B, C)))), parse("a and (b and c)"));
    assertEquals(A, parse(" ( (a) ) "));
  }

  @Test
  void wordsOfTheLanguageAreTextsBetweenQuotesOrInCapitals() {
    assertEquals(new State(Status.DONE), parse("done"));
    assertEquals(new State(Status.DONE), parse("todo:done"));
    assertEquals(new State(Status.ANY), parse("todo:any"));
    assertEquals(new Text("done"), parse("\"done\""));
    assertEquals(Query.Condition.PROJECT, parse("project"));
    assertEquals(Query.Condition.BLOCKED, parse("blocked"));
    assertEquals("\"blocked\"", new Text("blocked").print());
    assertEquals(new Text("stuck"), parse("\"stuck\""));
    assertEquals("\"stuck\"", new Text("stuck").print());
    assertEquals(new Text("projects"), parse("projects"));
    assertEquals(new Keyword("done"), parse("todo:\"done\""));
    assertEquals(new And(List.of(A, new Text("OR"), B)), parse("a OR b"));
    assertEquals(new Text("orange"), parse("orange"));
  }

  @Test
  void aQuoteOrASpaceGoesBetweenQuotes() {
    assertEquals(new Text("a \"b\" \\ \\n"), parse("\"a \\\"b\\\" \\\\ \\n\""));
    assertEquals(new Query.Category("a (b)"), parse("cat:\"a (b)\""));
    assertEquals(new And(List.of(A, B)), parse("a\u00a0b"), "a no-break space is a space");
  }

  @Test
  void onlyLettersBeforeAColonMakeAFilter() {
    assertEquals(new Text("10:30"), parse("10:30"));
    assertEquals(new Text("a-b:c"), parse("a-b:c"));
    assertEquals(new Tag("été@home"), parse("tag:été@home"));
  }

  @Test
  void comparisonsAreRead() {
    assertEquals(new Query.Priority(Comparison.EQUAL, "A"), parse("prio:A"));
    assertEquals(new Query.Priority(Comparison.AT_LEAST, "10"), parse("prio:>=10"));
    assertEquals(new Query.Level(Comparison.EQUAL, 2), parse("level:=2"));
    assertEquals("level:2", parse("level:=2").print());
    assertEquals(new Query.Level(Comparison.LESS, 3), parse("level:<3"));
    assertEquals(new Query.Property("Owner", Optional.empty()), parse("prop:Owner"));
    assertEquals(test("Owner", Comparison.EQUAL, "a b"), parse("prop:Owner=\"a b\""));
    assertEquals(test("Owner", Comparison.EQUAL, ""), parse("prop:Owner=\"\""));
    assertEquals(test("Owner", Comparison.CONTAINS, "x"), parse("prop:Owner~x"));
    assertEquals(test("Hours", Comparison.NOT_EQUAL, "0.5"), parse("prop:Hours!=0.5"));
    assertEquals(test("Effort", Comparison.LESS, "1:30"), parse("prop:Effort<1:30"));
    assertEquals(test("Due", Comparison.AT_MOST, "+1w"), parse("prop:Due<=+1w"));
    assertEquals(test("Due", Comparison.EQUAL, "2026-01..today"), parse("prop:Due=2026-01..today"));
  }

  private static Query test(String key, Comparison comparison, String value) {
    return new Query.Property(key, Optional.of(new Query.ValueTest(comparison, value)));
  }

  @ParameterizedTest
  @CsvSource({
    "sched:any, sched:any",
    "dead:none, dead:none",
    "closed:2026-12-02, closed:2026-12-02",
    "date:2026-12, date:2026-12",
    "inactive:-1d..today, inactive:-1d..today",
    "sched:2026, sched:2026",
    "sched:tomorrow, sched:+1d",
    "sched:yesterday, sched:-1d",
    "sched:-0d, sched:today",
    "sched:<=today, sched:..today",
    "sched:>=today, sched:today..",
    "sched:<today, sched:<today",
    "sched:>next-month, sched:>next-month",
    "sched:last-week..+2w, sched:last-week..+2w",
  })
  void datesAreRead(String text, String usual) {
    assertEquals(usual, parse(text).print());
  }

  /** The text, the part concerned between bars, and what is wrong. */
  static Stream<List<Object>> errors() {
    return Stream.of(
        List.of("||", Kind.EMPTY),
        List.of("|  |", Kind.EMPTY),
        List.of("a or ||", Kind.EXPECTED_CONDITION),
        List.of("a and |or| b", Kind.EXPECTED_CONDITION),
        List.of("|and| b", Kind.EXPECTED_CONDITION),
        List.of("not ||", Kind.EXPECTED_CONDITION),
        List.of("a (|)|", Kind.EXPECTED_CONDITION),
        List.of("a |\"b c|", Kind.UNCLOSED_QUOTE),
        List.of("tag:|\"b\\\"|", Kind.UNCLOSED_QUOTE),
        List.of("a and |(|b or (c)", Kind.UNCLOSED_PARENTHESIS),
        List.of("a|)| b", Kind.UNEXPECTED_PARENTHESIS),
        List.of("|)|", Kind.UNEXPECTED_PARENTHESIS),
        List.of("a |tags:|x", Kind.UNKNOWN_FILTER),
        List.of("|TODO:|x", Kind.UNKNOWN_FILTER),
        List.of("|https:|//example.org", Kind.UNKNOWN_FILTER),
        List.of("a |tag:| b", Kind.MISSING_VALUE),
        List.of("|tag:\"\"|", Kind.MISSING_VALUE),
        List.of("|prop:|=x", Kind.MISSING_VALUE),
        List.of("|prop:Owner=|", Kind.MISSING_VALUE),
        List.of("|sched:|", Kind.MISSING_VALUE),
        List.of("sched:|soon|", Kind.INVALID_DATE),
        List.of("sched:|2026-02-30| a", Kind.INVALID_DATE),
        List.of("sched:|2026-13|", Kind.INVALID_DATE),
        List.of("sched:|..|", Kind.INVALID_DATE),
        List.of("sched:|today..soon|", Kind.INVALID_DATE),
        List.of("sched:|7d|", Kind.INVALID_DATE),
        List.of("sched:|\"today\"|", Kind.INVALID_DATE),
        List.of("prio:|a|", Kind.INVALID_PRIORITY),
        List.of("prio:>|65|", Kind.INVALID_PRIORITY),
        List.of("prio:~|A|", Kind.INVALID_PRIORITY),
        List.of("level:|0|", Kind.INVALID_LEVEL),
        List.of("a level:>=|two| b", Kind.INVALID_LEVEL),
        List.of("level:~|2|", Kind.INVALID_LEVEL),
        List.of("level:|1234567890|", Kind.INVALID_LEVEL),
        List.of("|level:|", Kind.MISSING_VALUE),
        List.of("|level:>=|", Kind.MISSING_VALUE),
        List.of("prop:Owner|!|x", Kind.INVALID_COMPARISON),
        List.of("prop:Hours|>two|", Kind.INVALID_PROPERTY_VALUE),
        List.of("prop:hours|=1,5| a", Kind.INVALID_PROPERTY_VALUE),
        List.of("prop:Due|=any|", Kind.INVALID_PROPERTY_VALUE),
        List.of("prop:Due|<today..|", Kind.INVALID_PROPERTY_VALUE),
        List.of("prop:Effort|=soon|", Kind.INVALID_PROPERTY_VALUE),
        List.of("prop:Owner|>=3|", Kind.PROPERTY_WITHOUT_ORDER),
        List.of("prop:Unknown|<3|", Kind.PROPERTY_WITHOUT_ORDER),
        List.of("(".repeat(100) + "|(|", Kind.TOO_DEEP),
        List.of("not ".repeat(100) + "|not| a", Kind.TOO_DEEP));
  }

  @ParameterizedTest
  @MethodSource("errors")
  void anErrorSaysWhatIsWrongAndWhere(List<Object> expected) {
    String marked = (String) expected.getFirst();
    int start = marked.indexOf('|');
    int end = marked.indexOf('|', start + 1) - 1;
    String text = marked.replace("|", "");

    assertEquals(
        new ParsedQuery.Invalid(new QueryError((Kind) expected.getLast(), start, end - start)),
        QueryParser.parse(text, PROPERTIES),
        text);
  }

  @Test
  void whatAProjectIsCannotReferToProjects() {
    for (Query.Condition word : List.of(Query.Condition.PROJECT, Query.Condition.STUCK)) {
      String text = "level:1 and (a or " + word.word() + ")";

      assertInstanceOf(ParsedQuery.Valid.class, QueryParser.parse(text, PROPERTIES));
      assertEquals(
          new ParsedQuery.Invalid(new QueryError(Kind.PROJECT_IN_ITSELF, 18, word.word().length())),
          QueryParser.parseProjects(text, PROPERTIES));
    }
    assertEquals(
        new ParsedQuery.Valid(new Text("stuck")),
        QueryParser.parseProjects("\"stuck\"", List.of()));
  }

  @Test
  void eachKindOfErrorIsTestedAndHasAKeyOfItsOwn() {
    Set<Object> tested = errors().map(List::getLast).collect(Collectors.toSet());
    tested.add(Kind.PROJECT_IN_ITSELF);

    assertEquals(EnumSet.allOf(Kind.class), tested);
    assertEquals(Kind.values().length, Stream.of(Kind.values()).map(Kind::key).distinct().count());
  }

  @Test
  void theDepthThatIsAllowedIsRead() {
    parse("(".repeat(100) + "a" + ")".repeat(100));
    for (String part : List.of("(", "not ", "(not ", "a or (")) {
      assertInstanceOf(
          ParsedQuery.Invalid.class, QueryParser.parse(part.repeat(200_000), PROPERTIES), part);
    }
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 4})
  void whatIsPrintedReadsBackAsTheSameQuery(long seed) {
    RandomQueries random = new RandomQueries(seed);
    for (int i = 0; i < 5000; i++) {
      Query query = random.next(4);
      String text = query.print();

      assertEquals(new ParsedQuery.Valid(query), QueryParser.parse(text, List.of()), text);
    }
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3, 4})
  void anyTextGivesAQueryOrAPlacedError(long seed) {
    RandomQueries random = new RandomQueries(seed);
    int valid = 0;
    for (int i = 0; i < 20_000; i++) {
      String text = random.text();
      switch (QueryParser.parse(text, PROPERTIES)) {
        case ParsedQuery.Valid(Query query) -> {
          assertEquals(query, parse(query.print()), text);
          new QueryMatcher(
              query, PROPERTIES, LocalDate.of(2026, 12, 28), java.time.DayOfWeek.MONDAY);
          valid++;
        }
        case ParsedQuery.Invalid(QueryError error) ->
            assertTrue(
                error.offset() >= 0
                    && error.length() >= 0
                    && error.offset() + error.length() <= text.length(),
                text);
      }
    }
    assertTrue(valid > 1000, "valid: " + valid);
  }

  /** Views, reminders and the export of the sample, and the examples of plan/CONFIG.md. */
  @Test
  void theQueriesOfThePreferencesAreValid() {
    Preferences sample = Files.preferences(Files.resource("/demo/preferences.toml"));
    Preferences document =
        Files.preferences(Files.resource("/orgami/engine/preferences/config-document.toml"));
    for (Preferences preferences : List.of(sample, document)) {
      List<String> queries =
          Stream.of(
                  preferences.views().stream()
                      .flatMap(view -> view.blocks().stream())
                      .map(block -> block.query()),
                  preferences.reminders().stream().map(reminder -> reminder.query()),
                  Stream.of(preferences.ical().include()))
              .flatMap(query -> query)
              .toList();

      assertTrue(queries.size() >= 4);
      for (String query : queries) {
        assertInstanceOf(
            ParsedQuery.Valid.class, QueryParser.parse(query, preferences.properties()), query);
      }
    }
  }
}
