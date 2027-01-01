package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.stamp;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.calendar.Period.Kind;
import orgami.app.controls.ReminderMark;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DayReminders;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.RowIntent;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.Session;
import orgami.app.testing.FakeEventSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;
import orgami.engine.operations.When;

/** The reminders of the system in every view of the calendar page (plan/UI.md §16). */
@ExtendWith(HeadlessFx.class)
class SystemRemindersTest {
  /** A Wednesday. */
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);

  private static final DayReminders.Rule WITH_DONE = new DayReminders.Rule(true, 30);

  private static final CalendarChanges CHANGES =
      new CalendarChanges() {
        @Override
        public Optional<String> obstacle(SelectedEntry entry) {
          return Optional.empty();
        }

        @Override
        public void submit(Change change, Consumer<Result> done) {
          done.accept(new Result.Nothing());
        }
      };

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private final FakeEventSource source = new FakeEventSource();
  private final List<RowIntent> intents = new ArrayList<>();
  private final AtomicReference<When> created = new AtomicReference<>();
  private CalendarPage page;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  private void open(Language language, String text) {
    files.write("a.org", text);
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    session = files.open();
    HeadlessFx.run(() -> {
      page =
          new CalendarPage(
              TestWorkspace.background(),
              Messages.load(language),
              TODAY,
              () -> TODAY.atTime(10, 50),
              CHANGES,
              intents::add);
      page.setEvents(source);
      page.setReminderRule(WITH_DONE);
      page.setOnCreate(created::set);
      page.setOnPeriod(this::refresh);
    });
    scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(page.node())), 980, 720);
  }

  private void refresh() {
    page.show(Filter.NONE, session.stateProperty().get(), false);
  }

  private void show(Kind kind, boolean byLines) {
    HeadlessFx.run(() -> {
      page.setByLines(byLines);
      page.go(kind, TODAY);
      refresh();
    });
    await();
    HeadlessFx.run(page::requestFocus);
    HeadlessFx.awaitLayout(scene);
  }

  private void await() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "calendar", () -> page.statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private List<EntryChip> chips() {
    return HeadlessFx.call(() ->
        ShownView.all(page.node())
            .filter(EntryChip.class::isInstance)
            .map(EntryChip.class::cast)
            .filter(chip -> chip.isVisible() && chip.getParent().isVisible())
            .toList());
  }

  private EntryChip chip(String title) {
    return chips().stream()
        .filter(chip -> chip.item().title().equals(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no chip"));
  }

  private static Bounds bounds(Node node) {
    return HeadlessFx.call(() -> node.localToScene(node.getLayoutBounds()));
  }

  private void fire(Node node, EventType<MouseEvent> type, Point2D at) {
    HeadlessFx.run(() -> {
      Point2D screen = scene.getRoot().localToScreen(at);
      boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
      Event.fireEvent(
          node,
          new MouseEvent(
              type,
              at.getX(),
              at.getY(),
              screen.getX(),
              screen.getY(),
              MouseButton.PRIMARY,
              1,
              false,
              false,
              false,
              false,
              down,
              false,
              false,
              true,
              false,
              type == MouseEvent.MOUSE_PRESSED,
              new PickResult(node, at.getX(), at.getY())));
    });
    HeadlessFx.awaitLayout(scene);
  }

  private SystemReminder sample() {
    return SystemReminder.at("Call the plumber", TODAY.atTime(14, 0), "House")
        .withColor(Optional.of("#cc73e1"));
  }

  // --- What they are, in each view -------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"day", "week", "lines", "month", "list"})
  void aClickAndEnterShowItAndNoCommandHasIt(String view) {
    source.with(sample());
    open(Language.ENGLISH, entry("Walk", TODAY, "09:00-10:00"));
    show(kind(view), view.equals("lines"));

    EntryChip chip = chip("Call the plumber");
    assertTrue(ShownView.states(chip).contains("reminder"));
    assertTrue(HeadlessFx.call(() -> chip.lookup(".reminder-mark").isVisible()));
    HeadlessFx.click(chip);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(new RowIntent.ShowReminder(sample())), intents);
    assertEquals(List.of(), HeadlessFx.call(page::selectedRows));
    assertEquals("", HeadlessFx.call(page::selectedTime));

    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
    assertEquals(2, intents.size());
    // The popover goes beside it.
    Node place = HeadlessFx.call(page::selectedNode);
    assertTrue(place == chip || place == HeadlessFx.call(chip::getParent));
  }

  private static Kind kind(String view) {
    return switch (view) {
      case "day" -> Kind.DAY;
      case "month" -> Kind.MONTH;
      case "list" -> Kind.LIST;
      default -> Kind.WEEK;
    };
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theKeyboardWalksPastAFlagAsPastAnEvent(boolean byLines) {
    source
        .with(
            SystemEvent.timed(
                "Dentist",
                TODAY.atTime(11, 0),
                TODAY.atTime(12, 0),
                "Town",
                Optional.empty(),
                Optional.empty()))
        .with(sample());
    open(
        Language.ENGLISH,
        entry("Walk", TODAY, "09:00-10:00") + entry("Choir", TODAY, "17:00-18:00"));
    show(Kind.WEEK, byLines);
    HeadlessFx.click(chip("Walk"));
    HeadlessFx.awaitLayout(scene);
    List<String> titles = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      HeadlessFx.type(byLines ? KeyCode.RIGHT : KeyCode.DOWN);
      HeadlessFx.awaitLayout(scene);
      titles.add(
          HeadlessFx.call(() -> hours().selectionProperty().get().item().orElseThrow().title()));
    }
    assertEquals(List.of("Dentist", "Call the plumber", "Choir"), titles);
    assertEquals(1, HeadlessFx.call(page::selectedRows).size());
  }

  private HoursView hours() {
    return page.hours().orElseThrow();
  }

  @ParameterizedTest
  @ValueSource(strings = {"week", "lines", "month"})
  void itIsNotMovedWithTheKeyboard(String view) {
    source.with(sample());
    open(Language.ENGLISH, "* Nothing\n");
    show(kind(view), view.equals("lines"));
    HeadlessFx.click(chip("Call the plumber"));
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      robot.keyType(KeyCode.RIGHT);
      robot.keyRelease(KeyCode.ALT);
    });
    HeadlessFx.awaitLayout(scene);
    assertTrue(
        HeadlessFx.call(() ->
            ShownView.all(page.node())
                .filter(node -> node.getStyleClass().contains("grid-notice") && node.isVisible())
                .map(Label.class::cast)
                .anyMatch(
                    label -> label.getText().startsWith("This is a reminder of the system"))));
  }

  /** A press on it that becomes a drag draws an entry, as on the empty place under it. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aRangeIsDrawnFromAFlagAsFromTheHoursUnderIt(boolean byLines) {
    open(Language.ENGLISH, "* Nothing\n");
    List<When> drawn = new ArrayList<>();
    Point2D start = null;
    for (boolean there : new boolean[] {true, false}) {
      source.clear();
      if (there) {
        source.with(sample());
      }
      show(Kind.WEEK, byLines);
      if (start == null) {
        Bounds flag = bounds(chip("Call the plumber"));
        start = new Point2D(flag.getMinX() + 6, flag.getMinY() + 6);
      }
      Node from =
          there
              ? chip("Call the plumber")
              : HeadlessFx.call(() -> page.node().lookup(".grid-viewport"));
      Point2D end = byLines ? start.add(90, 0) : start.add(0, 90);
      created.set(null);
      fire(from, MouseEvent.MOUSE_PRESSED, start);
      fire(from, MouseEvent.MOUSE_DRAGGED, end);
      fire(from, MouseEvent.MOUSE_RELEASED, end);
      drawn.add(created.get());
    }
    assertTrue(drawn.getFirst() != null, "something was drawn");
    assertEquals(drawn.getLast(), drawn.getFirst());
    assertEquals(List.of(), intents);
  }

  @Test
  void aFlagIsOneLineHighHoweverHighTheHoursAre() {
    source.with(sample());
    open(Language.ENGLISH, "* Nothing\n");
    show(Kind.WEEK, false);
    double high = bounds(chip("Call the plumber")).getHeight();
    HeadlessFx.run(() -> {
      page.grid().zoomIn();
      page.grid().zoomIn();
    });
    HeadlessFx.awaitLayout(scene);
    // A minute is a little more than a pixel.
    assertEquals(high, bounds(chip("Call the plumber")).getHeight(), 3);
    show(Kind.WEEK, true);
    assertEquals(high, bounds(chip("Call the plumber")).getHeight(), 5);
  }

  @Test
  void oneThatIsDoneIsFilledAndStruckThrough() {
    source.with(
        SystemReminder.onDay("Bread", TODAY, "House"),
        SystemReminder.onDay("Milk", TODAY, "House").withDone(Optional.of(TODAY)));
    open(Language.ENGLISH, "* Nothing\n");
    show(Kind.DAY, false);
    for (String title : List.of("Bread", "Milk")) {
      EntryChip chip = chip(title);
      boolean done = title.equals("Milk");
      assertEquals(
          done, HeadlessFx.call(() -> ((Text) chip.lookup(".chip-title .text")).isStrikethrough()));
      Node mark = HeadlessFx.call(() -> chip.lookup(".reminder-mark"));
      assertSame(ReminderMark.class, mark.getClass());
      assertEquals(done, ShownView.states(mark).contains("done"));
    }
  }

  @Test
  void theListHasThemAfterTheEventsWithTheirLists() {
    source
        .with(
            SystemEvent.timed(
                "Dentist",
                TODAY.atTime(8, 0),
                TODAY.atTime(8, 30),
                "Town",
                Optional.empty(),
                Optional.empty()))
        .with(
            sample(),
            SystemReminder.onDay("Parcel", TODAY.minusDays(3), "Errands"),
            SystemReminder.onDay("Alone", TODAY.plusDays(2), "Errands"));
    open(Language.ENGLISH, entry("Walk", TODAY, "09:00-10:00"));
    show(Kind.LIST, false);

    TimelineModel model = HeadlessFx.call(() -> page.timeline().modelProperty().get());
    assertEquals(
        List.of("Dentist", "Call the plumber", "Parcel", "Walk"),
        model.days().get(model.indexOf(TODAY)).items().stream().map(GridItem::title).toList());
    assertTrue(model.indexOf(TODAY.plusDays(2)) >= 0, "a day with a reminder only");
    assertEquals("House", timeOf(chip("Call the plumber")));
    // On the day it was due, then on today.
    assertEquals(
        List.of("Errands", "3 days ago · Errands"),
        chips().stream()
            .filter(chip -> chip.item().title().equals("Parcel"))
            .sorted(Comparator.comparingDouble(chip -> bounds(chip).getMinY()))
            .map(this::timeOf)
            .toList());
  }

  /** As the rows of the lists do: the first calendar, how many more, and all in the tooltip. */
  @Test
  void theListSaysHowManyCalendarsHaveOne() {
    FoundIn work = new FoundIn("Work", Optional.empty(), Optional.of("#ff9500"));
    FoundIn club = new FoundIn("Club", Optional.empty(), Optional.empty());
    source.with(
        sample().withAlso(List.of(work, club)),
        SystemReminder.onDay("Parcel", TODAY.minusDays(3), "Errands").withAlso(List.of(work)),
        SystemReminder.onDay("Alone", TODAY, "Errands"));
    open(Language.ENGLISH, "");
    show(Kind.LIST, false);

    EntryChip chip = chip("Call the plumber");
    assertEquals("House", timeOf(chip));
    Label others = HeadlessFx.call(() -> (Label) chip.lookup(".more-calendars"));
    assertEquals("+2", HeadlessFx.call(others::getText));
    for (Label label : List.of(others, HeadlessFx.call(() -> (Label) chip.lookup(".chip-time")))) {
      assertTrue(HeadlessFx.call(label::isVisible));
      assertFalse(HeadlessFx.call(label::isMouseTransparent), "else it has no tooltip");
      assertEquals("House, Work, Club", HeadlessFx.call(() -> label.getTooltip().getText()));
    }
    assertTrue(bounds(others).getMinX() >= bounds(chip).getMinX());
    assertTrue(bounds(others).getMaxX() <= bounds(chip).getMaxX());
    for (String name : List.of("House", "Work", "Club")) {
      assertTrue(HeadlessFx.call(() -> chip.getParent().getAccessibleText()).contains(name), name);
    }
    EntryChip late =
        chips().stream()
            .filter(one -> one.item().title().equals("Parcel") && one.item().isLate())
            .findFirst()
            .orElseThrow();
    assertEquals("3 days ago · Errands", timeOf(late));
    assertEquals("+1", HeadlessFx.call(() -> ((Label) late.lookup(".more-calendars")).getText()));
    EntryChip alone = chip("Alone");
    assertTrue(
        HeadlessFx.call(
            () -> !(alone.lookup(".more-calendars") instanceof Label one) || !one.isVisible()));

    // A click on the names is one on the reminder.
    HeadlessFx.click(others);
    assertEquals(1, intents.size());
  }

  private String timeOf(EntryChip chip) {
    return HeadlessFx.call(() -> ((ChipText) chip.lookup(".chip-time")).getText());
  }

  @Test
  void theYearDoesNotCountThemAndNoneIsHeldByANode() {
    open(Language.ENGLISH, "* Nothing\n");
    show(Kind.YEAR, false);
    YearModel before = HeadlessFx.call(() -> page.year().modelProperty().get());
    source.with(SystemReminder.at("Secretword", TODAY.atTime(14, 0), "Secretword"));
    show(Kind.YEAR, false);
    YearModel after = HeadlessFx.call(() -> page.year().modelProperty().get());
    assertEquals(before.density(TODAY), after.density(TODAY));
    assertEquals(0, after.density(TODAY));

    show(Kind.WEEK, false);
    HeadlessFx.click(chip("Secretword"));
    List<String> texts =
        HeadlessFx.call(() ->
            ShownView.all(page.node())
                .filter(node -> !(node instanceof Text))
                .map(Node::toString)
                .toList());
    assertFalse(texts.stream().anyMatch(text -> text.toLowerCase(Locale.ROOT).contains("secret")));
    assertFalse(intents.getFirst().toString().contains("Secretword"));
  }

  /** As with {@code View > Show Other Calendars} off, where the source gives nothing. */
  @ParameterizedTest
  @ValueSource(strings = {"day", "week", "lines", "month", "list"})
  void withoutAnyTheViewsAreAsBefore(String view) {
    open(Language.ENGLISH, entry("Walk", TODAY, "09:00-10:00"));
    show(kind(view), view.equals("lines"));
    byte[] before = image("system-reminders-none-" + view);
    source.with(sample(), SystemReminder.onDay("Parcel", TODAY.minusDays(3), "Errands"));
    show(kind(view), view.equals("lines"));
    chip("Call the plumber");
    source.clear();
    HeadlessFx.run(() -> page.setEvents(EventSource.NONE));
    show(kind(view), view.equals("lines"));
    assertTrue(Arrays.equals(before, image("system-reminders-none-" + view)), "same image");
  }

  private byte[] image(String name) {
    try {
      return Files.readAllBytes(Snapshots.save(name, scene).light());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // --- To be looked at -----------------------------------------------------------

  private void invent(Language language) {
    boolean french = language == Language.FRENCH;
    String town = french ? "Ville" : "Town";
    String choir = french ? "Chorale" : "Choir";
    String days = french ? "Congés" : "Days off";
    String house = french ? "Maison" : "House";
    String errands = french ? "Courses" : "Errands";
    String club = "Club";
    source
        .with(
            SystemEvent.timed(
                french ? "Visite du jardin" : "Garden visit",
                TODAY.atTime(13, 30),
                TODAY.atTime(15, 0),
                town,
                Optional.of("#1badf8"),
                Optional.empty()),
            SystemEvent.timed(
                french ? "Répétition" : "Rehearsal",
                TODAY.plusDays(1).atTime(10, 0),
                TODAY.plusDays(1).atTime(12, 0),
                choir,
                Optional.of("#ff9500"),
                Optional.empty()),
            SystemEvent.allDay(
                french ? "Pont" : "Long weekend",
                TODAY.plusDays(1),
                TODAY.plusDays(3),
                days,
                Optional.of("#63da38"),
                Optional.empty()),
            SystemEvent.allDay(
                french ? "Foire" : "Fair",
                TODAY,
                TODAY,
                town,
                Optional.of("#1badf8"),
                Optional.empty()))
        .with(
            colored(
                SystemReminder.at(
                    french ? "Appeler le plombier" : "Call the plumber",
                    TODAY.atTime(14, 0),
                    house),
                "#cc73e1"),
            colored(
                SystemReminder.at(
                    french ? "Sortir le pain" : "Take the bread out", TODAY.atTime(11, 30), house),
                "#cc73e1"),
            colored(
                SystemReminder.onDay(french ? "Acheter des graines" : "Buy seeds", TODAY, errands),
                "#ff2968"),
            colored(
                    SystemReminder.at(
                        french ? "Arroser les semis" : "Water the seedlings",
                        TODAY.atTime(9, 0),
                        club),
                    "#a2845e")
                .withDone(Optional.of(TODAY)),
            colored(
                SystemReminder.onDay(
                    french ? "Rendre le livre" : "Return the book", TODAY.minusDays(3), errands),
                "#ff2968"),
            colored(
                SystemReminder.at(
                    french ? "Poster le colis" : "Post the parcel",
                    TODAY.plusDays(1).atTime(10, 30),
                    errands),
                "#ff2968"),
            SystemReminder.onDay(
                french ? "Cotisation" : "Membership fee", TODAY.plusDays(2), club));
  }

  private static SystemReminder colored(SystemReminder reminder, String color) {
    return reminder.withColor(Optional.of(color));
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    boolean french = language == Language.FRENCH;
    invent(language);
    open(
        language,
        entry(french ? "TODO Plan du potager" : "TODO Plan of the beds", TODAY, "08:30-10:00")
            + entry(french ? "Déjeuner avec Ada" : "Lunch with Ada", TODAY, "12:30-13:30")
            + entry(french ? "Atelier" : "Workshop", TODAY, "16:00-18:00")
            + entry(french ? "TODO Commander le bois" : "TODO Order the wood", TODAY, "")
            + entry(french ? "Marche" : "Walk", TODAY.minusDays(2), "10:00-11:30")
            + entry(french ? "Réunion" : "Meeting", TODAY.plusDays(2), "14:00-15:00"));
    String name = "system-reminders-" + language.name().toLowerCase(Locale.ROOT) + "-";
    for (String view : List.of("day", "week", "lines", "month", "list")) {
      show(kind(view), view.equals("lines"));
      HeadlessFx.run(() -> new Robot().mouseMove(0, 0));
      Snapshots.save(name + view, scene);
    }
    show(Kind.WEEK, false);
    HeadlessFx.click(chip(french ? "Appeler le plombier" : "Call the plumber"));
    HeadlessFx.run(() -> new Robot().mouseMove(0, 0));
    Snapshots.save(name + "week-chosen", scene);
  }
}
