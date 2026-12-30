package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.Background;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ViewRows;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.Views;
import orgami.engine.view.WorkspaceAgenda;

/** Today with habits. SampleAgenda.TODAY is 2 December 2026, a Wednesday. */
@ExtendWith(HeadlessFx.class)
class HabitRowTest {
  private static final LocalDate TODAY = SampleAgenda.TODAY;
  private static final String HABITS =
      """
      * TODO [#A] Write to the bank :home:
      SCHEDULED: <2026-12-02 Wed 10:00>
      * TODO Run for half an hour :health:
      SCHEDULED: <2026-12-01 Tue .+2d/4d>
      :PROPERTIES:
      :STYLE: habit
      :END:
      :LOGBOOK:
      - State "DONE"       from "TODO"       [2026-11-29 Sun 08:00]
      - State "DONE"       from "TODO"       [2026-11-27 Fri 08:00]
      - State "DONE"       from "TODO"       [2026-11-26 Thu 08:00]
      - State "DONE"       from "TODO"       [2026-11-20 Fri 08:00]
      - State "DONE"       from "TODO"       [2026-11-18 Wed 08:00]
      - State "DONE"       from "TODO"       [2026-11-16 Mon 08:00]
      :END:
      * TODO Water the plants
      SCHEDULED: <2026-11-28 Sat .+1w>
      :PROPERTIES:
      :STYLE: habit
      :END:
      """;

  @Test
  void aHabitHasAColumnForEachDay() {
    Scene scene = show(list(HABITS, Language.ENGLISH), 1000);

    HeadlessFx.run(() -> {
      List<EntryRowNode> rows = rows(scene);
      assertEquals(3, rows.size());
      assertTrue(rows.getFirst().lookupAll(".habit-graph").isEmpty());
      HabitGraphNode graph = graph(rows, "Run for half an hour");
      assertTrue(graph.isVisible());
      List<Node> days = graph.getChildrenUnmodifiable().stream().filter(Node::isVisible).toList();
      assertEquals(28, days.size());
      // From 11 November on.
      assertEquals("5 7 9 15 16 18", places(days, "done"));
      assertEquals("21", places(days, "today"));
      // The pixels of every day are whole, and none is lost.
      assertEquals(
          List.of(days.getFirst().getLayoutBounds().getWidth()),
          days.stream().map(day -> day.getLayoutBounds().getWidth()).distinct().toList());
    });
    Snapshots.save("habits", scene);
  }

  /** Only a row with a graph gives the room of its title for it. */
  @Test
  void theTitlesOfTheOtherRowsKeepTheirRoom() {
    AgendaList list = list(HABITS, Language.ENGLISH);
    RowLayout layout = RowLayout.of(1000, 13, 50, 80, list);

    assertEquals(28 * 6, layout.habitWidth());
    assertEquals(layout.titleEnd(), layout.titleEnd(false));
    assertEquals(layout.habitX() - RowLayout.GAP, layout.titleEnd(true));
    for (double width = 300; width <= 1500; width += 7) {
      RowLayout any = RowLayout.of(width, 13, 50, 80, list);
      assertTrue(
          any.titleEnd(true) - any.titleX() >= Math.min(RowLayout.MIN_TITLE * 13, width - 300),
          "title at width " + width);
      assertTrue(any.habitWidth() == 0 || any.habitX() + any.habitWidth() <= any.titleEnd());
    }
    assertEquals(0, RowLayout.of(350, 13, 50, 80, list).habitWidth());
  }

  @Test
  void aNarrowListHasNoGraph() {
    Scene scene = show(list(HABITS, Language.ENGLISH), 350);

    HeadlessFx.run(() -> {
      HabitGraphNode graph = graph(rows(scene), "Run for half an hour");
      assertFalse(graph.isVisible());
    });
  }

  /** Only its title is pale, as in Org, which dims the line before it draws the graph. */
  @Test
  void aHabitThatHasToWaitKeepsTheColoursOfItsGraph() {
    String text = HABITS.replace("* TODO Water", "** TODO Lace the shoes\n* TODO Water");
    Scene free = show(list(text, Language.ENGLISH), 1000);
    List<Background> expected =
        HeadlessFx.call(() -> colours(graph(rows(free), "Run for half an hour")));

    Scene waiting = show(list("todo.enforce_dependencies = true\n", text, Language.ENGLISH), 1000);
    HeadlessFx.run(() -> {
      HabitGraphNode graph = graph(rows(waiting), "Run for half an hour");
      assertTrue(((EntryRowNode) graph.getParent()).row().blocked());
      assertTrue(graph.isVisible());
      assertEquals(expected, colours(graph));
    });
    Snapshots.save("habits-blocked", waiting);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "ENGLISH | Run for half an hour | Habit: done on 6 days of the last 21, due today",
        "ENGLISH | Water the plants | Habit: done on 0 days of the last 21, due today",
        "FRENCH | Run for half an hour | Habitude : faite 6 jours sur les 21 derniers, à faire"
            + " aujourd’hui",
        "FRENCH | Water the plants | Habitude : faite 0 jour sur les 21 derniers, à faire"
            + " aujourd’hui",
      })
  void aScreenReaderSaysTheGraph(Language language, String title, String said) {
    assertTrue(
        row(list(HABITS, language), title).orElseThrow().description().contains(", " + said));
  }

  @Test
  void aHabitOfAnotherDayIsNotDue() {
    String all = "[agenda.habit]\nshow_all_today = true\npreceding_days = 0\n";
    String text = HABITS.replace("2026-11-28 Sat", "2026-12-05 Sat");

    assertEquals(
        Optional.empty(), row(list(HABITS.replace("11-28", "12-05"), Language.ENGLISH), "Water"));
    EntryRow row = row(list(all, text, Language.ENGLISH), "Water the plants").orElseThrow();
    assertTrue(row.description().contains(", Habit: not due yet"), "without past days");
  }

  // --- Helpers ---------------------------------------------------------------

  private static AgendaList list(String text, Language language) {
    return list("", text, language);
  }

  private static AgendaList list(String settings, String text, Language language) {
    Preferences preferences = new PreferencesReader().read(settings).preferences();
    List<FileOutline> files = List.of(SampleAgenda.outline(preferences, text));
    return new ViewRows(preferences, Messages.load(language), TODAY)
        .of(
            new ViewEvaluator(preferences, WorkspaceAgenda.of(files, preferences.agenda()))
                .evaluate(Views.of(preferences).getFirst(), files, TODAY));
  }

  private static Optional<EntryRow> row(AgendaList list, String title) {
    return list.items().stream()
        .filter(EntryRow.class::isInstance)
        .map(EntryRow.class::cast)
        .filter(row -> row.plainTitle().equals(title))
        .findFirst();
  }

  private static Scene show(AgendaList list, double width) {
    AgendaListView view =
        HeadlessFx.call(() -> {
          AgendaListView made = new AgendaListView(Messages.load(Language.ENGLISH));
          made.show(list);
          return made;
        });
    return Snapshots.show(new StackPane(view), width, 200);
  }

  private static List<EntryRowNode> rows(Scene scene) {
    return scene.getRoot().lookupAll(".entry-row").stream()
        .filter(Node::isVisible)
        .map(EntryRowNode.class::cast)
        .filter(node -> node.row() != null)
        .toList();
  }

  private static HabitGraphNode graph(List<EntryRowNode> rows, String title) {
    return rows.stream()
        .filter(row -> row.row().plainTitle().equals(title))
        .map(row -> (HabitGraphNode) row.lookup(".habit-graph"))
        .findFirst()
        .orElseThrow();
  }

  private static List<Background> colours(HabitGraphNode graph) {
    return graph.getChildrenUnmodifiable().stream()
        .map(day -> ((Region) day).getBackground())
        .toList();
  }

  /** Returns the numbers of the days that have a pseudo-class. */
  private static String places(List<Node> days, String style) {
    return days.stream()
        .filter(day -> day.getPseudoClassStates().contains(PseudoClass.getPseudoClass(style)))
        .map(day -> Integer.toString(days.indexOf(day)))
        .collect(Collectors.joining(" "));
  }
}
