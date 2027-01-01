package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.model.RowIntent;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeEventSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.ListPage;
import orgami.engine.view.Views;

/** The reminders of the system in the lists of a day and in the Journal. All are invented. */
@ExtendWith(HeadlessFx.class)
class SystemRemindersInListsTest {
  private static final LocalDate TODAY = JournalDays.TODAY;
  private static final Duration PATIENCE = Duration.ofSeconds(20);

  private static final SystemReminder CALL =
      SystemReminder.at("Call the mill", TODAY.atTime(14, 0), "House");
  private static final SystemReminder SEEDS = SystemReminder.onDay("Seeds", TODAY, "Errands");
  private static final SystemReminder WATERED =
      SystemReminder.onDay("Watered", TODAY, "House").withDone(Optional.of(TODAY));
  private static final SystemReminder BOOK =
      SystemReminder.onDay("Book", TODAY.minusDays(3), "Errands");
  private static final SystemReminder OLD =
      SystemReminder.onDay("Old", TODAY.minusDays(40), "Errands");

  @TempDir private Path directory;
  private final FakeEventSource source =
      new FakeEventSource().with(CALL, SEEDS, WATERED, BOOK, OLD);
  private final List<RowIntent> intents = new ArrayList<>();
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  private void entries() {
    files.write(
        "a.org",
        "* TODO Walk\nSCHEDULED: <2027-02-03 Wed>\n* TODO Paint\nSCHEDULED: <2027-02-03 Wed>\n");
  }

  /** Opens the window with the list of today. */
  private void open(String settings) {
    entries();
    preferences(settings);
    Messages messages = Messages.load(Language.ENGLISH);
    session = files.session(Optional.empty());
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
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
      workbench.list().setEvents(source);
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private static List<String> lines(AgendaListView list) {
    return fx(() ->
        list.listProperty().get().items().stream()
            .map(item ->
                switch (item) {
                  case ReminderRow row -> "o " + row.title() + " " + row.lateness();
                  case EventRow row -> "~ " + row.title();
                  case EntryRow row -> row.plainTitle();
                  default -> "-";
                })
            .map(String::strip)
            .toList());
  }

  private void awaitLines(String... wanted) {
    try {
      HeadlessFx.waitUntil("lines", PATIENCE, () -> lines(list()).equals(List.of(wanted)));
    } catch (AssertionError e) {
      assertEquals(List.of(wanted), lines(list()));
    }
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> shown(Node in, String styleClass) {
    return EntryWindow.all(in)
        .filter(node -> node.getStyleClass().contains(styleClass))
        .filter(EntryWindow::isInSight);
  }

  private static Node row(Node in, String styleClass, String title) {
    return fx(() ->
        shown(in, styleClass)
            .filter(node -> node.getAccessibleText().contains(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("not drawn")));
  }

  private static List<String> texts(Node row) {
    return fx(() ->
        EntryWindow.all(row)
            .filter(Label.class::isInstance)
            .map(Label.class::cast)
            .filter(label -> label.isVisible() && !label.getText().isEmpty())
            .map(Label::getText)
            .toList());
  }

  // --- The preferences ----------------------------------------------------------

  @Test
  void thePreferencesSayWhichOnesAListHasAndAreFollowedAtOnce() {
    open("");
    awaitLines("o Call the mill", "o Seeds", "o Book 3 days ago", "Walk", "Paint");
    change("[calendar.reminders]\nshow_done = true\n");
    awaitLines("o Call the mill", "o Seeds", "o Watered", "o Book 3 days ago", "Walk", "Paint");
    change("[calendar.reminders]\nlate_days = 0\n");
    awaitLines("o Call the mill", "o Seeds", "Walk", "Paint");
    change("[calendar]\nevents_in_lists = false\n");
    awaitLines("Walk", "Paint");
    change("");
    awaitLines("o Call the mill", "o Seeds", "o Book 3 days ago", "Walk", "Paint");
  }

  private void change(String settings) {
    preferences(settings);
    session.refresh();
  }

  // --- No entry --------------------------------------------------------------------

  @Test
  void aReminderIsNeverTheTargetOfACommand() {
    open("");
    awaitLines("o Call the mill", "o Seeds", "o Book 3 days ago", "Walk", "Paint");
    HeadlessFx.click(row(list(), "system-reminder-line", "Call the mill"));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
    assertTrue(fx(() -> window.commands().get(CommandId.SET_STATE).disabled().get()));

    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.typeShortcut(KeyCode.A);
    assertEquals(
        List.of("Walk", "Paint"),
        fx(() -> list().selectedRows().stream().map(EntryRow::plainTitle).toList()));
    // A click on one leaves the selection as it is, with the key that adds to it too.
    HeadlessFx.click(row(list(), "system-reminder-line", "Seeds"));
    HeadlessFx.click(scene, Modifier.SHORTCUT, () -> row(list(), "system-reminder-line", "Seeds"));
    assertEquals(2, fx(() -> list().selectedRows().size()));
    assertEquals(2, fx(() -> workbench.selectedEntriesProperty().get().size()));

    // The keyboard goes from the first entry to none above it.
    HeadlessFx.type(KeyCode.HOME);
    assertEquals("Walk", fx(() -> list().selectedRows().getFirst().plainTitle()));
    HeadlessFx.type(KeyCode.UP);
    assertEquals("Walk", fx(() -> list().selectedRows().getFirst().plainTitle()));
  }

  // --- What a row says and asks ------------------------------------------------------

  private ListPage page(Language language, double width, double height) {
    session = files.open();
    Messages messages = Messages.load(language);
    ListPage page =
        HeadlessFx.call(() -> new ListPage(TestWorkspace.background(), messages, intents::add));
    scene =
        Snapshots.show(
            HeadlessFx.call(() -> {
              StackPane pane = new StackPane(page.node());
              pane.getStyleClass().add("content-pane");
              return pane;
            }),
            width,
            height);
    HeadlessFx.run(() -> {
      page.setEvents(source);
      page.show(
          ListPage.Request.of(
              Views.of(session.stateProperty().get().preferences()).getFirst(),
              Filter.NONE,
              session.stateProperty().get()));
    });
    HeadlessFx.waitUntil(
        "list", () -> page.list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
    return page;
  }

  @Test
  void aClickAnywhereOnItShowsIt() {
    entries();
    preferences("");
    ListPage page = page(Language.ENGLISH, 800, 500);
    Node row = row(page.list(), "system-reminder-line", "Call the mill");
    HeadlessFx.click(row);
    assertEquals(List.of(new RowIntent.ShowReminder(CALL)), intents);
    HeadlessFx.click(fx(() -> row.lookup(".reminder-mark")));
    assertEquals(
        List.of(new RowIntent.ShowReminder(CALL), new RowIntent.ShowReminder(CALL)), intents);
    assertEquals("system reminder", fx(row::getAccessibleRoleDescription));
    assertEquals(List.of("14:00", "Call the mill", "House"), texts(row));
    Node late = row(page.list(), "system-reminder-line", "Book");
    assertEquals(List.of("Book", "3 days ago", "Errands"), texts(late));
    assertFalse(fx(() -> late.getPseudoClassStates().contains(PseudoClass.getPseudoClass("done"))));
  }

  @Test
  void oneOfSeveralCalendarsSaysSoAndNamesThemInItsTooltip() {
    entries();
    preferences("");
    FoundIn work = new FoundIn("Work", Optional.empty(), Optional.of("#cc73e1"));
    FoundIn club = new FoundIn("Club", Optional.empty(), Optional.empty());
    SystemEvent train =
        SystemEvent.timed(
            "Train",
            TODAY.atTime(10, 0),
            TODAY.atTime(11, 0),
            "Town",
            Optional.empty(),
            Optional.empty());
    SystemEvent boat =
        SystemEvent.allDay("Boat", TODAY, TODAY, "Town", Optional.empty(), Optional.empty());
    source
        .with(train.withAlso(List.of(work)), boat)
        .with(CALL.withAlso(List.of(work, club)), SEEDS);
    ListPage page = page(Language.ENGLISH, 800, 500);
    assertSeveral(row(page.list(), "event-line", "Train"), "Town", "+1", "Town, Work");
    assertSeveral(
        row(page.list(), "system-reminder-line", "Call the mill"),
        "House",
        "+2",
        "House, Work, Club");
    for (Node one :
        List.of(
            row(page.list(), "event-line", "Boat"),
            row(page.list(), "system-reminder-line", "Seeds"))) {
      assertEquals(List.of(), fx(() -> shown(one, "more-calendars").toList()));
      assertTrue(
          fx(() ->
              EntryWindow.all(one)
                  .filter(Label.class::isInstance)
                  .allMatch(label -> ((Label) label).getTooltip() == null)));
    }
  }

  private static void assertSeveral(Node row, String first, String more, String all) {
    Label label = fx(() -> (Label) shown(row, "more-calendars").findFirst().orElseThrow());
    assertEquals(more, fx(label::getText));
    // By its opacity over the stripes of an event, else by its colour.
    assertTrue(
        fx(label::getOpacity) < 1 || row.getStyleClass().contains("system-reminder-line"), "muted");
    assertEquals(all, fx(() -> label.getTooltip().getText()));
    List<String> texts = texts(row);
    assertEquals(List.of(first, more), texts.subList(texts.size() - 2, texts.size()));
    for (String name : all.split(", ")) {
      assertTrue(fx(row::getAccessibleText).contains(name), name);
    }
  }

  // --- Images -----------------------------------------------------------------------

  /** Three calendars, one that is late, one that is done and one that two calendars have. */
  private void sample(boolean french) {
    String home = french ? "Maison" : "Home";
    String work = french ? "Travail" : "Work";
    String errands = french ? "Courses" : "Errands";
    FoundIn alsoWork = new FoundIn(work, Optional.empty(), Optional.of("#cc73e1"));
    source
        .with(
            SystemEvent.allDay(
                french ? "Semaine du jardin" : "Week of the garden",
                TODAY,
                TODAY.plusDays(2),
                home,
                Optional.of("#1badf8"),
                Optional.empty()),
            SystemEvent.timed(
                    french ? "Réunion des voisins" : "Meeting of the neighbours",
                    TODAY.atTime(15, 0),
                    TODAY.atTime(16, 0),
                    home,
                    Optional.of("#1badf8"),
                    Optional.empty())
                .withAlso(List.of(alsoWork)))
        .with(
            SystemReminder.at(
                    french ? "Appeler le plombier" : "Call the plumber", TODAY.atTime(14, 0), home)
                .withColor(Optional.of("#1badf8"))
                .withAlso(List.of(alsoWork)),
            SystemReminder.onDay(french ? "Acheter des graines" : "Buy seeds", TODAY, errands)
                .withColor(Optional.of("#ff9500")),
            SystemReminder.onDay(
                    french ? "Arroser les plantes" : "Water the plants", TODAY, errands)
                .withColor(Optional.of("#ff9500"))
                .withDone(Optional.of(TODAY)),
            SystemReminder.onDay(
                    french ? "Rendre le livre" : "Return the book", TODAY.minusDays(3), work)
                .withColor(Optional.of("#cc73e1")));
  }

  /** Some entries of the day, and its note. */
  private void garden(boolean french) {
    files.write(
        "garden.org",
        french
            ? """
            #+title: Jardin
            * TODO Visiter le chantier
            SCHEDULED: <2027-02-03 Wed 10:30-12:00>
            * TODO Comparer les devis
            SCHEDULED: <2027-02-03 Wed>
            * TODO Payer le vitrier
            DEADLINE: <2027-02-03 Wed>
            """
            : """
            #+title: Garden
            * TODO Visit the building site
            SCHEDULED: <2027-02-03 Wed 10:30-12:00>
            * TODO Compare the quotes
            SCHEDULED: <2027-02-03 Wed>
            * TODO Pay the glazier
            DEADLINE: <2027-02-03 Wed>
            """);
    files.write(
        "days/2027-02-03.org",
        french
            ? "#+title: 2027-02-03\nDu givre sur les vitres ce matin.\n"
            : "#+title: 2027-02-03\nFrost on the panes this morning.\n");
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void imagesOfTheList(Language language) {
    boolean french = language == Language.FRENCH;
    garden(french);
    preferences("[calendar.reminders]\nshow_done = true\n");
    sample(french);
    ListPage page = page(language, 860, 620);
    assertEquals(4, fx(() -> shown(page.list(), "system-reminder-line").count()));
    String name = "system-reminders-list-" + (french ? "fr" : "en");
    Snapshots.save(name, scene);
    audit(name, scene, page.node());
    HeadlessFx.run(() -> {
      scene.getWindow().setWidth(330);
    });
    HeadlessFx.awaitLayout(scene);
    Snapshots.save(name + "-narrow", scene);
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void imagesOfTheJournal(Language language) {
    boolean french = language == Language.FRENCH;
    files.layout = Optional.empty();
    garden(french);
    files.preferences(JournalDays.preferences(files, "[calendar.reminders]\nshow_done = true\n"));
    sample(french);
    JournalWindow at = new JournalWindow(files, Messages.load(language));
    at.open(1000, 900);
    try {
      HeadlessFx.run(() -> {
        at.page().setEvents(source);
        at.page().showEvents();
      });
      HeadlessFx.waitUntil("reminders", () -> shown(at.page(), "day-reminder").count() == 4);
      at.awaitPage();
      assertSeveral(
          row(at.page(), "day-reminder", french ? "plombier" : "plumber"),
          french ? "Maison" : "Home",
          "+1",
          french ? "Maison, Travail" : "Home, Work");
      String name = "system-reminders-journal-" + (french ? "fr" : "en");
      Snapshots.save(name, at.scene);
      audit(name, at.scene, fx(() -> at.scene.getRoot().lookup(".day-reminder").getParent()));
      at.run(CommandId.TOGGLE_JOURNAL_HOURS);
      HeadlessFx.awaitLayout(at.scene);
      Snapshots.save(name + "-hours", at.scene);
    } finally {
      at.close();
    }
  }

  /** The new lines have their names and their contrast. */
  private static void audit(String name, Scene scene, Node lines) {
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(() -> audit.readNames(name, lines));
    audit.measure(name, scene, () -> lines);
    AccessibilityBaseline.check(name, audit);
  }
}
