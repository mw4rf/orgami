package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.testing.FakeEventSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.Backlinks;
import orgami.engine.preferences.PreferencePath;

/** What a reminder of the system asks of the window, from each place where a day lists it. */
@ExtendWith(HeadlessFx.class)
class JournalRemindersTest {
  private static final LocalDate TODAY = JournalDays.TODAY;
  private static final SystemReminder CALL =
      SystemReminder.at("Call the mill", TODAY.atTime(14, 0), "House");

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private final List<SystemReminder> shown = new ArrayList<>();
  private final List<String> others = new ArrayList<>();
  private final List<Node> places = new ArrayList<>();
  private TestWorkspace files;
  private SessionState state;
  private JournalPage page;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.write("a.org", "* TODO Walk\nSCHEDULED: <2027-02-03 Wed 10:00>\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    state = files.open().stateProperty().get();
    page =
        HeadlessFx.call(() -> {
          JournalPage made =
              new JournalPage(
                  TestWorkspace.background(),
                  messages,
                  new Commands(messages, Map.of()),
                  () -> LocalDateTime.parse(JournalDays.NOW),
                  Set.of(),
                  new PaneOwner(),
                  new PageOwner());
          new JournalNote(messages, made, new Commands(messages, Map.of()), new NoteOwner());
          made.setEvents(new FakeEventSource().with(CALL));
          return made;
        });
  }

  @AfterEach
  void close() {
    files.close();
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(JournalRemindersTest::all))
        : Stream.of(node);
  }

  private static Node line(Node in) {
    return HeadlessFx.call(() ->
        all(in)
            .filter(node -> node.getStyleClass().contains("day-reminder"))
            .findFirst()
            .orElseThrow());
  }

  private void assertShown(int times) {
    assertEquals(Collections.nCopies(times, CALL), shown);
    assertEquals(List.of(), others, "nothing else is asked for");
  }

  @Test
  void aLineOfTheJournalShowsItAndSelectsNothing() {
    Scene scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(page)), 1000, 800);
    HeadlessFx.run(() -> page.show(TODAY, Filter.NONE, state, Optional.empty()));
    HeadlessFx.waitUntil("page", page::isReady);
    HeadlessFx.awaitLayout(scene);
    Node line = line(page);
    HeadlessFx.click(line);
    assertShown(1);
    assertSame(line, places.getFirst());
    HeadlessFx.click(HeadlessFx.call(() -> line.lookup(".reminder-mark")));
    assertShown(2);
    assertEquals(List.of(), HeadlessFx.call(page::selectedEntries));
  }

  @Test
  void theHoursShowItByAClickAndByEnter() {
    Scene scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(page)), 1000, 800);
    HeadlessFx.run(() -> {
      page.hours().onProperty().set(true);
      page.show(TODAY, Filter.NONE, state, Optional.empty());
    });
    HeadlessFx.waitUntil("page", page::isReady);
    HeadlessFx.awaitLayout(scene);
    Node chip =
        HeadlessFx.call(() ->
            all(page.hours().grid())
                .filter(node -> node.getStyleClass().contains("entry-chip") && node.isVisible())
                .filter(node -> node.getAccessibleText().contains("Call the mill"))
                .findFirst()
                .orElseThrow());
    HeadlessFx.click(chip);
    assertShown(1);
    HeadlessFx.type(KeyCode.ENTER);
    assertShown(2);
    assertEquals(List.of(), HeadlessFx.call(page::selectedEntries));
    // It is in its part too, as that is where all of them are.
    assertTrue(line(page).isVisible());
  }

  @Test
  void theLinesOfADayInTheAgendaShowItByAClickAndByEnter() {
    DayGlance glance =
        HeadlessFx.call(() ->
            new DayGlance(
                TestWorkspace.background(),
                messages,
                new Label("title"),
                () -> LocalDateTime.parse(JournalDays.NOW),
                page,
                false,
                new GlanceOwner(),
                () -> {}));
    Scene scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(glance)), 360, 600);
    HeadlessFx.run(() -> glance.show(TODAY, Filter.NONE, state, () -> {}));
    HeadlessFx.waitUntil("glance", glance::isReady);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(line(glance));
    assertShown(1);
    HeadlessFx.run(() -> glance.lookup(".day-glance-lines").requestFocus());
    HeadlessFx.type(KeyCode.END, KeyCode.ENTER);
    assertShown(2);
    HeadlessFx.type(KeyCode.SPACE);
    assertShown(3);
  }

  // --- Who is asked -----------------------------------------------------------

  private final class GlanceOwner implements DayGlance.Owner {
    @Override
    public void goTo(EntryInfo entry, LocalDate day) {
      others.add("go");
    }

    @Override
    public void toggle(EntryInfo entry) {
      others.add("toggle");
    }

    @Override
    public void showEvent(SystemEvent event, Node place) {
      others.add("event");
    }

    @Override
    public void showReminder(SystemReminder reminder, Node place) {
      shown.add(reminder);
      places.add(place);
    }
  }

  private final class PageOwner implements JournalPage.Owner {
    @Override
    public void goTo(LocalDate day) {
      others.add("go");
    }

    @Override
    public void leave(Runnable then) {
      then.run();
    }

    @Override
    public void selected() {}

    @Override
    public void toggle(EntryInfo entry) {
      others.add("toggle");
    }

    @Override
    public void showMenu(EntryInfo entry, Node place) {
      others.add("menu");
    }

    @Override
    public void showEvent(SystemEvent event, Node place) {
      others.add("event");
    }

    @Override
    public void showReminder(SystemReminder reminder, Node place) {
      shown.add(reminder);
      places.add(place);
    }

    @Override
    public JournalPage.Note note(LocalDate day, SessionState state) {
      return new JournalPage.Note.None();
    }

    @Override
    public boolean countsClosed() {
      return false;
    }

    @Override
    public void open(UnderNote.Target target) {
      others.add("open");
    }
  }

  private final class NoteOwner implements JournalNote.Owner {
    @Override
    public void leave(Runnable then) {
      then.run();
    }

    @Override
    public Optional<PageContent> draft(LocalDate day, SessionState state) {
      return Optional.empty();
    }

    @Override
    public void add(LocalDate day, String text, Consumer<Boolean> done) {
      others.add("add");
    }

    @Override
    public void askAgain(LocalDate day, String text) {}

    @Override
    public void openInWiki(PageSubject note) {}

    @Override
    public void showSource(PageSubject note) {}

    @Override
    public void carryOver() {}

    @Override
    public void showSetting(PreferencePath key) {}
  }

  private final class PaneOwner implements PagePane.Owner {
    @Override
    public void request(PageRequest request) {
      others.add("request");
    }

    @Override
    public void open(Path file, Optional<EntryInfo> entry) {
      others.add("open");
    }

    @Override
    public void openLinked(Path file, Optional<EntryInfo> entry) {
      others.add("open");
    }

    @Override
    public Optional<Backlinks> backlinks(WorkspaceContent content) {
      return Optional.empty();
    }
  }
}
