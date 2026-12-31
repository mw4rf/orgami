package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;
import static orgami.app.calendar.SampleTimeline.daily;
import static orgami.app.calendar.SampleTimeline.model;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Theme;
import orgami.engine.preferences.InterfacePreferences;

@ExtendWith(HeadlessFx.class)
class TimelineViewTest extends ShownView<TimelineView> {
  private static final double WIDTH = 700;
  private static final double HEIGHT = 500;
  private static final TimelinePeriod PERIOD = TimelinePeriod.around(MONDAY);

  private final List<RowIntent> intents = new ArrayList<>();
  private final List<TimelinePeriod> asked = new ArrayList<>();

  // --- Help ------------------------------------------------------------------

  private void show(TimelineModel model) {
    show(model, Language.ENGLISH, WIDTH, HEIGHT);
  }

  private void show(TimelineModel model, Language language, double width, double height) {
    show(
        () -> {
          TimelineView list = new TimelineView(Messages.load(language));
          list.setHandler(intents::add);
          list.setOnDaysWanted(asked::add);
          list.show(model);
          return list;
        },
        width,
        height);
  }

  /** Answers as the window will do: in the background, then on the JavaFX thread. */
  private void answerFrom(String text, LocalDate today) {
    on(() ->
        view.setOnDaysWanted(period -> {
          asked.add(period);
          CompletableFuture.supplyAsync(() -> model(text, period, today))
              .thenAccept(ready -> Platform.runLater(() -> view.show(ready)));
        }));
  }

  /** Waits until the last question has its answer, and no other one follows. */
  private void awaitAnswers() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "answered", () -> view.wanted().equals(Optional.of(view.modelProperty().get().period())));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "answered", () -> view.wanted().equals(Optional.of(view.modelProperty().get().period())));
  }

  private <T extends TimelineLine> List<T> lines(Class<T> type) {
    return visible(type).stream()
        .filter(line -> !line.getStyleClass().contains("sticky"))
        .sorted(Comparator.comparingDouble(Node::getLayoutY))
        .toList();
  }

  private List<TimelineEntry> entries() {
    return lines(TimelineEntry.class);
  }

  private TimelineEntry entry(String title) {
    return entries().stream().filter(entry -> title(entry).equals(title)).findFirst().orElseThrow();
  }

  private static String title(TimelineEntry entry) {
    return entry.item().row().plainTitle();
  }

  private TimelineHeading heading(LocalDate day) {
    return lines(TimelineHeading.class).stream()
        .filter(heading -> heading.date().equals(day))
        .findFirst()
        .orElseThrow();
  }

  private TimelineHeading sticky() {
    return HeadlessFx.call(() -> (TimelineHeading) view.lookup(".sticky"));
  }

  private String selected() {
    return HeadlessFx.call(
        () -> view.selectionProperty().get().row().map(EntryRow::plainTitle).orElse("none"));
  }

  private LocalDate day() {
    return HeadlessFx.call(() -> view.selectionProperty().get().day().orElseThrow());
  }

  private ScrollBar bar() {
    return HeadlessFx.call(() -> (ScrollBar) view.lookup(".scroll-bar"));
  }

  private void scrollTo(double value) {
    ScrollBar bar = bar();
    on(() -> bar.setValue(Math.min(value, bar.getMax())));
  }

  private void scroll(double pixels) {
    on(() ->
        Event.fireEvent(
            view,
            new ScrollEvent(
                ScrollEvent.SCROLL,
                0,
                0,
                0,
                0,
                false,
                false,
                false,
                false,
                true,
                false,
                0,
                -pixels,
                0,
                -pixels,
                ScrollEvent.HorizontalTextScrollUnits.NONE,
                0,
                ScrollEvent.VerticalTextScrollUnits.NONE,
                0,
                0,
                null)));
  }

  /** The lines in sight and their place, in short. */
  private List<String> picture() {
    return Stream.concat(
            entries().stream().map(entry -> title(entry) + " " + entry.getLayoutY()),
            lines(TimelineHeading.class).stream()
                .map(heading -> heading.date() + " " + heading.getLayoutY()))
        .toList();
  }

  private TimelineSkin skin() {
    return (TimelineSkin) view.getSkin();
  }

  // --- Lines -----------------------------------------------------------------

  @Test
  void theDaysAreHeadingsOverTheirEntries() {
    LocalDate friday = MONDAY.plusDays(4);
    show(
        model(
            "* whole\n"
                + stamp(MONDAY, "")
                + "\n* TODO timed\n"
                + stamp(MONDAY, "09:00-10:30")
                + "\n* due\nDEADLINE: "
                + stamp(friday, "")
                + "\n",
            PERIOD,
            MONDAY.plusDays(1)));

    assertEquals(
        List.of(MONDAY, MONDAY.plusDays(1), friday),
        lines(TimelineHeading.class).stream().map(TimelineHeading::date).toList());
    assertEquals(
        List.of("timed", "whole", "due"), entries().stream().map(TimelineViewTest::title).toList());
    assertEquals(
        List.of("9:00–10:30", "All day", "Deadline"),
        entries().stream()
            .map(entry -> HeadlessFx.call(() -> (Label) entry.lookup(".timeline-time")).getText())
            .toList());
    assertTrue(states(heading(MONDAY.plusDays(1))).contains("today"));
    assertFalse(states(heading(MONDAY)).contains("today"));
    double y = 0;
    for (TimelineLine line : lines(TimelineLine.class)) {
      assertEquals(y, line.getLayoutY());
      assertEquals(WIDTH, line.getWidth());
      y += line.getHeight();
    }
    // The titles are one under the other, whatever the time.
    assertEquals(
        1,
        entries().stream()
            .map(entry -> bounds(HeadlessFx.call(() -> entry.lookup(".entry-chip"))).getMinX())
            .distinct()
            .count());
    for (TimelineEntry entry : entries()) {
      Node chip = HeadlessFx.call(() -> entry.lookup(".entry-chip"));
      assertEquals(title(entry).equals("due"), states(chip).contains("deadline"));
    }
  }

  @Test
  void aRepeatHasTheSignOfTheOtherViews() {
    show(model("* Choir\n<2026-03-02 Mon 09:00 +2d>\n", PERIOD, MONDAY));

    TimelineEntry date = entries().getFirst();
    TimelineEntry repeat = entries().get(1);
    assertNull(HeadlessFx.call(() -> date.lookup(".chip-repeat")));
    assertTrue(HeadlessFx.call(() -> repeat.lookup(".chip-repeat").isVisible()));
    assertEquals(
        "Choir, Wednesday 4 March 2026, 9:00, repeat of Monday 2 March 2026, demo",
        repeat.getAccessibleText());
  }

  /** The agenda has only a reminder of it: a repeat of a late date, due today. */
  @Test
  void aLateRepeatDueTodayIsThereAsARepeat() {
    LocalDate today = SampleGrid.LATE_TODAY;
    show(model(SampleGrid.LATE, TimelinePeriod.around(today), today));
    // Before today the agenda has the dates themselves, which are scrolled away.
    List<TimelineEntry> entries =
        entries().stream()
            .filter(entry -> entry.item().reason().day().equals(Optional.of(today)))
            .toList();

    // "Book" is late as well, but no repeat of it is due: it is a reminder, and left out.
    assertEquals(
        List.of("Water", "Walk", "Rent", "Shop", "Report"),
        entries.stream().map(TimelineViewTest::title).toList());
    assertEquals(
        List.of("9:00–10:00", "12:00–13:00", "14:00", "All day", "All day"),
        entries.stream()
            .map(entry -> HeadlessFx.call(() -> (Label) entry.lookup(".timeline-time")).getText())
            .toList());
    for (TimelineEntry entry : entries) {
      EntryChip chip = HeadlessFx.call(() -> (EntryChip) entry.lookup(".entry-chip"));
      assertEquals(
          !List.of("Walk", "Shop").contains(title(entry)), states(chip).contains("repeat"));
      assertEquals(title(entry).equals("Rent"), hasDashedFrame(chip));
      if (title(entry).equals("Rent")) {
        assertEquals("deadline", entry.getAccessibleRoleDescription());
        // Also while it is selected.
        click(entry);
        assertTrue(hasDashedFrame(chip));
      }
    }
    Snapshots.save("timeline-late-repeats", scene);
  }

  @Test
  void itOpensAtToday() {
    show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY));

    assertEquals(0, heading(MONDAY).getLayoutY());
    assertEquals(GridCursor.NONE, HeadlessFx.call(() -> view.selectionProperty().get()));
  }

  @Test
  void theHeadingOfTheDayStaysAtTheTop() {
    show(model(daily(PERIOD.first(), 121) + "* x\n" + stamp(MONDAY, ""), PERIOD, MONDAY));
    double heading = heading(MONDAY).getHeight();
    double row = entries().getFirst().getHeight();
    assertFalse(sticky().isVisible());

    scroll(heading);
    assertTrue(sticky().isVisible());
    assertEquals(MONDAY, sticky().date());
    assertEquals(0, sticky().getLayoutY());
    scroll(row + 10);
    // The next day pushes it out.
    assertEquals(row - 10 - heading, sticky().getLayoutY());
    scroll(row);
    assertEquals(MONDAY.plusDays(1), sticky().date());
  }

  @Test
  void aPeriodWithoutAnEntrySaysSo() {
    show(model("* Nothing\n", PERIOD, MONDAY.plusYears(1)));
    Label empty = HeadlessFx.call(() -> (Label) view.lookup(".timeline-empty"));

    assertEquals(List.of(), lines(TimelineLine.class));
    assertTrue(empty.isVisible());
    assertEquals("No entry from Thursday 1 January 2026 to Friday 1 May 2026", empty.getText());
    type(KeyCode.ENTER, KeyCode.PAGE_DOWN);
    assertEquals("none", selected());

    on(() -> view.show(model(daily(MONDAY, 1), PERIOD, MONDAY)));
    assertFalse(empty.isVisible());
  }

  @Test
  void beforeTheFirstModelThereIsNothing() {
    show(
        () -> {
          TimelineView list = new TimelineView(Messages.load(Language.ENGLISH));
          list.setOnDaysWanted(asked::add);
          return list;
        },
        WIDTH,
        HEIGHT);
    type(KeyCode.DOWN, KeyCode.UP, KeyCode.PAGE_DOWN, KeyCode.HOME, KeyCode.END, KeyCode.ENTER);
    scroll(100);

    assertEquals(List.of(), lines(TimelineLine.class));
    assertEquals(List.of(), asked);
    assertEquals("Calendar", HeadlessFx.call(view::getAccessibleText));
    assertEquals(Optional.empty(), HeadlessFx.call(view::wanted));

    on(() -> view.goTo(MONDAY));
    assertEquals(List.of(PERIOD), asked);
    on(() -> view.show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY.minusDays(9))));
    assertEquals(MONDAY, day());
    assertEquals(0, heading(MONDAY).getLayoutY());
  }

  // --- More days -------------------------------------------------------------

  @Test
  void moreDaysAreAskedForNearEachEnd() {
    show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY));
    assertEquals(List.of(), asked);

    scrollTo(HEIGHT + 1);
    assertEquals(List.of(), asked);
    scrollTo(HEIGHT - 1);
    HeadlessFx.awaitLayout(scene);
    TimelinePeriod earlier = new TimelinePeriod(PERIOD.first().minusDays(60), PERIOD.last());
    assertEquals(List.of(earlier), asked);
    // Only once, also at the other end, until the answer comes.
    scrollTo(Double.MAX_VALUE);
    scroll(50);
    assertEquals(List.of(earlier), asked);

    on(() -> view.show(model(daily(earlier.first(), 181), earlier, MONDAY)));
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        List.of(earlier, new TimelinePeriod(earlier.first(), PERIOD.last().plusDays(60))), asked);
  }

  @Test
  void theLinesInSightStayWhenDaysComeAboveThem() {
    String text = daily(PERIOD.first().minusDays(60), 241);
    show(model(text, PERIOD, MONDAY));
    scrollTo(417.4);
    List<String> before = picture();
    int written = HeadlessFx.call(() -> skin().bindings());

    TimelinePeriod wider = new TimelinePeriod(PERIOD.first().minusDays(60), PERIOD.last());
    on(() -> view.show(model(text, wider, MONDAY)));
    assertEquals(before, picture());
    // Nothing was even written again.
    assertEquals(written, HeadlessFx.call(() -> skin().bindings()));

    // Also at the very top, where a list usually stays at its top.
    show(model(text, PERIOD, MONDAY));
    scrollTo(0);
    before = picture();
    on(() -> view.show(model(text, wider, MONDAY)));
    assertEquals(before, picture());
    assertTrue(bar().getValue() > HEIGHT);
  }

  /** Two answers in one pulse. */
  @Test
  void theLinesStayThroughSeveralChangesBeforeALayout() {
    String text = daily(PERIOD.first().minusDays(120), 301);
    show(model(text, PERIOD, MONDAY));
    scrollTo(900);
    List<String> before = picture();
    TimelineModel wide =
        model(text, new TimelinePeriod(PERIOD.first().minusDays(60), PERIOD.last()), MONDAY);
    TimelineModel wider =
        model(text, new TimelinePeriod(PERIOD.first().minusDays(120), PERIOD.last()), MONDAY);

    on(() -> {
      view.show(wide);
      view.show(wider);
    });

    assertEquals(before, picture());
  }

  @Test
  void theUserScrollsAsFarAsThereAreEntries() {
    LocalDate first = MONDAY.minusDays(300);
    String text = daily(first, 400);
    show(model(text, PERIOD, MONDAY));
    answerFrom(text, MONDAY);

    for (int i = 0; i < 60; i++) {
      scroll(-400);
      awaitAnswers();
    }
    assertEquals(first, lines(TimelineHeading.class).getFirst().date());
    assertEquals(0, bar().getValue());
  }

  /** It ends by itself, and goes on when the user does. */
  @Test
  void theDaysWithoutEntriesAreNotAskedForForever() {
    LocalDate old = MONDAY.minusDays(500);
    String text = "* old\n" + stamp(old, "") + "\n* now\n" + stamp(MONDAY, "") + "\n";
    show(model("* Nothing\n", PERIOD, MONDAY));
    answerFrom(text, MONDAY);
    on(() -> view.requestLayout());
    HeadlessFx.awaitLayout(scene);
    int before = asked.size();
    // The first question was asked before anyone could answer.
    on(() -> view.show(model(text, view.wanted().orElseThrow(), MONDAY)));
    awaitAnswers();
    assertEquals(before, asked.size());

    for (int i = 0; i < 3; i++) {
      assertEquals("now", title(entries().getFirst()));
      scroll(-10);
      awaitAnswers();
    }
    // As there was something at last, it has looked further by itself, once.
    assertEquals(before + 4, asked.size());
    assertEquals("old", title(entries().getFirst()));
  }

  /** Every day shown has an entry, also the first and the last one, and there is no other. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void anEmptyEndIsAskedForOnce(boolean atEnd) {
    String text = daily(PERIOD.first(), 121);
    show(model(text, PERIOD, MONDAY));
    on(() ->
        view.setOnDaysWanted(period -> {
          asked.add(period);
          view.show(model(text, period, MONDAY));
        }));
    scrollTo(atEnd ? Double.MAX_VALUE : 0);

    for (int i = 0; i < 10; i++) {
      on(() -> view.requestLayout());
    }
    assertEquals(
        List.of(
            atEnd
                ? new TimelinePeriod(PERIOD.first(), PERIOD.last().plusDays(60))
                : new TimelinePeriod(PERIOD.first().minusDays(60), PERIOD.last())),
        asked);
  }

  @Test
  void aDayThatIsNotThereIsAskedFor() {
    show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY));
    LocalDate far = MONDAY.plusYears(2);

    on(() -> view.goTo(far));
    assertEquals(List.of(TimelinePeriod.around(far)), asked);
    assertEquals(MONDAY, heading(MONDAY).date());
    // The files are read again in the meantime.
    on(() -> view.show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY)));
    assertEquals(0, heading(MONDAY).getLayoutY());
    assertEquals(Optional.of(TimelinePeriod.around(far)), HeadlessFx.call(view::wanted));

    String text = daily(far.minusDays(60), 121);
    on(() -> view.show(model(text, TimelinePeriod.around(far), MONDAY)));
    assertEquals(far, day());
    assertEquals(0, heading(far).getLayoutY());
    assertEquals("none", selected());

    // A day that is left out: the next one.
    on(() -> view.show(model(daily(far.plusDays(3), 50), TimelinePeriod.around(far), MONDAY)));
    on(() -> view.goTo(far));
    assertEquals(far.plusDays(3), day());
    assertEquals(1, asked.stream().filter(TimelinePeriod.around(far)::equals).count());
  }

  // --- Keyboard --------------------------------------------------------------

  @Test
  void theArrowsGoFromEntryToEntry() {
    show(
        model(
            daily(MONDAY.minusDays(1), 1)
                + "* a\n"
                + stamp(MONDAY.plusDays(1), "08:00")
                + "\n* b\n"
                + stamp(MONDAY.plusDays(1), "09:00")
                + "\n",
            PERIOD,
            MONDAY));

    // Today has no entry, and is a line of its own.
    type(KeyCode.DOWN);
    assertEquals(MONDAY, day());
    assertEquals("none", selected());
    type(KeyCode.DOWN);
    assertEquals("a", selected());
    assertTrue(states(entry("a")).contains("selected"));
    type(KeyCode.DOWN);
    assertEquals("b", selected());
    type(KeyCode.DOWN);
    assertEquals("b", selected());
    type(KeyCode.UP, KeyCode.UP);
    assertEquals(MONDAY, day());
    assertTrue(states(heading(MONDAY)).contains("cursor"));
    type(KeyCode.UP);
    assertEquals("e2026-03-01", selected());

    type(KeyCode.ENTER);
    assertEquals(
        List.of("e2026-03-01"),
        intents.stream().map(intent -> ((RowIntent.Open) intent).row().plainTitle()).toList());
  }

  @Test
  void theLineOfTheCursorIsInSight() {
    show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY));
    for (int i = 0; i < 30; i++) {
      type(KeyCode.DOWN);
      assertCursorInSight();
    }
    for (int i = 0; i < 40; i++) {
      type(KeyCode.UP);
      assertCursorInSight();
    }
    assertEquals(MONDAY.minusDays(11), day());
  }

  private void assertCursorInSight() {
    TimelineEntry entry = entry(selected());
    Bounds at = bounds(entry);
    assertTrue(at.getMinY() >= heading(entry).getHeight(), "under the heading");
    assertTrue(at.getMaxY() <= HEIGHT, "over the bottom");
  }

  /** The heading of a day is seen with its first entry. */
  private TimelineHeading heading(TimelineEntry entry) {
    return heading(entry.item().reason().day().orElseThrow());
  }

  @Test
  void pageKeysGoByPageAndAskAtTheEnd() {
    show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY));
    type(KeyCode.DOWN);
    assertEquals(MONDAY, day());
    type(KeyCode.PAGE_DOWN);
    long page = day().toEpochDay() - MONDAY.toEpochDay();
    double lines = HEIGHT / (heading(day()).getHeight() + entries().getFirst().getHeight());
    assertTrue(page > lines - 3 && page <= lines, page + " days of " + lines);
    type(KeyCode.PAGE_UP);
    assertEquals(MONDAY, day());

    for (int i = 0; i < 20; i++) {
      type(KeyCode.PAGE_DOWN);
    }
    assertEquals(PERIOD.last(), day());
    assertEquals(List.of(new TimelinePeriod(PERIOD.first(), PERIOD.last().plusDays(60))), asked);
  }

  @Test
  void homeAndEndGoToTodayAndThenToTheEnds() {
    show(model(daily(PERIOD.first(), 121), PERIOD, MONDAY));
    on(() -> view.goTo(MONDAY.plusDays(20)));

    type(KeyCode.HOME);
    assertEquals(MONDAY, day());
    assertEquals("none", selected());
    assertEquals(0, heading(MONDAY).getLayoutY());
    type(KeyCode.HOME);
    assertEquals(PERIOD.first(), day());
    type(KeyCode.END);
    assertEquals(MONDAY, day());
    type(KeyCode.END);
    assertEquals(PERIOD.last(), day());
    HeadlessFx.typeShortcut(KeyCode.HOME);
    HeadlessFx.awaitLayout(scene);
    assertEquals(PERIOD.first(), day());
    HeadlessFx.typeShortcut(KeyCode.END);
    HeadlessFx.awaitLayout(scene);
    assertEquals(PERIOD.last(), day());
  }

  // --- Pointer ---------------------------------------------------------------

  @Test
  void aClickSelectsAndADoubleClickOpens() {
    show(model(daily(MONDAY, 3), PERIOD, MONDAY));
    TimelineEntry entry = entries().get(1);
    click(entry);
    assertEquals("e2026-03-03", selected());
    assertTrue(states(entry).contains("selected"));
    assertEquals(List.of(), intents);

    HeadlessFx.run(() -> {
      Bounds at = entry.localToScreen(entry.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      robot.mouseClick(MouseButton.PRIMARY);
    });
    assertEquals(1, intents.size());

    click(heading(MONDAY));
    assertEquals(MONDAY, day());
    assertEquals("none", selected());
  }

  // --- Another model ---------------------------------------------------------

  @Test
  void anEntryIsSelectedFromOutside() {
    show(
        model(
            daily(PERIOD.first(), 121)
                + "* Swim\n<2026-01-05 Mon 07:00 +1w>\n* Past\n<2026-01-02 Fri>\n",
            PERIOD,
            MONDAY.plusDays(2)));

    on(() -> assertTrue(view.select(row -> row.plainTitle().equals("Swim"))));
    assertEquals(MONDAY.plusDays(7), day());
    on(() -> assertTrue(view.select(row -> row.plainTitle().equals("Past"))));
    assertEquals("Past", selected());
    assertTrue(states(entry("Past")).contains("selected"));
    assertFalse(HeadlessFx.call(() -> view.select(row -> false)));
    assertEquals("Past", selected());
  }

  @Test
  void theSelectionAndThePlaceStayWhenTheFilesChange(@TempDir Path directory) {
    try (TestWorkspace files = new TestWorkspace(directory)) {
      files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
      Path file = files.write("a.org", daily(PERIOD.first(), 121));
      Session session = files.open();
      TimelineModel first = evaluate(HeadlessFx.call(() -> session.stateProperty().get()));
      show(first);
      on(() -> view.goTo(MONDAY));
      on(() -> view.select(row -> row.plainTitle().equals("e2026-03-04")));
      double place = entry("e2026-03-04").getLayoutY();

      // An entry far above and the selected one move.
      files.edit(file, "<2026-01-01 Thu 09:00>", "<2026-04-01 Wed 09:00>");
      TimelineModel second = evaluate(files.refresh(session, file));
      on(() -> view.show(second, matches(first, session)));
      assertEquals("e2026-03-04", selected());
      assertEquals(place, entry("e2026-03-04").getLayoutY());

      files.edit(file, "<2026-03-04 Wed 09:00>", "<2026-03-06 Fri 11:00>");
      TimelineModel third = evaluate(files.refresh(session, file));
      on(() -> view.show(third, matches(second, session)));
      assertEquals("e2026-03-04", selected());
      assertEquals(MONDAY.plusDays(4), day());
      assertEquals(0, heading(MONDAY).getLayoutY());

      files.edit(file, "* e2026-03-04\n<2026-03-06 Fri 11:00>\n", "");
      TimelineModel fourth = evaluate(files.refresh(session, file));
      on(() -> view.show(fourth, matches(third, session)));
      assertEquals("none", selected());
      assertEquals(MONDAY.plusDays(4), day());
    }
  }

  private static EntryMatches matches(TimelineModel before, Session session) {
    return CompletableFuture.supplyAsync(() ->
            EntryMatches.between(
                before.rows(), session.stateProperty().get().content().listedFiles()))
        .join();
  }

  private static TimelineModel evaluate(SessionState state) {
    return SampleTimeline.evaluate(
        TimelineRequest.of(PERIOD, Filter.NONE, state), Language.ENGLISH);
  }

  // --- Many entries ------------------------------------------------------------

  /** Durations are printed for the report; a busy machine must not fail the test. */
  @Test
  void theNodesAreThoseOfTheLinesInSight() {
    TimelinePeriod period = new TimelinePeriod(MONDAY, MONDAY.plusDays(41));
    LocalDate today = MONDAY.plusDays(20);
    TimelineModel model = model(SampleMonth.entries(500, MONDAY), period, today);
    TimelineModel same = model(SampleMonth.entries(500, MONDAY), period, today);
    assertEquals(500, model.days().stream().mapToInt(day -> day.items().size()).sum());
    show(model);

    ScrollBar bar = bar();
    PulseRecorder.Work days =
        PulseRecorder.record(
            scene, 60, 300, pulse -> view.goTo(MONDAY.plusDays((pulse * 11) % 42)));
    PulseRecorder.Work pages =
        PulseRecorder.record(
            scene, 60, 300, pulse -> bar.setValue(pulse * HEIGHT % (bar.getMax() - HEIGHT)));
    int before = HeadlessFx.call(() -> skin().bindings());
    scrollTo(2000);
    int written = HeadlessFx.call(() -> skin().bindings());
    PulseRecorder.Work reload =
        PulseRecorder.record(scene, 20, 100, pulse -> view.show(pulse % 2 == 0 ? same : model));
    assertTrue(written > before);
    assertEquals(written, HeadlessFx.call(() -> skin().bindings()));
    int lines = visible(TimelineLine.class).size();
    long nodes = nodes();

    System.out.println("TimelineView: 500 entries, another day per pulse: " + days);
    System.out.println("TimelineView: 500 entries, a page per pulse: " + pages);
    System.out.println("TimelineView: 500 entries, same days read again per pulse: " + reload);
    System.out.println("TimelineView: " + lines + " lines, " + nodes + " nodes");

    show(model(SampleMonth.entries(5000, MONDAY), period, today));
    ScrollBar longer = bar();
    PulseRecorder.Work many =
        PulseRecorder.record(
            scene, 60, 300, pulse -> longer.setValue(pulse * HEIGHT % (longer.getMax() - HEIGHT)));
    System.out.println("TimelineView: 5000 entries, a page per pulse: " + many);
    // With longer days there are fewer headings in sight, and up to two entries more.
    TimelineEntry first = entries().getFirst();
    long entry = HeadlessFx.call(() -> all(first).count());
    assertTrue(nodes() <= nodes + 2 * entry, nodes() + " nodes, not " + nodes);
    // Those that are hidden wait for another line, and are not more and more.
    long made = HeadlessFx.call(() -> all(view).filter(TimelineLine.class::isInstance).count());
    assertTrue(made <= lines + 10, made + " lines made, not " + lines);
    assertTrue(lines <= HEIGHT / entries().getFirst().getHeight() + 3, lines + " lines");
  }

  // --- Screen readers and logs ---------------------------------------------------

  @Test
  void aScreenReaderFindsTheHeadingsAndTheEntries() {
    show(model("* TODO [#A] due :tag:\nDEADLINE: " + stamp(MONDAY, "") + "\n", PERIOD, MONDAY));

    HeadlessFx.run(() -> {
      assertEquals(AccessibleRole.LIST_VIEW, view.getAccessibleRole());
      assertEquals(
          "Calendar, Thursday 1 January 2026 to Friday 1 May 2026", view.getAccessibleText());
      assertFalse(view.getAccessibleHelp().isEmpty());
      assertEquals(2, view.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT));
      Node heading = item(0);
      assertEquals("heading", heading.getAccessibleRoleDescription());
      assertEquals("Today, Monday 2 March 2026, 1 entry", heading.getAccessibleText());
      Node line = item(1);
      assertEquals(AccessibleRole.LIST_ITEM, line.getAccessibleRole());
      assertEquals("deadline", line.getAccessibleRoleDescription());
      assertEquals(
          "TODO, A, due, deadline, Monday 2 March 2026, tag, demo", line.getAccessibleText());
      assertEquals(1, line.queryAccessibleAttribute(AccessibleAttribute.INDEX));
      assertNull(item(2));
      assertNull(view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM));
    });
    type(KeyCode.DOWN);
    HeadlessFx.run(() -> {
      assertEquals(item(1), view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM));
      assertEquals(
          List.of(item(1)), view.queryAccessibleAttribute(AccessibleAttribute.SELECTED_ITEMS));
      assertEquals(true, item(1).queryAccessibleAttribute(AccessibleAttribute.SELECTED));
    });
  }

  private Node item(int index) {
    return (Node) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, index);
  }

  @Test
  void noDescriptionOfANodeHasTextOfAnEntry() {
    show(model("* TODO Secretword :secrettag:\n" + stamp(MONDAY, "09:00") + "\n", PERIOD, MONDAY));
    click(entries().getFirst());

    List<String> texts =
        HeadlessFx.call(() ->
            Stream.concat(
                    // JavaFX puts a Text in each label, and describes it with its content.
                    all(view).filter(node -> !(node instanceof Text)).map(Node::toString),
                    Stream.of(
                        view.selectionProperty().get().toString(),
                        view.modelProperty().get().toString()))
                .toList());

    assertTrue(texts.size() > 10, texts.size() + " nodes");
    assertTrue(texts.stream().noneMatch(text -> text.toLowerCase(Locale.ROOT).contains("secret")));
  }

  /** The colours are the tokens of orgami.css, which have both appearances. */
  @Test
  void theStylesheetNamesNoColor() {
    String css =
        TestWorkspace.resource("/orgami/app/theme/timeline.css").replaceAll("(?s)/\\*.*?\\*/", "");

    assertTrue(css.contains(".timeline"));
    assertFalse(css.matches("(?s).*(#[0-9a-fA-F]{3}|rgba?\\(|hsba?\\(|white|black).*"));
  }

  // --- Images for the review -----------------------------------------------------

  @Test
  void snapshots() {
    for (Language language : Language.values()) {
      String name = "timeline-" + language.name().toLowerCase(Locale.ROOT);
      TimelineModel demo =
          SampleTimeline.demo(TimelinePeriod.around(SampleGrid.DEMO_TODAY), language);
      show(demo, language, 760, 640);
      Snapshots.save(name, scene);
      show(demo, language, 360, 600);
      Snapshots.save(name + "-narrow", scene);
    }
  }

  @Test
  void snapshotsOfManyEntries() {
    show(
        model(
            SampleMonth.entries(500, MONDAY) + "* Choir\n<2026-03-02 Mon 09:00-10:30 +2d>\n",
            PERIOD,
            MONDAY));
    scroll(300);
    HeadlessFx.run(() -> {
      TextField field = new TextField();
      field.setManaged(false);
      ((StackPane) scene.getRoot()).getChildren().addFirst(field);
      field.requestFocus();
    });
    type(KeyCode.TAB, KeyCode.DOWN, KeyCode.DOWN);
    assertTrue(HeadlessFx.call(view::isFocusVisible));
    Snapshots.save("timeline-focus-entry", scene);
    on(() -> view.goTo(MONDAY.plusDays(2)));
    on(() -> Theme.apply(scene, compact()));
    Snapshots.save("timeline-focus-day-compact", scene);
  }

  private static InterfacePreferences compact() {
    InterfacePreferences standard = TestWorkspace.PANES;
    return new InterfacePreferences(
        standard.theme(),
        standard.userStylesheet(),
        standard.language(),
        InterfacePreferences.Density.COMPACT,
        standard.palette(),
        standard.layout(),
        standard.fontScale(),
        standard.menuBarItem(),
        standard.notifications(),
        standard.globalCaptureShortcut(),
        standard.sidebar(),
        standard.strip());
  }
}
