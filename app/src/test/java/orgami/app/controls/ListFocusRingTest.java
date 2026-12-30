package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.geometry.Bounds;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderStroke;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.ViewRows;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** A list that has the keyboard shows it: by its current row, and by itself without one. */
@ExtendWith(HeadlessFx.class)
class ListFocusRingTest {
  private final Messages messages = Messages.load(Language.ENGLISH);
  private final Button before = HeadlessFx.call(() -> new Button("Before"));
  private Scene scene;

  /** Shows a list after a button that has the keyboard. */
  private void show(Control list) {
    VBox root =
        HeadlessFx.call(() -> {
          VBox.setVgrow(list, Priority.ALWAYS);
          return new VBox(8, before, list);
        });
    scene = Snapshots.show(root, 420, 260);
    HeadlessFx.run(before::requestFocus);
    HeadlessFx.awaitLayout(scene);
  }

  private void assertRing(Control list, boolean shown) {
    HeadlessFx.awaitLayout(scene);
    assertEquals(shown, HeadlessFx.call(() -> ring(list).isVisible()));
  }

  private static Region ring(Control list) {
    return (Region) list.lookup(".list-focus-ring");
  }

  private AgendaListView agenda(String text) {
    Preferences preferences = SampleAgenda.preferences();
    AgendaList rows =
        new ViewRows(preferences, messages, SampleAgenda.TODAY)
            .of(
                SampleAgenda.evaluate(
                    SampleAgenda.view("todo:any", NamedGroup.NONE),
                    SampleAgenda.outline(preferences, text)));
    return HeadlessFx.call(() -> {
      AgendaListView list = new AgendaListView(messages);
      list.show(rows);
      return list;
    });
  }

  @Test
  void anAgendaListHasItUntilARowIsTheCurrentOne() {
    AgendaListView list = agenda("* TODO Walk\n* TODO Read\n");
    show(list);
    assertRing(list, false);
    Bounds row = HeadlessFx.call(() -> list.lookup(".entry-row").getBoundsInParent());
    HeadlessFx.type(KeyCode.TAB);
    assertRing(list, true);
    Snapshots.save("list-focus-no-row", scene);
    HeadlessFx.run(() -> {
      assertTrue(list.isFocused());
      assertEquals(row, list.lookup(".entry-row").getBoundsInParent(), "nothing moves");
      Bounds ring = ring(list).localToParent(ring(list).getBoundsInLocal());
      assertTrue(
          list.getLayoutBounds().contains(ring), ring + " in the list, " + list.getLayoutBounds());
    });
    HeadlessFx.type(KeyCode.DOWN);
    assertRing(list, false);
    assertTrue(HeadlessFx.call(() -> list.leadRow().isPresent()));
  }

  /** The button before it has the ring of all controls, to compare with. */
  @Test
  void itIsTheRingOfTheOtherControls() {
    AgendaListView list = agenda("");
    show(list);
    HeadlessFx.type(KeyCode.TAB);
    assertRing(list, true);
    Snapshots.save("list-focus-empty", scene);
    HeadlessFx.awaitLayout(scene);
    BorderStroke own = HeadlessFx.call(() -> ring(list).getBorder().getStrokes().getFirst());
    HeadlessFx.type(KeyCode.TAB);
    assertRing(list, false);
    HeadlessFx.run(() -> {
      assertTrue(before.isFocusVisible());
      before.applyCss();
      BorderStroke usual = before.getBorder().getStrokes().getFirst();
      assertEquals(usual.getTopStroke(), own.getTopStroke());
      assertEquals(usual.getWidths(), own.getWidths());
    });
  }

  @Test
  void aListOfJavaFxHasItToo() {
    ListView<String> list =
        HeadlessFx.call(() -> {
          ListView<String> made = new ListView<>();
          made.getItems().setAll("One", "Two");
          ListFocusRing.on(made);
          return made;
        });
    show(list);
    assertRing(list, false);
    HeadlessFx.type(KeyCode.TAB);
    assertRing(list, true);
    HeadlessFx.type(KeyCode.DOWN);
    assertFalse(HeadlessFx.call(() -> list.getSelectionModel().isEmpty()));
    assertRing(list, false);
  }

  /** The pointer needs no ring, as on the other controls. */
  @Test
  void aClickBesideTheRowsShowsNone() {
    AgendaListView list = agenda("* TODO Walk\n");
    show(list);
    HeadlessFx.click(list);
    assertTrue(HeadlessFx.call(list::isFocused));
    assertRing(list, false);
  }
}
