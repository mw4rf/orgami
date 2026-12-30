package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.settings.OrgFile;

/** Queries on small files; 2026-12-02 is a Wednesday. */
class QueryMatcherTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  private static final String PREFERENCES =
      """
      [[todo.sequence]]
      active = ["TODO", "WAIT"]
      done = ["DONE", "LOST"]
      [[property]]
      key = "Hours"
      type = "decimal"
      [[property]]
      key = "Pages"
      type = "integer"
      [[property]]
      key = "Due"
      type = "date"
      [[property]]
      key = "Owner"
      inherit = true
      """;

  private static final String TASKS =
      """
      #+CATEGORY: house
      #+FILETAGS: :all:
      * a Structure :garden:
      :PROPERTIES:
      :Owner: Anna Bee
      :END:
      ** TODO [#A] b Water :plants:
      Two litres of WATER.
      ** WAIT c Order
      :PROPERTIES:
      :CATEGORY: shop/online
      :Hours: 1.50
      :Pages: 12
      :Effort: 1:30
      :Due: [2026-12-04 Fri]
      :Owner: nil
      :END:
      ** DONE [#C] d WAIT is only a word here
      :PROPERTIES:
      :Hours: many
      :Effort: 2h
      :Pages: 9
      :END:
      * LOST e Archived :ARCHIVE:
      """;

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "todo:WAIT | c",
        "todo:wait | ''",
        "todo:any | b c d e",
        "todo:none | a",
        "level:1 | a e",
        "level:>1 | b c d",
        "level:!=2 | a e",
        "level:<=2 | a b c d e",
        "project | b c",
        "stuck | c",
        "todo:active | b c",
        "done | d e",
        "not done | a b c",
        "tag:garden | a b c d",
        "tag:Garden | ''",
        "tag:all and not tag:garden | e",
        "cat:house | a b d e",
        "cat:shop/online | c",
        "cat:shop | ''",
        "prio:A | b",
        "prio:B | a c e",
        "prio:>B | b",
        "prio:<=B | a c d e",
        "prio:!=B | b d",
        "prop:owner | a b d",
        "not prop:Owner | c e",
        "prop:Owner=\"Anna Bee\" | a b d",
        "prop:Owner=\"anna bee\" | ''",
        "prop:Owner~bEE | a b d",
        "prop:Hours=1.5 | c",
        "prop:Hours!=2 | c d",
        "prop:Hours>1 | c",
        "prop:Hours<100 | c",
        "prop:Pages>9 | c",
        "prop:Pages>=8.5 | c d",
        "prop:Effort=90 | c",
        "prop:Effort>1h | c d",
        "prop:Effort<1:45 | c",
        "prop:Due=this-week | c",
        "prop:Due>today | c",
        "prop:Due<2026-12-04 | ''",
        "prop:Due!=2026-12-03 | c",
        "water | b",
        "LITRES | b",
        "wait | d",
        "\"of water\" | b",
        "Anna | ''",
        "file:home | a b c d e",
        "file:HOME.org | a b c d e",
        "file:work/home | a b c d e",
        "file:work/ | a b c d e",
        "file:org/work/ | a b c d e",
        "file:w*k/h*.org | a b c d e",
        "file:home/ | ''",
        "file:ome | ''",
        "file:org/home | ''",
        "file:/ | ''",
        "done or tag:plants and not water | d e",
        "(done or tag:plants) and not water | d e",
        "(done or tag:plants) water | b",
      })
  void aQuerySelects(String query, String expected) {
    assertEquals(expected, select(query, PREFERENCES, TASKS));
  }

  /** Under {@code #+STARTUP: odd}, three stars are the second level. */
  @Test
  void levelsCountAsForOrg() {
    String text = "#+STARTUP: odd\n* a\n*** b\n***** c\n";

    assertEquals("b c", select("level:>=2", "", text));
    assertEquals("b", select("level:2", "", text));
    assertEquals("c", select("level:3", "", text.replace("odd", "odd oddeven\n#+STARTUP: odd")));
    assertEquals("b", select("level:3", "", text.replace("odd", "odd oddeven")));
  }

  private static final String DATES =
      """
      * a
      SCHEDULED: <2026-12-02 Wed 10:00>
      * b
      SCHEDULED: <2026-11-30 Mon> DEADLINE: <2026-12-08 Tue -3d>
      * c
      CLOSED: [2026-12-01 Tue 08:00]
      * d
      SCHEDULED: <2026-11-29 Sun>--<2026-12-05 Sat>
      * e
      SCHEDULED:
      * f
      DEADLINE: <2026-02-30 Mon>
      * g
      SCHEDULED: <%%(diary-float 12 5 2)>
      * h on <2026-12-06 Sun> and not [2026-12-07 Mon]
      * i
      SCHEDULED: <2026-11-02 Mon +1w>
      * j

      DEADLINE: <2027-01-02 Sat>
      * k
      """;

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "sched:any | a b d g i",
        "sched:none | c e f h j k",
        "sched:today | a d",
        "sched:<today | b d i",
        "sched:<=today | a b d i",
        "sched:>today | d",
        "sched:yesterday | d",
        "sched:-2d | b d",
        "sched:this-week | a b d",
        "sched:last-week | d",
        "sched:2026-11 | b d i",
        "sched:2026-11-29..-2d | b d",
        "sched:today..-1d | ''",
        "dead:any | b f",
        "dead:2026 | b",
        "dead:+6d | b",
        "dead:..+1w | b",
        "dead:next-week | b",
        "closed:yesterday | c",
        "closed:this-month | c",
        "date:any | a b d f g h i j",
        "date:none | c e k",
        "date:2026-12-06..2026-12-07 | h",
        "date:2027 | j",
        "date:next-month | j",
        "date:this-year | a b d h i",
      })
  void aQueryOnDatesSelects(String query, String expected) {
    assertEquals(expected, select(query, "", DATES));
  }

  @ParameterizedTest
  @CsvSource({"MONDAY, a b d", "SUNDAY, a b d", "WEDNESDAY, a d", "THURSDAY, a b d"})
  void theWeekStartsOnTheDayOfThePreferences(DayOfWeek start, String expected) {
    assertEquals(expected, select("sched:this-week", "", DATES, start));
  }

  /** A line that is not directly after the headline has no scheduled date, only a timestamp. */
  @Test
  void theDemoFileHasTheFiguresOfItsNotes() {
    assertEquals(17, count("todo:FACTURER"));
    assertEquals(170 + 17, count("done"));
    assertEquals(82, count("not done"));
    assertEquals(106, count("sched:any"));
    assertEquals(33, count("dead:any"));
    assertEquals(182, count("closed:any"));
    assertEquals(44, count("prop:BILL_TIME"));
    assertEquals(1, count("prop:BILL_TIME<1"));
    assertEquals(1, count("sched:..1971 or dead:..1971"));
  }

  private static int count(String query) {
    OrgFile demo = Files.demo();
    QueryMatcher matcher = matcher(query, demo.settings().properties(), DayOfWeek.MONDAY);
    return (int) FileOutline.of(demo).entries().stream().filter(matcher).count();
  }

  @ParameterizedTest
  @ValueSource(strings = {"prop:Hours>two", "prop:Owner>a"})
  void aTestThatTheParserRejectsNeverHolds(String text) {
    // Read without the declarations, or made by hand.
    var test =
        new Query.Property(
            text.substring(5, text.indexOf('>')),
            java.util.Optional.of(
                new Query.ValueTest(Comparison.GREATER, text.substring(text.indexOf('>') + 1))));
    OrgFile file = Files.file("x.org", PREFERENCES, TASKS);
    QueryMatcher matcher =
        new QueryMatcher(test, file.settings().properties(), TODAY, DayOfWeek.MONDAY);

    assertEquals(0, FileOutline.of(file).entries().stream().filter(matcher).count());
  }

  private static String select(String query, String preferences, String text) {
    return select(query, preferences, text, DayOfWeek.MONDAY);
  }

  /** Returns the letters that start the titles of the entries found. */
  private static String select(String query, String preferences, String text, DayOfWeek weekStart) {
    OrgFile file = Files.file("org/work/home.org", preferences, text);
    return FileOutline.of(file).entries().stream()
        .filter(matcher(query, file.settings().properties(), weekStart))
        .map(EntryInfo::title)
        .map(title -> title.substring(0, 1))
        .collect(Collectors.joining(" "));
  }

  private static QueryMatcher matcher(
      String query, List<TypedProperty> properties, DayOfWeek weekStart) {
    return new QueryMatcher(
        assertInstanceOf(ParsedQuery.Valid.class, QueryParser.parse(query, properties), query)
            .query(),
        properties,
        TODAY,
        weekStart);
  }
}
