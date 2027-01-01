package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.SubscriptionWords.Trouble;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.SubscriptionState;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.engine.calendars.SubscriptionState.NeverRead;
import orgami.engine.calendars.SubscriptionState.NoCalendar;
import orgami.engine.calendars.SubscriptionState.NotReached;
import orgami.engine.calendars.SubscriptionState.Read;
import orgami.engine.ical.ReadCalendar;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.PreferencesReader;

/** What is said of the calendars by address. Now is Thursday 29 February 2024, 14:05 in Paris. */
class SubscriptionWordsTest {
  private static final ZoneId ZONE = ZoneId.of("Europe/Paris");
  private static final Instant NOW = at("2024-02-29T14:05");

  private final Messages english = Messages.load(Language.ENGLISH);
  private final Messages french = Messages.load(Language.FRENCH);

  private static Instant at(String local) {
    return LocalDateTime.parse(local).atZone(ZONE).toInstant();
  }

  private static SubscribedCalendar named(String name, SubscriptionState state) {
    return new SubscribedCalendar(
        "0123456789ab", name, Optional.empty(), state, Optional.empty(), false);
  }

  private static SubscribedCalendar ownExport(SubscriptionState state) {
    return new SubscribedCalendar(
        "0123456789ab", "Mine", Optional.empty(), state, Optional.empty(), true);
  }

  private static NotReached failed(Fetch.Kind kind, Optional<Instant> lastSuccess) {
    return new NotReached(NOW.minusSeconds(60), kind, OptionalInt.empty(), lastSuccess);
  }

  private static NotReached refused(int statusClass) {
    return new NotReached(NOW, Fetch.Kind.REFUSED, OptionalInt.of(statusClass), Optional.empty());
  }

  private static Read read(Instant at) {
    return new Read(at, new Counts(12, 1, 0, 0, 0, 0, 0));
  }

  private SubscriptionWords words(Messages messages) {
    return new SubscriptionWords(messages, ZONE, NOW);
  }

  private Trouble trouble(Messages messages, SubscribedCalendar... all) {
    return words(messages).trouble(List.of(all)).orElseThrow();
  }

  // --- The notice --------------------------------------------------------------

  @Test
  void whatHasNotFailedIsNoTroubleHoweverOldItIs() {
    assertEquals(
        Optional.empty(),
        words(english)
            .trouble(
                List.of(
                    named("New", new NeverRead()),
                    named("Weekly", read(NOW.minus(Duration.ofDays(6)))),
                    named("Today", read(NOW)))));
    assertEquals(Optional.empty(), words(english).trouble(List.of()));
  }

  @Test
  void oneThatWasNeverReadIsTroubleAtItsFirstFailure() {
    assertTrue(
        words(english).isInTrouble(named("A", failed(Fetch.Kind.TIMEOUT, Optional.empty()))));
    assertTrue(words(english).isInTrouble(named("A", new NoCalendar(NOW, Optional.empty()))));
  }

  @Test
  void oneThatWasReadIsTroubleAfterADay() {
    Optional<Instant> success = Optional.of(NOW);
    for (SubscriptionState state :
        List.of(failed(Fetch.Kind.TIMEOUT, success), new NoCalendar(NOW, success))) {
      SubscribedCalendar one = named("Team", state);
      assertFalse(new SubscriptionWords(english, ZONE, NOW).isInTrouble(one));
      Instant limit = NOW.plus(Duration.ofDays(1));
      assertFalse(new SubscriptionWords(english, ZONE, limit).isInTrouble(one));
      assertTrue(new SubscriptionWords(english, ZONE, limit.plusMillis(1)).isInTrouble(one));
      // A clock that was put back.
      assertFalse(
          new SubscriptionWords(english, ZONE, NOW.minus(Duration.ofDays(9))).isInTrouble(one));
    }
  }

  @Test
  void threeAreNamedThenTheOthersAreCounted() {
    SubscribedCalendar[] all =
        IntStream.rangeClosed(1, 5)
            .mapToObj(one -> named("C" + one, failed(Fetch.Kind.TIMEOUT, Optional.empty())))
            .toArray(SubscribedCalendar[]::new);
    Trouble three = trouble(english, all[0], named("Fine", read(NOW)), all[1], all[2]);
    assertEquals("3 calendars by address could not be read", three.title());
    assertEquals("C1, C2, C3: there was no answer in time.", three.text());
    assertEquals(
        "C1, C2, C3 and 1 other: there was no answer in time.",
        trouble(english, all[0], all[1], all[2], all[3]).text());
    Trouble five = trouble(french, all);
    assertEquals("5 calendriers par adresse n’ont pas pu être lus", five.title());
    assertEquals("C1, C2, C3 et 2 autres\u00a0: il n’y a pas eu de réponse à temps.", five.text());
    assertEquals(5, five.count());
    assertFalse(five.toString().contains("C1"));
  }

  @Test
  void differentReasonsAreNotTold() {
    SubscribedCalendar[] two = {named("A", refused(4)), named("B", refused(5))};
    assertEquals("A, B: the reasons are not the same for all.", trouble(english, two).text());
    assertEquals(
        "A, B\u00a0: les raisons ne sont pas les mêmes pour tous.", trouble(french, two).text());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          NO_NETWORK | there is no network, or the server was not reached | il n’y a pas de réseau, ou le serveur n’a pas été joint
          TIMEOUT | there was no answer in time | il n’y a pas eu de réponse à temps
          NOT_TRUSTED | the certificate of the server is not trusted | le certificat du serveur n’est pas digne de confiance
          NOT_FOUND | there is nothing at this address | il n’y a rien à cette adresse
          TOO_LARGE | what is there is larger than 20 MB | ce qui s’y trouve dépasse 20\u00a0Mo
          LEFT_HTTPS | the address leads to one that is not encrypted | l’adresse mène à une autre qui n’est pas chiffrée
          TOO_MANY_REDIRECTS | the address leads on to another too many times | l’adresse renvoie trop de fois à une autre
          """)
  void eachReasonHasItsWords(Fetch.Kind kind, String inEnglish, String inFrench) {
    SubscribedCalendar one = named("Team", failed(kind, Optional.empty()));
    assertEquals(Optional.of(inEnglish), words(english).reason(one));
    assertEquals("Team\u00a0: " + inFrench + ".", trouble(french, one).text());
  }

  /** Also one that is added later. */
  @ParameterizedTest
  @EnumSource
  void everyReasonHasWords(Fetch.Kind kind) {
    SubscribedCalendar one = named("Team", failed(kind, Optional.empty()));
    for (Messages messages : List.of(english, french)) {
      assertFalse(words(messages).reason(one).orElseThrow().isBlank());
    }
  }

  @Test
  void aRefusalHasTheClassOfTheAnswer() {
    assertEquals(
        List.of(
            "the address refuses: the server gave an answer that orgami cannot use (3xx)",
            "the address refuses: the server answered that it does not accept the request (4xx)",
            "the address refuses: the server answered that it has a problem of its own (5xx)"),
        Stream.of(3, 4, 5)
            .map(digit -> words(english).reason(named("A", refused(digit))).orElseThrow())
            .toList());
    assertTrue(trouble(french, named("A", refused(4))).text().endsWith("la demande (4xx)."));
  }

  @Test
  void whatIsNoCalendarIsSaid() {
    SubscribedCalendar one = named("Team", new NoCalendar(NOW, Optional.empty()));
    assertEquals("1 calendar by address could not be read", trouble(english, one).title());
    assertEquals("Team: what is there is not a calendar.", trouble(english, one).text());
    assertEquals(
        "Team\u00a0: ce qui s’y trouve n’est pas un calendrier.", trouble(french, one).text());
  }

  /** Its events are still shown, and the user is to know how old they are. */
  @Test
  void aloneItIsSaidSinceWhenItIsNotReached() {
    SubscribedCalendar one =
        named("Team", failed(Fetch.Kind.TIMEOUT, Optional.of(at("2024-02-27T09:12"))));
    assertEquals(
        "Team, not reached since Tue 9:12: there was no answer in time.",
        trouble(english, one).text());
    assertEquals(
        "Team, non joint depuis mar. 9:12\u00a0: il n’y a pas eu de réponse à temps.",
        trouble(french, one).text());
    assertEquals("Team, Team: there was no answer in time.", trouble(english, one, one).text());
  }

  // --- One of them -------------------------------------------------------------

  private void assertStands(String inEnglish, String inFrench, SubscriptionState state) {
    assertEquals(inEnglish, words(english).standing(named("Team", state)));
    assertEquals(inFrench, words(french).standing(named("Team", state)));
  }

  @Test
  void eachStateHasItsFewWords() {
    assertStands("never read", "jamais lu", new NeverRead());
    assertStands("not a calendar", "pas un calendrier", new NoCalendar(NOW, Optional.empty()));
    assertStands(
        "read at 9:12: 12 events, 1 reminder",
        "lu à 9:12\u00a0: 12 événements, 1 rappel",
        read(at("2024-02-29T09:12")));
    assertStands(
        "read Tue 9:12: 12 events, 1 reminder",
        "lu mar. 9:12\u00a0: 12 événements, 1 rappel",
        read(at("2024-02-27T09:12")));
  }

  /** The start of the failures is known for this run only. */
  @Test
  void itIsNotReachedSinceItsLastSuccess() {
    assertStands(
        "not reached since Tue 9:12",
        "non joint depuis mar. 9:12",
        failed(Fetch.Kind.TIMEOUT, Optional.of(at("2024-02-27T09:12"))));
    assertStands(
        "not reached since 14:04",
        "non joint depuis 14:04",
        failed(Fetch.Kind.TIMEOUT, Optional.empty()));
    // A week ago, the day of the week would be that of today.
    assertStands(
        "not reached since 22 Feb 9:12",
        "non joint depuis 22 févr. 9:12",
        failed(Fetch.Kind.TIMEOUT, Optional.of(at("2024-02-22T09:12"))));
  }

  @Test
  void theDatesAreThoseOfThePreferences() {
    DatePreferences dates =
        new PreferencesReader()
            .read("[dates]\nformat = \"iso\"\nclock = \"12h\"\nrelative = false\n")
            .preferences()
            .dates();
    english.setDates(dates);
    assertEquals(
        "not reached since 2024-02-27 9:12 AM",
        words(english)
            .standing(named("A", failed(Fetch.Kind.TIMEOUT, Optional.of(at("2024-02-27T09:12"))))));
  }

  @Test
  void theExportOfOrgamiSaysWhyNothingIsShown() {
    SubscribedCalendar own = ownExport(read(NOW));
    assertTrue(words(english).standing(own).startsWith("This is the calendar that orgami itself"));
    assertTrue(words(french).standing(own).startsWith("C’est le calendrier qu’orgami exporte"));
    assertEquals(Optional.of(words(english).standing(own)), words(english).unread(own));
  }

  @Test
  void whatIsReadHasNothingToSayWhereThereIsNoRoom() {
    assertEquals(Optional.empty(), words(english).unread(named("A", read(NOW))));
    assertEquals(Optional.of("never read"), words(english).unread(named("A", new NeverRead())));
  }

  @Test
  void theSummaryCountsWhatIsShown() {
    byte[] bytes =
        """
        BEGIN:VCALENDAR
        BEGIN:VEVENT
        DTSTART:20240229
        SUMMARY:One
        END:VEVENT
        BEGIN:VTODO
        SUMMARY:Two
        END:VTODO
        END:VCALENDAR
        """
            .getBytes(StandardCharsets.UTF_8);
    Optional<ReadCalendar> calendar = ReadCalendar.of(bytes, ZONE);
    SubscriptionState state = failed(Fetch.Kind.TIMEOUT, Optional.of(NOW));
    List<SubscribedCalendar> all =
        List.of(
            new SubscribedCalendar("a", "A", Optional.empty(), state, calendar, false),
            new SubscribedCalendar("b", "B", Optional.empty(), state, calendar, true));
    assertEquals(
        "2 calendars by address, with 1 event and 1 reminder.", words(english).summary(all));
    assertEquals(
        "2 calendriers par adresse, avec 1 événement et 1 rappel.", words(french).summary(all));
  }
}
