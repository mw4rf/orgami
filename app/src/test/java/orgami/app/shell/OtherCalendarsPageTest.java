package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Commands;
import orgami.app.controls.CalendarCheckPane;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.CalendarLines;
import orgami.app.model.DiagnosticFacts;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PreferencePages;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.preferences.PreferencesIdle;
import orgami.app.views.preferences.PreferencesWindow;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.Fetch.Answer;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.Subscriptions;
import orgami.engine.preferences.CalendarPreferences;
import orgami.engine.preferences.CalendarSubscription;
import orgami.engine.preferences.PreferencesReader;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The page Other calendars of the preferences beside the main window, as the user has them: the
 * calendars of the system are fake ones, the files are made here, and the fetch answers what a test
 * says. The day is Thursday 29 February 2024. The path and the query of every address have a word
 * that is nowhere else.
 */
@ExtendWith(HeadlessFx.class)
class OtherCalendarsPageTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String SECRET = "zqx";
  private static final String EVENTS = "calendar.system_events = true\n";
  private static final String REMINDERS = "calendar.system_reminders = true\n";
  private static final String FILES = "calendar.ics = [\"~/calendars\", \"~/gone.ics\"]\n";
  private static final String TEAM = subscription("team", "Team");
  private static final String CLUB = subscription("club", "Chess club");
  private static final int SYSTEM = 0;
  private static final int SYSTEM_REMINDERS = 1;
  private static final int ADDRESSES = 2;
  private static final int CALENDAR_FILES = 3;
  private static final int SHOWN = 4;
  private static final int CHECK = 5;

  @TempDir private Path directory;
  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private final FakeSystemReminders reminders = new FakeSystemReminders();
  private final Map<String, Answer> answers = new ConcurrentHashMap<>();

  /** What the fetch waits for. */
  private volatile CountDownLatch gate = new CountDownLatch(0);

  private Language language = Language.ENGLISH;
  private Messages messages;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private PreferencesWindow preferences;
  private Scene scene;
  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = new SettableClock("2024-02-29T14:05", ZoneOffset.UTC);
    files.today = TODAY;
    files.write("a.org", "* TODO Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    answers.put("team.test", fresh(event("Standup") + task("Report")));
    answers.put("club.test", Failed.of(Fetch.Kind.NO_NETWORK));
    calendar.withCalendars(
        info("Town", CalendarInfo.Kind.EVENTS, "Home"),
        info("Family", CalendarInfo.Kind.EVENTS, "Home"),
        info("Projects", CalendarInfo.Kind.EVENTS, "Office"));
    reminders.withCalendars(
        info("Errands", CalendarInfo.Kind.REMINDERS, "Home"),
        info("Parcels", CalendarInfo.Kind.REMINDERS, "Home"));
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    gate.countDown();
    HeadlessFx.run(() -> {
      if (preferences != null) {
        preferences.stage().hide();
      }
    });
    // The threads that look for changes end with the preferences.
    settings("");
    session.refresh();
    await("all off", () -> !workbench.otherCalendars().onProperty().get());
    HeadlessFx.run(() -> window.stage().hide());
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
    assertFalse(logged().toLowerCase(Locale.ROOT).contains(SECRET));
  }

  // --- Support -----------------------------------------------------------------

  private static String address(String host) {
    return "https://" + host + ".test/Zqx/home.ics?key=Zqx";
  }

  private static String subscription(String host, String name) {
    return "[[calendar.subscription]]\nurl = \"" + address(host) + "\"\nname = \"" + name + "\"\n";
  }

  private static CalendarInfo info(String name, CalendarInfo.Kind kind, String account) {
    return new CalendarInfo(
        name, Optional.of(account), Optional.of("#4a7fd6"), kind, Origin.SYSTEM);
  }

  private static String calendar(String content) {
    return "BEGIN:VCALENDAR\r\n" + content + "END:VCALENDAR\r\n";
  }

  private static String event(String title) {
    return "BEGIN:VEVENT\r\nDTSTART;VALUE=DATE:20240229\r\nSUMMARY:" + title + "\r\nEND:VEVENT\r\n";
  }

  private static String task(String title) {
    return "BEGIN:VTODO\r\nDUE;VALUE=DATE:20240229\r\nSUMMARY:" + title + "\r\nEND:VTODO\r\n";
  }

  private static Fresh fresh(String content) {
    return new Fresh(
        calendar(content).getBytes(StandardCharsets.UTF_8), Optional.empty(), Optional.empty());
  }

  private Answer answer(Fetch.Request request) {
    try {
      gate.await();
    } catch (InterruptedException e) {
      return Failed.of(Fetch.Kind.TIMEOUT);
    }
    return Objects.requireNonNullElse(
        answers.get(request.address().host()), Failed.of(Fetch.Kind.NOT_FOUND));
  }

  private String logged() {
    if (!Files.isDirectory(files.data().resolve("logs"))) {
      return "";
    }
    try (Stream<Path> all = Files.walk(files.data().resolve("logs"))) {
      return String.join(
          "\n", all.filter(Files::isRegularFile).map(OtherCalendarsPageTest::read).toList());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void settings(String settings) {
    files.preferences(
        "workspace.roots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
  }

  private static void await(String what, BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, condition);
  }

  private void open(String settings) {
    open(settings, OperatingSystem.MACOS);
  }

  /** Opens the main window, and the page in the window of the preferences. */
  private void open(String settings, OperatingSystem system) {
    settings(settings);
    messages = Messages.load(language);
    session = files.session(Optional.empty());
    AddressCalendar addresses =
        new AddressCalendar(() ->
            new AddressCalendar.Reader(
                new Subscriptions(this::answer, files.data(), () -> ZoneOffset.UTC), () -> {}));
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              calendar,
              reminders,
              addresses,
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    HeadlessFx.run(() -> {
      preferences =
          new PreferencesWindow(
              session,
              messages,
              window.commands(),
              (_, _, _, _) -> {},
              workbench.calendarSources(),
              workbench.notificationWords(),
              () -> Place.NONE,
              system,
              CalendarCheckPane.Source.none());
      preferences.show();
      PreferencePages.show(preferences.stage().getScene(), "calendar/others");
    });
    HeadlessFx.show(preferences.stage(), 980, 1000);
    scene = HeadlessFx.call(preferences.stage()::getScene);
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> seen(Node node) {
    if (!node.isVisible()) {
      return Stream.of();
    }
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(OtherCalendarsPageTest::seen))
        : Stream.of(node);
  }

  /** The cards of the page, in order. */
  private Node card(int index) {
    return scene.getRoot().lookupAll(".preference-block").stream().toList().get(index);
  }

  /** What can be read in a part of the page, a line for each text. */
  private static String said(Node node) {
    return String.join(
        "\n",
        seen(node)
            .map(one ->
                one instanceof Labeled label
                    ? label.getText()
                    : one instanceof TextInputControl field ? field.getText() : null)
            .filter(Objects::nonNull)
            .filter(text -> !text.isBlank())
            .toList());
  }

  private boolean says(int card, String key) {
    return said(card(card)).contains(messages.text(key));
  }

  private void awaitSaid(int card, String text) {
    await("said: " + text, () -> said(card(card)).contains(text));
  }

  /** What is seen with a name for a screen reader. */
  private <T extends Node> List<T> named(Node in, Class<T> type, String name) {
    return seen(in)
        .filter(type::isInstance)
        .map(type::cast)
        .filter(one -> name.equals(one.getAccessibleText()))
        .toList();
  }

  private CheckBox flag(String field) {
    return named(
            scene.getRoot(), CheckBox.class, messages.text("preferences.field.calendar." + field))
        .getFirst();
  }

  private TextInputControl input(String field) {
    return named(
            scene.getRoot(),
            TextInputControl.class,
            messages.text("preferences.field.calendar." + field))
        .getFirst();
  }

  private static List<Button> buttons(Node in, String text) {
    return seen(in)
        .filter(Button.class::isInstance)
        .map(Button.class::cast)
        .filter(button -> text.equals(button.getText()) || text.equals(button.getAccessibleText()))
        .toList();
  }

  private List<Node> boxes(int card) {
    return seen(card(card)).filter(one -> one.getStyleClass().contains("calendar-line")).toList();
  }

  private Node box(int card, String name) {
    return boxes(card).stream()
        .filter(one -> one.getAccessibleText().startsWith(name + ","))
        .findFirst()
        .orElseThrow();
  }

  /** The calendars by address, in order. */
  private List<Node> rows() {
    return scene.getRoot().lookupAll(".preference-subscription").stream().toList();
  }

  private <T extends Node> T field(int row, Class<T> type, String field) {
    String end = ", " + messages.text("preferences.field.subscription." + field);
    return seen(rows().get(row))
        .filter(type::isInstance)
        .map(type::cast)
        .filter(one -> one.getAccessibleText() != null && one.getAccessibleText().endsWith(end))
        .findFirst()
        .orElseThrow();
  }

  private TextField address(int row) {
    return field(row, TextField.class, "url");
  }

  private void add() {
    HeadlessFx.run(
        buttons(card(ADDRESSES), messages.text("preferences.subscription.add")).getFirst()::fire);
    HeadlessFx.awaitLayout(scene);
  }

  /** Writes in a field and leaves it. */
  private void write(Supplier<? extends TextInputControl> field, String text) {
    HeadlessFx.run(() -> {
      field.get().requestFocus();
      field.get().setText(text);
      scene.lookup(".preference-page").requestFocus();
    });
    settle();
  }

  private void write(int row, String text) {
    write(() -> address(row), text);
  }

  /** Waits for the file: what is asked for is written one after the other. */
  private void settle() {
    HeadlessFx.run(() -> {});
    await("the file", () -> PreferencesIdle.isIdle(preferences));
    HeadlessFx.awaitLayout(scene);
  }

  private CalendarPreferences written() {
    return new PreferencesReader()
        .read(files.read(files.preferencesFile()))
        .preferences()
        .calendar();
  }

  private List<String> addresses() {
    return written().subscriptions().stream().map(CalendarSubscription::url).toList();
  }

  private static int asked(List<String> calls) {
    return Collections.frequency(calls, "ask");
  }

  /** Lets go by what is on its way, and a while more. */
  private static void pause() throws InterruptedException {
    Thread.sleep(300);
    HeadlessFx.run(() -> {});
  }

  private void scrollTo(int card) {
    HeadlessFx.run(() -> {
      ScrollPane scroll = (ScrollPane) scene.lookup(".page-scroll");
      Node content = scroll.getContent();
      double rest = content.getLayoutBounds().getHeight() - scroll.getViewportBounds().getHeight();
      double top =
          content.sceneToLocal(card(card).localToScene(card(card).getLayoutBounds())).getMinY();
      scroll.setVvalue(rest <= 0 ? 0 : Math.clamp((top - 12) / rest, 0.0, 1.0));
    });
    HeadlessFx.awaitLayout(scene);
  }

  private void picture(String name) {
    Snapshots.save(
        "other-calendars-page-"
            + name
            + "-"
            + language.name().toLowerCase(Locale.ROOT).substring(0, 2),
        scene);
  }

  // --- The cards ---------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void withNothingOnEachCardIsItsSwitchAndASentence(Language spoken) {
    language = spoken;
    open("");
    List<String> titles =
        Stream.of("system", "reminders", "subscriptions", "files", "shown", "check")
            .map(id ->
                messages.text(
                    id.equals("subscriptions")
                        ? "preferences.list.subscription"
                        : "preferences.block.calendar.others." + id))
            .toList();
    HeadlessFx.run(() -> {
      assertEquals(
          titles,
          Stream.of(SYSTEM, SYSTEM_REMINDERS, ADDRESSES, CALENDAR_FILES, SHOWN, CHECK)
              .map(index -> said(card(index)).lines().findFirst().orElseThrow())
              .toList());
      assertEquals(List.of(), boxes(SYSTEM));
      assertEquals(List.of(), rows());
      assertFalse(says(SYSTEM_REMINDERS, "preferences.field.calendar.reminders.show_done"));
      assertFalse(says(SHOWN, "preferences.field.calendar.hidden_calendars"));
      assertTrue(says(SHOWN, "preferences.field.calendar.events_in_lists"));
      assertEquals(List.of(), buttons(scene.getRoot(), messages.text("calendar.system.ask")));
    });
    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), reminders.calls);
    picture("off");
    HeadlessFx.show(preferences.stage(), 720, 1000);
    picture("off-narrow");
  }

  /** The card of a source of the system says how it stands, and has a button where it helps. */
  @ParameterizedTest
  @CsvSource({
    "SYSTEM, NOT_ASKED",
    "SYSTEM, REFUSED",
    "SYSTEM, NOT_AVAILABLE",
    "SYSTEM, FAILED",
    "SYSTEM, ENDED_THE_APPLICATION",
    "REMINDERS, NOT_ASKED",
    "REMINDERS, REFUSED",
    "REMINDERS, NOT_AVAILABLE",
    "REMINDERS, FAILED",
    "REMINDERS, ENDED_THE_APPLICATION"
  })
  void eachStateOfASourceOfTheSystemIsSaid(CalendarLines.Group group, State state)
      throws InterruptedException {
    boolean events = group == CalendarLines.Group.SYSTEM;
    int card = events ? SYSTEM : SYSTEM_REMINDERS;
    String own = events ? "preferences.calendars.system." : "preferences.calendars.reminders.";
    String notice = events ? "calendar.system." : "calendar.reminders.";
    calendar.state = events ? state : State.ALLOWED;
    reminders.state = events ? State.ALLOWED : state;
    open(EVENTS + REMINDERS);
    String said =
        messages.text(
            switch (state) {
              case NOT_ASKED -> own + "not-asked";
              case ENDED_THE_APPLICATION -> own + "ended";
              case NOT_AVAILABLE -> own + "not-available";
              case REFUSED -> notice + "refused.text";
              case FAILED -> notice + "failed.title";
              case ALLOWED, OFF -> throw new AssertionError(state);
            });
    awaitSaid(card, said);
    List<String> calls = events ? calendar.calls : reminders.calls;
    HeadlessFx.run(() -> {
      assertEquals(List.of(), boxes(card));
      assertEquals(
          state == State.NOT_ASKED ? 1 : 0,
          buttons(card(card), messages.text("calendar.system.ask")).size());
      assertEquals(
          state == State.ENDED_THE_APPLICATION ? 1 : 0,
          buttons(card(card), messages.text("presence.try-again")).size());
      assertEquals(
          state == State.NOT_AVAILABLE,
          flag(events ? "system_events" : "system_reminders").isDisabled());
    });
    pause();
    assertEquals(0, asked(calls), "the page asks by itself");

    if (state == State.NOT_ASKED) {
      HeadlessFx.run(buttons(card(card), messages.text("calendar.system.ask")).getFirst()::fire);
      awaitSaid(card, messages.text(notice + "allowed"));
      assertEquals(1, asked(calls));
    }
  }

  /** The user is asked because the switch was turned on, once; what is allowed has its boxes. */
  @ParameterizedTest
  @CsvSource({"system_events, 0, Town", "system_reminders, 1, Errands"})
  void turningASwitchOnAsksOnce(String key, int card, String name) throws InterruptedException {
    calendar.state = State.NOT_ASKED;
    reminders.state = State.NOT_ASKED;
    open("");
    pause();
    List<String> calls = card == SYSTEM ? calendar.calls : reminders.calls;
    assertEquals(0, asked(calls));
    HeadlessFx.run(() -> flag(key).fire());
    await("boxes", () -> !boxes(card).isEmpty());
    HeadlessFx.run(() -> assertTrue(box(card, name).getAccessibleText().contains(name)));
    settle();
    pause();
    assertEquals(1, asked(calls));
    assertEquals(0, asked(card == SYSTEM ? reminders.calls : calendar.calls));
    HeadlessFx.run(() -> flag(key).fire());
    await("no boxes", () -> boxes(card).isEmpty());
    settle();
    pause();
    assertEquals(1, asked(calls));
  }

  @ParameterizedTest
  @EnumSource
  void whereTheSystemHasNoSuchCalendarItSaysWhatToUse(Language spoken) {
    language = spoken;
    open("", OperatingSystem.LINUX);
    HeadlessFx.run(() -> {
      assertTrue(says(SYSTEM, "preferences.calendars.system.not-available"));
      assertTrue(says(SYSTEM_REMINDERS, "preferences.calendars.reminders.not-available"));
      assertTrue(flag("system_events").isDisabled());
      assertTrue(flag("system_reminders").isDisabled());
    });
    picture("not-available");
  }

  /** What another computer wrote in the same file can be taken out of it. */
  @Test
  void aSwitchThatCannotBeUsedCanBeReset() {
    calendar.state = State.NOT_AVAILABLE;
    open("[calendar]\nsystem_events = true\n", OperatingSystem.LINUX);
    HeadlessFx.run(() -> {
      assertTrue(flag("system_events").isSelected());
      assertTrue(flag("system_events").isDisabled());
      String reset =
          messages.text(
              "preferences.reset.field", messages.text("preferences.field.calendar.system_events"));
      buttons(card(SYSTEM), reset).getFirst().fire();
    });
    settle();
    assertFalse(written().systemEvents());
    assertFalse(files.read(files.preferencesFile()).contains("system_events"));
  }

  @Test
  void duringADryRunTheCardSaysThatNothingIsRead() {
    open("safety.dry_run = true\n" + EVENTS);
    awaitSaid(SYSTEM, messages.text("preferences.calendars.dry-run"));
    assertEquals(List.of(), calendar.calls);
  }

  @ParameterizedTest
  @EnumSource
  void aRefusalAndAQuestionThatWasNeverAsked(Language spoken) {
    language = spoken;
    calendar.state = State.REFUSED;
    reminders.state = State.NOT_ASKED;
    open(EVENTS + REMINDERS);
    awaitSaid(SYSTEM, messages.text("calendar.system.refused.text"));
    awaitSaid(SYSTEM_REMINDERS, messages.text("preferences.calendars.reminders.not-asked"));
    picture("refused");
  }

  // --- The boxes ---------------------------------------------------------------

  /** There is one state of the boxes: that of the panel, which is what the file says. */
  @ParameterizedTest
  @EnumSource
  void aBoxOfThePageIsThatOfThePanel(Language spoken) {
    language = spoken;
    open(EVENTS + REMINDERS);
    await("boxes", () -> boxes(SYSTEM).size() == 3 && boxes(SYSTEM_REMINDERS).size() == 2);
    HeadlessFx.run(() -> {
      assertTrue(said(card(SYSTEM)).contains("Home"));
      assertTrue(said(card(SYSTEM)).contains("Office"));
      assertFalse(said(card(SYSTEM_REMINDERS)).contains("Home"));
      box(SYSTEM, "Town").requestFocus();
    });
    HeadlessFx.type(KeyCode.SPACE);
    await("written", () -> written().hiddenCalendars().equals(List.of("Town")));
    HeadlessFx.click(scene, () -> box(SYSTEM_REMINDERS, "Parcels"));
    await("both written", () -> written().hiddenCalendars().equals(List.of("Town", "Parcels")));
    settle();
    HeadlessFx.run(() -> {
      List<String> hidden =
          workbench.calendarsPanel().linesProperty().get().sources().stream()
              .flatMap(source -> source.lines().stream())
              .filter(line -> !line.shown())
              .map(line -> line.calendar().name())
              .toList();
      assertEquals(List.of("Town", "Parcels"), hidden);
      assertEquals(
          false, box(SYSTEM, "Town").queryAccessibleAttribute(AccessibleAttribute.SELECTED));
      assertEquals("Town\nParcels", input("hidden_calendars").getText());
      // The page is the same one: the keyboard stays, and nobody else has changed the file.
      assertTrue(box(SYSTEM_REMINDERS, "Parcels").isFocused());
      assertFalse(said(scene.getRoot()).contains(messages.text("preferences.changed-elsewhere")));
    });
    picture("allowed");
    HeadlessFx.show(preferences.stage(), 720, 1000);
    picture("allowed-narrow");
  }

  // --- Calendars by address ----------------------------------------------------

  @Test
  void eachStateOfACalendarByAddressIsSaid() {
    answers.put("web.test", Failed.of(Fetch.Kind.NOT_A_CALENDAR));
    answers.put(
        "own.test",
        new Fresh(
            calendar(
                    "PRODID:-//orgami//iCalendar export//EN\r\nX-ORGAMI-EXPORT:TRUE\r\n"
                        + event("Walk"))
                .getBytes(StandardCharsets.UTF_8),
            Optional.empty(),
            Optional.empty()));
    open(TEAM + CLUB + subscription("web", "Web page") + subscription("own", "Mine"));
    awaitSaid(ADDRESSES, messages.text("calendar.subscription.own-export"));
    awaitSaid(ADDRESSES, "Read ");
    awaitSaid(ADDRESSES, "Not reached since ");
    awaitSaid(ADDRESSES, "What is there is not a calendar.");
    HeadlessFx.run(() -> {
      assertTrue(said(rows().get(0)).contains(": 1 event, 1 reminder."), said(rows().get(0)));
      assertTrue(
          said(rows().get(1))
              .contains(messages.text("calendar.subscription.reason.no-network") + "."));
      assertEquals(
          List.of("Team", "Chess club", "Web page"),
          boxes(ADDRESSES).stream().map(box -> box.getAccessibleText().split(",")[0]).toList());
    });
    HeadlessFx.click(scene, () -> box(ADDRESSES, "Team"));
    await("hidden", () -> written().hiddenCalendars().equals(List.of("Team")));
  }

  @Test
  void beforeTheFirstReadingItWasNeverRead() {
    gate = new CountDownLatch(1);
    open(TEAM);
    awaitSaid(ADDRESSES, "Never read.");
    gate.countDown();
    awaitSaid(ADDRESSES, "Read ");
  }

  @ParameterizedTest
  @EnumSource
  void oneThatIsAddedIsWrittenOnceItHasAnAddress(Language spoken) {
    language = spoken;
    open("# My calendars\n" + TEAM);
    add();
    String waits = messages.text("preferences.subscription.no-address");
    HeadlessFx.run(() -> {
      assertTrue(said(rows().get(1)).contains(waits));
      assertTrue(address(1).isFocused());
    });
    String before = files.read(files.preferencesFile());
    write(() -> field(1, TextField.class, "name"), "Garden");
    write(() -> field(1, TextField.class, "refresh_minutes"), "30");
    HeadlessFx.run(() -> {
      ComboBox<?> color = field(1, ComboBox.class, "color");
      color.getSelectionModel().select(9);
    });
    settle();
    write(1, "garden.test/Zqx.ics");
    HeadlessFx.run(() -> {
      String said = said(rows().get(1));
      assertTrue(said.contains(messages.text("preferences.problem.whole-address")), said);
      assertTrue(said.contains(waits), said);
    });
    assertEquals(before, files.read(files.preferencesFile()));

    // In the clear only if the user says so.
    write(1, "http://garden.test/Zqx.ics");
    HeadlessFx.run(() ->
        assertTrue(
            said(rows().get(1)).contains(messages.text("preferences.subscription.not-encrypted"))));
    assertEquals(before, files.read(files.preferencesFile()));
    HeadlessFx.run(() -> field(1, CheckBox.class, "allow_http").fire());
    settle();
    assertEquals(
        new CalendarSubscription(
            "http://garden.test/Zqx.ics", Optional.of("Garden"), Optional.of("#3f8f4f"), 30, true),
        written().subscriptions().getLast());
    String after = files.read(files.preferencesFile());
    assertTrue(after.startsWith(before.stripTrailing()), after);
    awaitSaid(ADDRESSES, messages.text("calendar.subscription.reason.not-found"));
    HeadlessFx.run(() -> assertFalse(said(rows().get(1)).contains(waits)));

    // It is a calendar like the others now.
    write(() -> field(1, TextField.class, "name"), "Orchard");
    assertEquals(
        List.of("Team", "Orchard"),
        written().subscriptions().stream().map(one -> one.name().orElseThrow()).toList());
  }

  @Test
  void oneWithoutAnAddressGoesWithThePage() {
    open("");
    add();
    add();
    HeadlessFx.run(() -> assertEquals(1, rows().size()));
    String before = files.read(files.preferencesFile());
    write(() -> field(0, TextField.class, "name"), "Garden");
    HeadlessFx.run(() -> {
      PreferencePages.show(scene, "calendar/display");
      PreferencePages.show(scene, "calendar/others");
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> assertEquals(List.of(), rows()));
    assertEquals(before, files.read(files.preferencesFile()));
  }

  @ParameterizedTest
  @EnumSource
  void aWrongAddressLeavesTheLastGoodOneInTheFile(Language spoken) {
    language = spoken;
    open(TEAM + CLUB);
    for (String wrong :
        List.of(
            "nonsense",
            "ftp://team.test/Zqx",
            "https://me:word@team.test/Zqx",
            "http://team.test/Zqx",
            "")) {
      write(0, wrong);
      assertEquals(List.of(address("team"), address("club")), addresses(), wrong);
      HeadlessFx.run(() -> {
        String said = said(rows().get(0));
        String kept = messages.text("preferences.subscription.kept", "").substring(1).strip();
        assertTrue(said.contains(kept), wrong + ": " + said);
        assertFalse(said.contains("Zqx"), said);
        assertFalse(said.contains("word@"), said);
      });
    }
    write(0, address("other"));
    assertEquals(List.of(address("other"), address("club")), addresses());
  }

  /** The reader of the file finds the second of two that are the same. */
  @Test
  void theSameAddressTwiceIsToldUnderTheSecond() {
    open(TEAM + CLUB);
    add();
    write(2, "webcal://TEAM.test/Zqx/home.ics?key=Zqx");
    String twice = messages.text("preferences.problem.address-twice");
    HeadlessFx.run(() -> {
      assertFalse(said(rows().get(0)).contains(twice));
      assertTrue(said(rows().get(2)).contains(twice));
    });
    assertEquals(2, addresses().size());
    write(1, address("team"));
    HeadlessFx.run(() -> {
      assertFalse(said(rows().get(0)).contains(twice));
      assertTrue(said(rows().get(1)).contains(twice));
    });
    assertEquals(List.of(address("team"), address("club")), addresses());
  }

  @Test
  void removingOneTakesItsTableAndNothingElse() {
    String rest = "# Of the chess club\n" + CLUB + "# Kept\nrefresh_minutes = 90\n";
    open("calendar.note_line = false # a note\n\n" + TEAM + "\n" + rest);
    HeadlessFx.run(
        buttons(rows().getFirst(), messages.text("preferences.subscription.remove", "Team"))
                .getFirst()
            ::fire);
    await("one row", () -> rows().size() == 1);
    settle();
    String now = files.read(files.preferencesFile());
    assertTrue(now.contains(rest), now);
    assertTrue(now.contains("calendar.note_line = false # a note\n"), now);
    assertFalse(now.contains("team.test"), now);
    // The fields are those of the calendar that is left.
    write(() -> field(0, TextField.class, "name"), "Chess");
    assertEquals(List.of("Chess"), names());
  }

  @Test
  void theOnlyOneCanBeRemovedAsSoonAsItIsAdded() {
    open("");
    String before = files.read(files.preferencesFile());
    add();
    write(0, address("team"));
    assertEquals(List.of(address("team")), addresses());
    HeadlessFx.run(
        buttons(rows().getFirst(), messages.text("preferences.subscription.remove", "team.test"))
                .getFirst()
            ::fire);
    settle();
    assertEquals(before.strip(), files.read(files.preferencesFile()).strip());
    HeadlessFx.run(() -> assertEquals(List.of(), rows()));
  }

  private List<String> names() {
    return written().subscriptions().stream().map(one -> one.name().orElseThrow()).toList();
  }

  @Test
  void theOrderIsChangedWithTheButtonsAndWhatIsNotSavedStays() {
    open(TEAM + CLUB);
    add();
    write(2, "nonsense");
    HeadlessFx.run(
        buttons(rows().getFirst(), messages.text("preferences.order.down", "Team")).getFirst()
            ::fire);
    await("moved", () -> names().equals(List.of("Chess club", "Team")));
    settle();
    HeadlessFx.run(() -> {
      assertEquals("Team", said(rows().get(1)).lines().findFirst().orElseThrow());
      assertTrue(said(rows().get(2)).contains(messages.text("preferences.problem.whole-address")));
    });
    write(() -> field(1, TextField.class, "name"), "My team");
    assertEquals(List.of("Chess club", "My team"), names());
  }

  /** Where nobody writes in it, no more than its host is there, for the eye or for the ear. */
  @Test
  void anAddressIsWholeOnlyInItsFieldWithTheKeyboard() {
    open(TEAM + CLUB);
    add();
    write(2, "webcal://me:Zqx@garden.test/Zqx");
    HeadlessFx.run(() -> {
      assertEquals("https://team.test/…", address(0).getText());
      assertEquals("webcal://…", address(2).getText());
      assertHidden();
      address(0).requestFocus();
      assertEquals(address("team"), address(0).getText());
      assertEquals("https://club.test/…", address(1).getText());
      address(0).selectAll();
    });
    // What was written before it was hidden does not come back as the address.
    HeadlessFx.run(() -> {
      address(0).setText(address("team") + "&more");
      for (int i = 0; i < 5; i++) {
        address(0).undo();
        assertFalse(address(0).getText().contains("…"), address(0).getText());
      }
      address(0).setText(address("team"));
      address(1).requestFocus();
      address(0).selectAll();
      assertFalse(address(0).getSelectedText().contains("Zqx"));
      scene.lookup(".preference-page").requestFocus();
      assertHidden();
    });
    settle();
    assertEquals(List.of(address("team"), address("club")), addresses());
    HeadlessFx.run(this::assertHidden);
  }

  private void assertHidden() {
    String all =
        String.join(
            "\n",
            seen(scene.getRoot())
                .flatMap(node ->
                    Stream.of(
                        said(node),
                        node.getAccessibleText(),
                        node.getAccessibleHelp(),
                        node.queryAccessibleAttribute(AccessibleAttribute.TEXT),
                        node instanceof Control control
                                && control.getTooltip() instanceof Tooltip tooltip
                            ? tooltip.getText()
                            : null))
                .filter(Objects::nonNull)
                .map(Object::toString)
                .toList());
    assertTrue(all.contains("https://team.test/…"));
    assertFalse(all.toLowerCase(Locale.ROOT).contains(SECRET), all);
  }

  /** A field is left when the window is, and its address is masked then, too. */
  @Test
  void anAddressIsWrittenWhenTheWindowIsClosed() {
    open("");
    add();
    HeadlessFx.run(() -> {
      address(0).setText(address("team"));
      preferences.close();
    });
    await("closed", () -> !preferences.stage().isShowing());
    assertEquals(List.of(address("team")), addresses());
  }

  @ParameterizedTest
  @EnumSource
  void calendarsByAddressInTheirStates(Language spoken) {
    language = spoken;
    open(TEAM + CLUB);
    awaitSaid(ADDRESSES, messages.text("calendar.subscription.reason.no-network"));
    await("boxes", () -> boxes(ADDRESSES).size() == 2);
    add();
    write(2, "http://garden.test/home.ics");
    HeadlessFx.run(() -> address(0).requestFocus());
    scrollTo(ADDRESSES);
    picture("addresses");
    HeadlessFx.show(preferences.stage(), 720, 1000);
    scrollTo(ADDRESSES);
    picture("addresses-narrow");
    HeadlessFx.run(() -> {
      ScrollPane scroll = (ScrollPane) scene.lookup(".page-scroll");
      scroll.setVvalue(scroll.getVvalue() + 0.3);
    });
    HeadlessFx.awaitLayout(scene);
    picture("addresses-narrow-below");
  }

  // --- Calendar files, and what is shown ---------------------------------------

  @ParameterizedTest
  @EnumSource
  void theFilesAreCountedWithTheirRemindersAndTheirFaults(Language spoken) {
    language = spoken;
    files.write(
        files.home().resolve("calendars").resolve("home.ics"),
        calendar(
                event("Dentist")
                    + task("Parcel")
                    + "BEGIN:VTODO\r\nDUE;TZID=Nowhere/Town:20240229T100000\r\n"
                    + "RRULE:FREQ=DAILY\r\nSUMMARY:Water\r\nEND:VTODO\r\n")
            .getBytes(StandardCharsets.UTF_8));
    open(FILES);
    awaitSaid(CALENDAR_FILES, messages.count("calendar.files.unread", 1));
    HeadlessFx.run(() -> {
      String said = said(card(CALENDAR_FILES));
      assertTrue(said.contains(messages.count("calendar.files.events", 1)), said);
      assertTrue(said.contains(messages.count("calendar.subscription.reminders", 2)), said);
      assertTrue(said.contains(messages.count("calendar.files.repeated-reminders", 1)), said);
      assertTrue(said.contains(messages.count("calendar.files.unknown-reminder-zones", 1)), said);
    });
    // The diagnostics count the same.
    Map<String, String> facts =
        DiagnosticFacts.calendarFiles(HeadlessFx.call(() -> workbench.otherCalendars().files()))
            .stream()
            .collect(Collectors.toMap(fact -> fact.name(), fact -> fact.value().toString()));
    assertEquals("2", facts.get("calendar.reminders"));
    assertEquals("2", facts.get("calendar.reminders.not-understood"));
    assertEquals("0", facts.get("calendar.events.not-understood"));
    scrollTo(CALENDAR_FILES);
    picture("files");
    HeadlessFx.show(preferences.stage(), 720, 1000);
    scrollTo(CALENDAR_FILES);
    picture("files-narrow");
  }

  @Test
  void whatIsShownIsWritten() {
    open(EVENTS);
    HeadlessFx.run(() -> flag("merge_duplicates").fire());
    settle();
    assertFalse(written().mergeDuplicates());
    assertTrue(files.read(files.preferencesFile()).contains("merge_duplicates = false"));
  }

  /** The reader of the file has the bounds, and its words are under the field. */
  @Test
  void numbersKeepTheirBounds() {
    open(REMINDERS + TEAM);
    write(() -> input("reminders.late_days"), "3661");
    HeadlessFx.run(() -> assertTrue(said(card(SYSTEM_REMINDERS)).contains("3660")));
    assertEquals(CalendarPreferences.DEFAULTS.reminders(), written().reminders());
    write(() -> input("reminders.late_days"), "0");
    assertEquals(0, written().reminders().lateDays());

    for (String wrong : List.of("4", "10081")) {
      write(() -> field(0, TextField.class, "refresh_minutes"), wrong);
      assertEquals(60, written().subscriptions().getFirst().refreshMinutes());
    }
    write(() -> field(0, TextField.class, "refresh_minutes"), "5");
    assertEquals(5, written().subscriptions().getFirst().refreshMinutes());
  }

  // --- The keyboard, and the end -------------------------------------------------

  /** From the first switch on, the Tab key goes down the page and comes to every control. */
  @Test
  void theTabKeyFollowsTheCards() {
    open(EVENTS + REMINDERS + TEAM);
    await("boxes", () -> boxes(SYSTEM).size() == 3 && boxes(ADDRESSES).size() == 1);
    HeadlessFx.run(() -> flag("system_events").requestFocus());
    int last = SYSTEM;
    int steps = 0;
    Set<Integer> met = new TreeSet<>();
    while (last < CHECK && steps++ < 80) {
      HeadlessFx.type(KeyCode.TAB);
      int at = HeadlessFx.call(() -> cardOf(scene.getFocusOwner()));
      assertTrue(at >= last, "from card " + last + " to " + at);
      last = at;
      met.add(at);
    }
    assertEquals(Set.of(SYSTEM, SYSTEM_REMINDERS, ADDRESSES, CALENDAR_FILES, SHOWN, CHECK), met);
  }

  private int cardOf(Node node) {
    List<Node> cards = scene.getRoot().lookupAll(".preference-block").stream().toList();
    return Stream.iterate(node, Objects::nonNull, Node::getParent)
        .filter(cards::contains)
        .map(cards::indexOf)
        .findFirst()
        .orElse(-1);
  }

  /** What the sources tell after the window is closed reaches no page that nobody sees. */
  @Test
  void aClosedWindowFollowsTheSourcesNoMore() {
    open(EVENTS);
    await("boxes", () -> boxes(SYSTEM).size() == 3);
    Node card = HeadlessFx.call(() -> card(SYSTEM));
    HeadlessFx.run(preferences::close);
    await("closed", () -> !preferences.stage().isShowing());
    calendar.withCalendars(info("Alone", CalendarInfo.Kind.EVENTS, "Home"));
    calendar.change();
    await(
        "the panel follows",
        () ->
            workbench.calendarsPanel().linesProperty().get().sources().getFirst().lines().size()
                == 1);
    HeadlessFx.run(() -> {
      assertTrue(said(card).contains("Town"));
      preferences.show();
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      assertNotEquals(card, card(SYSTEM));
      assertTrue(said(card(SYSTEM)).contains("Alone"));
    });
  }
}
