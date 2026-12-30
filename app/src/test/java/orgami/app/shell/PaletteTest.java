package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.InterfacePreferences;

/** The command palette over the window (plan/UI.md §4). */
@ExtendWith(HeadlessFx.class)
class PaletteTest {
  private MainWindow window;
  private Scene scene;

  private void show(Messages messages) {
    window =
        HeadlessFx.call(() ->
            new MainWindow(
                StageStyle.EXTENDED,
                () -> false,
                InterfacePreferences.DEFAULTS,
                messages,
                new Commands(messages, Map.of()),
                WindowState.DEFAULT));
    scene = HeadlessFx.call(() -> window.stage().getScene());
    HeadlessFx.show(window.stage(), 1000, 640);
  }

  private void show() {
    show(Messages.load(Language.ENGLISH));
  }

  private void open() {
    HeadlessFx.typeShortcut(KeyCode.K);
    HeadlessFx.awaitLayout(scene);
    assertTrue(isOpen());
  }

  private boolean isOpen() {
    return HeadlessFx.call(() -> scene.lookup(".palette") != null);
  }

  @SuppressWarnings("unchecked")
  private ListView<PaletteItem> list() {
    return (ListView<PaletteItem>) scene.lookup(".palette-list");
  }

  private List<String> titles() {
    return HeadlessFx.call(() -> list().getItems().stream().map(PaletteItem::title).toList());
  }

  private String selected() {
    return HeadlessFx.call(() -> list().getSelectionModel().getSelectedItem().title());
  }

  private void write(String text) {
    HeadlessFx.run(() -> ((TextField) scene.lookup(".palette-field")).setText(text));
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<MenuItem> items(MenuItem item) {
    return item instanceof Menu menu
        ? menu.getItems().stream().flatMap(PaletteTest::items)
        : Stream.of(item).filter(leaf -> !(leaf instanceof SeparatorMenuItem));
  }

  /** In a menu inside a menu the item leaves out what the name of its menu says. */
  private static String title(MenuItem item, Language language) {
    Menu parent = item.getParentMenu();
    return parent.getParentMenu() != null
        ? parent.getText() + (language == Language.FRENCH ? "\u00a0: " : ": ") + item.getText()
        : item.getText();
  }

  @Test
  void everyActionOfTheMenuBarAndOfTheRegistryIsInThePalette() {
    for (Language language : Language.values()) {
      show(Messages.load(language));
      open();
      Map<String, PaletteItem> palette =
          HeadlessFx.call(() ->
              list().getItems().stream()
                  .collect(Collectors.toMap(PaletteItem::title, item -> item)));
      HeadlessFx.run(() -> {
        // With every item: elsewhere the system has Quit in a menu of its own.
        MenuBar bar =
            MenuBars.of(
                window.commands(),
                Messages.load(language),
                () -> false,
                new Scene(new BorderPane()));
        Set<String> menu =
            bar.getMenus().stream()
                .flatMap(PaletteTest::items)
                .map(item -> title(item, language))
                .collect(Collectors.toSet());
        assertTrue(
            menu.size() > Stream.of(CommandId.values()).filter(id -> !id.isOptional()).count());
        assertEquals(menu, palette.keySet());
        for (Command command : window.commands().all()) {
          PaletteItem item = palette.get(command.title());
          assertEquals(command.present().get(), item != null, command.id().action());
          if (item == null) {
            continue;
          }
          assertEquals(command.shortcut(), item.shortcut());
          assertEquals(!command.disabled().get(), item.available());
        }
      });
      HeadlessFx.run(window.stage()::close);
    }
  }

  @Test
  void whatIsTypedFiltersAndEnterRunsWhatIsChosen() {
    show();
    open();
    // The first one that can be run, not the first one.
    assertEquals("New Entry…", titles().getFirst());
    assertEquals("Close Window", selected());
    Snapshots.save("palette", scene);

    HeadlessFx.type(KeyCode.S, KeyCode.I, KeyCode.D, KeyCode.E);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("Show or Hide Sidebar"), titles().subList(0, 1));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
    assertFalse(isOpen());
    assertFalse(HeadlessFx.call(() -> scene.lookup(".sidebar-pane").isVisible()));

    // The commands of the search and of the focus have the last word.
    open();
    assertEquals("", HeadlessFx.call(() -> ((TextField) scene.lookup(".palette-field")).getText()));
    write("search");
    assertEquals("Search", selected());
    Snapshots.save("palette-filtered", scene);
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(HeadlessFx.call(() -> window.searchField().isFocused()));
  }

  @Test
  void whatIsDisabledIsShownWithItsReasonAndDoesNotRun() {
    show();
    AtomicInteger runs = new AtomicInteger();
    open();
    write("undo");
    PaletteItem undo = HeadlessFx.call(() -> list().getSelectionModel().getSelectedItem());
    assertFalse(undo.available());
    assertEquals("Not available in this version", undo.reason().orElseThrow());
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(isOpen());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(isOpen());

    HeadlessFx.run(() -> window.commands().on(CommandId.UNDO, runs::incrementAndGet));
    open();
    write("undo");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals(1, runs.get());
  }

  @Test
  void theKeysWalkThroughTheActions() {
    show();
    open();
    // By pages, however many actions there are: far fewer steps than one for each.
    String before = "";
    for (int pages = 0; !selected().equals(before); pages++) {
      assertTrue(pages <= titles().size() / 4, "still moving after " + pages + " pages");
      before = selected();
      HeadlessFx.type(KeyCode.PAGE_DOWN);
    }
    HeadlessFx.awaitLayout(scene);
    assertEquals(titles().getLast(), selected());
    HeadlessFx.type(KeyCode.UP);
    assertEquals(titles().get(titles().size() - 2), selected());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      Node row =
          list().lookupAll(".palette-row").stream()
              .filter(node -> ((ListCell<?>) node).isSelected())
              .findFirst()
              .orElseThrow();
      Bounds area = list().localToScene(list().getLayoutBounds());
      Bounds line = row.localToScene(row.getLayoutBounds());
      assertTrue(line.getMinY() >= area.getMinY() - 1 && line.getMaxY() <= area.getMaxY() + 1);
    });
    Snapshots.save("palette-end", scene);
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(() -> scene.lookup(".palette-field").isFocused()));
    write("zzz");
    assertEquals(List.of(), titles());
    HeadlessFx.type(KeyCode.DOWN, KeyCode.ENTER);
    assertTrue(isOpen());
  }

  @Test
  void itClosesWithItsShortcutAClickBesideItOrAnotherCommand() {
    show();
    open();
    HeadlessFx.typeShortcut(KeyCode.K);
    assertFalse(isOpen());

    open();
    Node palette = HeadlessFx.call(() -> scene.lookup(".palette"));
    HeadlessFx.run(() -> {
      var robot = new javafx.scene.robot.Robot();
      var corner = palette.localToScreen(20, 300);
      robot.mouseMove(corner);
      robot.mouseClick(javafx.scene.input.MouseButton.PRIMARY);
    });
    assertFalse(isOpen());

    open();
    HeadlessFx.typeShortcut(KeyCode.F);
    assertFalse(isOpen());
    assertTrue(HeadlessFx.call(() -> window.searchField().isFocused()));
  }

  @Test
  void theActionsOfTextFieldsApplyToTheOneThatHadTheFocus() {
    show();
    HeadlessFx.run(() -> {
      window.searchField().requestFocus();
      window.searchField().setText("words");
      window.searchField().deselect();
    });
    open();
    write("select all");
    HeadlessFx.click(HeadlessFx.call(() -> scene.lookup(".palette-row")));
    assertFalse(isOpen());
    assertEquals("words", HeadlessFx.call(() -> window.searchField().getSelectedText()));
  }

  @Test
  void inFrench() {
    show(Messages.load(Language.FRENCH));
    open();
    Snapshots.save("palette-fr", scene);
    write("aff liste");
    assertEquals("Afficher la liste", selected());
    Snapshots.save("palette-filtered-fr", scene);
  }
}
