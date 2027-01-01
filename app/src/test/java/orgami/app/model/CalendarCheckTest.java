package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.CalendarCheck.Group;
import orgami.app.model.CalendarCheck.Line;
import orgami.app.model.CalendarCheck.Mark;
import orgami.app.model.CalendarCheck.Part;
import orgami.app.model.CalendarCheck.Progress;
import orgami.app.model.CalendarCheck.Said;
import orgami.app.model.CalendarCheck.Step;
import orgami.app.platform.FileCalendar.Fault;
import orgami.app.platform.FileCalendar.Finding;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemVersions;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.SubscriptionState;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.store.LogValue;

/** The lines of a check in each outcome, and what they read. */
class CalendarCheckTest {
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final Instant AT = Instant.parse("2024-02-29T13:05:00Z");
  private static final Duration TOOK = Duration.ofMillis(1_240);
  private static final Counts GOOD = new Counts(12, 1, 0, 0, 0, 0, 0);
  private static final Counts STRANGE = new Counts(12, 4, 1, 2, 3, 4, 5);
  private static final LogValue THROWN =
      LogValue.type(new IOException("Zqx", new IllegalStateException("Zqx")));

  private final CalendarCheckWords english =
      new CalendarCheckWords(Messages.load(Language.ENGLISH), PARIS);
  private final CalendarCheckWords french =
      new CalendarCheckWords(Messages.load(Language.FRENCH), PARIS);

  private String read(Line line) {
    return line.mark() + " " + english.title(line) + ": " + english.sentence(line);
  }

  private static SubscribedCalendar subscription(SubscriptionState state, boolean own) {
    return new SubscribedCalendar(
        "0123456789ab", "Zqx team", Optional.of("zqx"), state, Optional.empty(), own);
  }

  private static Finding fine(Counts counts) {
    return new Finding(Optional.empty(), false, Optional.of(counts));
  }

  private static Finding fault(Fault fault) {
    return new Finding(Optional.of(fault), false, Optional.empty());
  }

  // --- The system --------------------------------------------------------------

  @Test
  void aSourceIsOnOrOff() {
    assertEquals("PASSED In the preferences: on", read(CalendarCheckLines.source(true, false)));
    assertEquals("NOT_RUN In the preferences: off", read(CalendarCheckLines.source(false, false)));
    assertEquals(
        "NOT_RUN In the preferences: on, but the dry run of the preferences keeps it from being"
            + " read",
        read(CalendarCheckLines.source(false, true)));
    assertEquals("PASSED Packaged application: yes", read(CalendarCheckLines.packaged(true)));
    assertEquals(
        "FAILED Packaged application: no: a development run of orgami cannot ask macOS",
        read(CalendarCheckLines.packaged(false)));
  }

  @ParameterizedTest
  @CsvSource({
    "ALLOWED, PASSED, PASSED, allowed",
    "REFUSED, PASSED, FAILED, 'refused, by the user or by whoever manages this computer'",
    "NOT_ASKED, PASSED, FAILED, never asked",
    "NOT_AVAILABLE, NOT_RUN, FAILED, 'not available on this system, or to this version of orgami'",
    "FAILED, NOT_RUN, FAILED,"
        + " 'failed: orgami could not note that it would try, and so called nothing of the system'",
    "ENDED_THE_APPLICATION, NOT_RUN, FAILED,"
        + " 'the system ended orgami the last time it was called, and is left alone'",
    "OFF, NOT_RUN, NOT_RUN, not run"
  })
  void eachStateHasItsSentence(State state, Mark names, Mark mark, String sentence) {
    assertEquals(names, CalendarCheckLines.names(state, OptionalInt.empty()).mark());
    assertEquals(
        mark + " Permission: " + sentence,
        read(CalendarCheckLines.permission(state, Optional.empty())));
  }

  @Test
  void aFailureIsSaidByItsClassesOnly() {
    assertEquals(
        "FAILED Permission: failed (java.io.IOException < java.lang.IllegalStateException)",
        read(CalendarCheckLines.permission(State.FAILED, Optional.of(THROWN))));
    assertEquals(
        "FAILED Reminders: the reading failed after 1,240\u00a0ms"
            + " (java.io.IOException < java.lang.IllegalStateException)",
        read(CalendarCheckLines.notRead(Step.REMINDERS, THROWN, TOOK)));
  }

  @Test
  void namesAreSaidByTheirNumber() {
    assertEquals(
        "FAILED Names of the system: the system does not know name 204",
        read(CalendarCheckLines.names(State.NOT_AVAILABLE, OptionalInt.of(204))));
    assertEquals(
        "PASSED Names without an answer: none", read(CalendarCheckLines.unanswered(Map.of())));
    assertEquals(
        "FAILED Names without an answer: name 204: 1 time, name 302: 1,500 times",
        read(CalendarCheckLines.unanswered(Map.of(302, 1_500L, 204, 1L))));
  }

  @Test
  void whatWasCountedHasItsNumbers() {
    assertEquals(
        "PASSED Calendars: 3 calendars, in 1 account",
        read(CalendarCheckLines.listed(Step.CALENDARS, 3, 1)));
    assertEquals(
        "PASSED Lists: 0 lists, in 0 accounts", read(CalendarCheckLines.listed(Step.LISTS, 0, 0)));
    assertEquals(
        "FAILED Calendars: they could not be read",
        read(CalendarCheckLines.notListed(Step.CALENDARS)));
    assertEquals(
        "PASSED Events of 30 days from today: 41 events, read in 1,240\u00a0ms",
        read(CalendarCheckLines.events(41, TOOK)));
    assertEquals(
        "PASSED Reminders: not done: 7; done in the last seven days: 2; not done and without a"
            + " date: 3; read in 1,240\u00a0ms",
        read(CalendarCheckLines.reminders(7, 2, 3, TOOK)));
  }

  @Test
  void theStepsComeOneAfterTheOther() {
    Progress progress = new Progress(List.of(Step.SWITCH, Step.PACKAGED, Step.NAMES));
    assertEquals(List.of(Mark.RUNNING), marks(progress.lines(Optional.empty())));
    progress.say(CalendarCheckLines.source(true, false));
    assertEquals(List.of(Mark.PASSED, Mark.RUNNING), marks(progress.lines(Optional.empty())));
    Line wrong = CalendarCheckLines.names(State.ALLOWED, OptionalInt.empty());
    assertThrows(IllegalStateException.class, () -> progress.say(wrong));

    List<Line> late = progress.lines(Optional.of(Duration.ofSeconds(90)));
    assertEquals(List.of(Mark.PASSED, Mark.FAILED, Mark.NOT_RUN), marks(late));
    assertEquals("FAILED Packaged application: no answer yet after 90 seconds", read(late.get(1)));
    assertFalse(progress.isOver());

    progress.stop();
    assertTrue(progress.isOver());
    assertEquals(
        List.of(Mark.PASSED, Mark.NOT_RUN, Mark.NOT_RUN), marks(progress.lines(Optional.empty())));
  }

  private static List<Mark> marks(List<Line> lines) {
    return lines.stream().map(Line::mark).toList();
  }

  // --- Files -------------------------------------------------------------------

  @Test
  void eachFileHasItsNumberAndItsCounts() {
    List<Line> lines =
        CalendarCheckLines.files(
            List.of(
                fine(GOOD),
                fault(Fault.MISSING),
                fault(Fault.UNREADABLE),
                fault(Fault.TOO_LARGE),
                fault(Fault.NOT_A_CALENDAR),
                fine(STRANGE),
                new Finding(Optional.empty(), true, Optional.empty())));
    assertEquals(
        List.of(
            "FAILED Files: 3 files read; not read: 4",
            "PASSED File 1: 12 events, 1 reminder; everything understood",
            "FAILED File 2: there is no such file or folder",
            "FAILED File 3: it cannot be read",
            "FAILED File 4: it is larger than 20 MB",
            "FAILED File 5: it is not a whole iCalendar file",
            "PASSED File 6: 12 events, 4 reminders; not understood: time zones 1, rules of"
                + " repetition 2, events without a readable date 3, reminders without a readable"
                + " date 4, reminders that repeat 5",
            "PASSED File 7: the export of orgami itself, of which nothing is shown"),
        lines.stream().map(this::read).toList());
  }

  @Test
  void aFolderOfManyFilesHasALineForThoseInTrouble() {
    List<Finding> files = new ArrayList<>(Collections.nCopies(500, fine(GOOD)));
    files.set(399, fault(Fault.UNREADABLE));
    List<Line> lines = CalendarCheckLines.files(files);
    assertEquals(CalendarCheckLines.FILES + 2, lines.size());
    assertEquals("FAILED File 400: it cannot be read", read(lines.get(CalendarCheckLines.FILES)));
    assertEquals(
        "PASSED Other files: 480 files: 5,760 events, 480 reminders; everything understood",
        read(lines.getLast()));
  }

  // --- Addresses ---------------------------------------------------------------

  @Test
  void eachSubscriptionHasItsNumberAndItsState() {
    Optional<Instant> success = Optional.of(AT);
    assertEquals(
        "PASSED Subscription 2: read 29 Feb 2024 14:05: 12 events, 1 reminder; everything"
            + " understood",
        read(
            CalendarCheckLines.subscription(
                2, subscription(new SubscriptionState.Read(AT, GOOD), false))));
    assertEquals(
        "PASSED Subscription 1: the export of orgami itself, of which nothing is shown",
        read(
            CalendarCheckLines.subscription(
                1, subscription(new SubscriptionState.Read(AT, GOOD), true))));
    assertEquals(
        "FAILED Subscription 1: never read",
        read(
            CalendarCheckLines.subscription(
                1, subscription(new SubscriptionState.NeverRead(), false))));
    assertEquals(
        "FAILED Subscription 1: what is there is not a calendar",
        read(
            CalendarCheckLines.subscription(
                1, subscription(new SubscriptionState.NoCalendar(AT, success), false))));
    assertEquals(
        "FAILED Subscription 1: no answer yet after 30 seconds",
        read(CalendarCheckLines.noAnswer(1, Duration.ofSeconds(30))));
    assertEquals("FAILED Addresses: 0 subscriptions", read(CalendarCheckLines.subscriptions(0)));
    assertEquals(
        "FAILED Copies on the disk: 1 copy could not be read", read(CalendarCheckLines.copies(1)));
    assertEquals(
        "PASSED Copies on the disk: none was unreadable", read(CalendarCheckLines.copies(0)));
  }

  /** For each way to fail; the words name nothing. */
  @ParameterizedTest
  @EnumSource(value = Fetch.Kind.class, mode = EnumSource.Mode.EXCLUDE, names = "NOT_A_CALENDAR")
  void whyAnAddressIsNotReached(Fetch.Kind kind) {
    OptionalInt status = kind == Fetch.Kind.REFUSED ? OptionalInt.of(4) : OptionalInt.empty();
    Line line =
        CalendarCheckLines.subscription(
            1,
            subscription(
                new SubscriptionState.NotReached(
                    AT.plusSeconds(600), kind, status, Optional.of(AT)),
                false));
    String said = read(line);
    assertTrue(said.startsWith("FAILED Subscription 1: not reached since 29 Feb 2024 14:05: "));
    assertFalse(said.toLowerCase(Locale.ROOT).contains("zqx"), said);
  }

  // --- What is shown -----------------------------------------------------------

  @Test
  void whatIsShownOnce() {
    assertEquals(
        List.of(
            "PASSED Shown once for several calendars: 3 items",
            "PASSED Show once what several calendars hold: on",
            "PASSED Show Other Calendars: on"),
        CalendarCheckLines.shown(true, 3, true, true).stream().map(this::read).toList());
    for (List<Line> lines :
        List.of(
            CalendarCheckLines.shown(false, 0, true, true),
            CalendarCheckLines.shown(true, 0, false, true),
            CalendarCheckLines.shown(true, 0, true, false))) {
      assertEquals(Mark.NOT_RUN, lines.getFirst().mark());
    }
    assertEquals(
        "PASSED Show Other Calendars: off",
        read(CalendarCheckLines.shown(true, 0, true, false).getLast()));
  }

  // --- The words ---------------------------------------------------------------

  /** Those of the keys that are made from a name; the two bundles have the same. */
  @Test
  void everyPartStepMarkAndSentenceHasItsWords() {
    for (CalendarCheckWords words : List.of(english, french)) {
      for (Part part : Part.values()) {
        assertFalse(words.title(part).isBlank());
      }
      for (Mark mark : Mark.values()) {
        assertFalse(words.mark(mark).isBlank());
      }
      for (Step step : Step.values()) {
        assertFalse(
            words
                .title(new Line(step, OptionalInt.of(3), Mark.PASSED, Said.ON, List.of()))
                .isBlank());
      }
    }
    for (Language language : Language.values()) {
      Messages messages = Messages.load(language);
      for (Said said : Said.values()) {
        String key = "calendar.check.said." + name(said);
        assertTrue(messages.find(key).isPresent(), key);
      }
      for (CalendarCheck.Noun noun : CalendarCheck.Noun.values()) {
        assertFalse(messages.count("calendar.check.count." + name(noun), 2).isBlank());
      }
    }
  }

  private static String name(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  @Test
  void theReportHasAMarkForEachLine() {
    List<Line> files = new ArrayList<>(List.of(CalendarCheckLines.source(true, false)));
    files.addAll(CalendarCheckLines.files(List.of(fine(GOOD), fault(Fault.MISSING))));
    CalendarCheck check =
        new CalendarCheck(
            List.of(
                new Group(Part.FILES, files),
                new Group(Part.SHOWN, CalendarCheckLines.shown(false, 0, true, true))),
            Optional.of(AT));
    assertEquals(
        """
        orgami 1.2.3, Mac OS X 27.0 aarch64, 2024-02-29 14:05

        Calendar files
        [ok] In the preferences: on
        [failed] Files: 1 file read; not read: 1
        [ok] File 1: 12 events, 1 reminder; everything understood
        [failed] File 2: there is no such file or folder

        What is shown
        [not run] Shown once for several calendars
        [ok] Show once what several calendars hold: on
        [ok] Show Other Calendars: on
        """,
        CalendarCheckWords.report(
            check, new SystemVersions("1.2.3", "25", "25", "Mac OS X 27.0 aarch64"), PARIS));
  }

  @Test
  void theLogHasCodesAndCounts() {
    assertEquals(
        "SWITCH PASSED ON, UNANSWERED FAILED UNANSWERED 204 3, FILE 1 FAILED FAULT MISSING,"
            + " SUBSCRIPTION 2 FAILED NOT_REACHED REFUSED 5",
        new Group(
                Part.FILES,
                List.of(
                    CalendarCheckLines.source(true, false),
                    CalendarCheckLines.unanswered(Map.of(204, 3L)),
                    CalendarCheckLines.files(List.of(fault(Fault.MISSING))).getLast(),
                    CalendarCheckLines.subscription(
                        2,
                        subscription(
                            new SubscriptionState.NotReached(
                                AT, Fetch.Kind.REFUSED, OptionalInt.of(5), Optional.empty()),
                            false))))
            .logged()
            .toString());
    assertEquals(List.of(), CalendarCheck.NONE.lines());
    assertFalse(CalendarCheck.NONE.isRunning() || CalendarCheck.NONE.hasEnded());
  }
}
