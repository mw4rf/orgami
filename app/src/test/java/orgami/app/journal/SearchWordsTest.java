package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.SearchWords.Read;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryParser;

/** The two added ways to write a query, and what else of a text they leave as it is. */
class SearchWordsTest {
  private static final SearchWords ENGLISH = words(Language.ENGLISH);
  private static final SearchWords FRENCH = words(Language.FRENCH);

  private static SearchWords words(Language language) {
    return new SearchWords(Messages.load(language));
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      delimiter = ';',
      value = {
        ":oak:; tag:oak",
        ":north_side@2:; tag:north_side@2",
        "plan :oak: todo:any; plan tag:oak todo:any",
        "not :oak: or (:elm:); not tag:oak or (tag:elm)",
        "today; date:today",
        "Tomorrow; date:tomorrow",
        "yesterday; date:yesterday",
        "this week; date:this-week",
        "next   week; date:next-week",
        "last week; date:last-week",
        "this month; date:this-month",
        "next month; date:next-month",
        "last month; date:last-month",
        "this year; date:this-year",
        "next year; date:next-year",
        "last year; date:last-year",
        "plan this week or :oak: today; plan date:this-week or tag:oak date:today",
        // The rest is as it was.
        "`week this`; week this",
        "this; this",
        "this (week); this (week)",
        "this \"week\"; this \"week\"",
        "\"this week\"; \"this week\"",
        "\"today\" \":oak:\"; \"today\" \":oak:\"",
        ":oak; :oak",
        ":oak:elm:; :oak:elm:",
        "::; ::",
        "sched:today tag:\"this week\"; sched:today tag:\"this week\"",
        "prop:Owner=\"next week\"; prop:Owner=\"next week\"",
        "aujourd'hui; aujourd'hui",
      })
  void theyAreFiltersOfTheSearchLanguage(String typed, String query) {
    assertEquals(query, ENGLISH.read(typed).query());
  }

  @ParameterizedTest
  @CsvSource({
    "aujourd’hui, date:today",
    "Aujourd'hui, date:today",
    "demain, date:tomorrow",
    "hier, date:yesterday",
    "cette semaine, date:this-week",
    "semaine prochaine, date:next-week",
    "la semaine prochaine, date:next-week",
    "semaine dernière, date:last-week",
    "la semaine derniere, date:last-week",
    "ce mois-ci, date:this-month",
    "ce mois, date:this-month",
    "le mois prochain, date:next-month",
    "mois dernier, date:last-month",
    "cette année, date:this-year",
    "l’année prochaine, date:next-year",
    "l'an dernier, date:last-year",
    "this week, date:this-week",
    "today, date:today",
    "cette semaine :chêne:, date:this-week tag:chêne",
    "cette table, cette table",
  })
  void thePeriodsHaveTheWordsOfTheInterfaceAndTheEnglishOnes(String typed, String query) {
    assertEquals(query, FRENCH.read(typed).query());
  }

  @ParameterizedTest
  @EnumSource
  void everyWordOfAPeriodIsAQuery(Language language) {
    Messages messages = Messages.load(language);
    for (String period : SearchWords.PERIODS) {
      for (String words : messages.text("search.period." + period).split("\\|")) {
        String query = words(language).read(words).query();
        assertEquals("date:" + period, query);
        assertInstanceOf(ParsedQuery.Valid.class, QueryParser.parse(query, List.of()));
      }
    }
  }

  @Test
  void eachConditionIsAPart() {
    String typed = "not \"old oak\" (:elm: or next week) prop:\"Who is\"=\"A B\" and done \"open";
    List<String> found =
        ENGLISH.read(typed).conditions().stream()
            .map(part -> typed.substring(part.start(), part.end()))
            .toList();
    assertEquals(
        List.of("\"old oak\"", ":elm:", "next week", "prop:\"Who is\"=\"A B\"", "done", "\"open"),
        found);
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      delimiter = ';',
      value = {
        "dat:x; 0; 4",
        "this week dat:x; 10; 4",
        ":oak: next week dead:soon plan; 21; 4",
        ":oak: (today; 6; 1",
        ":oak: and; 9; 0",
        "today); 5; 1",
      })
  void anErrorIsWhereItWasTyped(String typed, int offset, int length) {
    Read read = ENGLISH.read(typed);
    QueryError error =
        assertInstanceOf(ParsedQuery.Invalid.class, QueryParser.parse(read.query(), List.of()))
            .error();
    QueryError shown = read.inTyped(error);
    assertEquals(offset, shown.offset());
    assertEquals(length, shown.length());
    assertEquals(error.kind(), shown.kind());
  }
}
