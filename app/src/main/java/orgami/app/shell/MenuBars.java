package orgami.app.shell;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.Scene;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.platform.SystemMenu;

/** Makes the menu bar out of the registry of commands. */
final class MenuBars {
  private final Commands commands;
  private final Messages messages;

  private MenuBars(Commands commands, Messages messages) {
    this.commands = commands;
    this.messages = messages;
  }

  static MenuBar of(Commands commands, Messages messages, SystemMenu systemMenu, Scene scene) {
    MenuBars menus = new MenuBars(commands, messages);
    Menu file =
        menus.menu(
            "menu.file",
            List.of(CommandId.CAPTURE, CommandId.CHOOSE_WORKSPACE),
            List.of(CommandId.PREFERENCES),
            List.of(CommandId.CLOSE_WINDOW));
    if (!systemMenu.providesQuit()) {
      file.getItems().add(menus.item(CommandId.QUIT));
    }
    Menu edit =
        menus.menu(
            "menu.edit",
            List.of(CommandId.UNDO, CommandId.REDO),
            List.of(CommandId.SEARCH, CommandId.SAVE_SEARCH, CommandId.PALETTE));
    edit.getItems().addAll(2, menus.textItems(scene));
    MenuBar bar =
        new MenuBar(
            file,
            edit,
            menus.menu(
                "menu.entry",
                List.of(CommandId.MARK_DONE, CommandId.MARK_DONE_STOP_REPEATING),
                List.of(
                    CommandId.SCHEDULE,
                    CommandId.DEADLINE,
                    CommandId.REMOVE_SCHEDULED,
                    CommandId.REMOVE_DEADLINE),
                List.of(
                    CommandId.TAGS,
                    CommandId.ADD_NOTE,
                    CommandId.CAPTURE_HERE,
                    CommandId.OPEN_IN_EDITOR),
                List.of(CommandId.CLOCK_IN, CommandId.CLOCK_OUT, CommandId.CLOCK_CANCEL)),
            menus.menu(
                "menu.view",
                List.of(
                    CommandId.SHOW_DAY,
                    CommandId.SHOW_WEEK,
                    CommandId.SHOW_MONTH,
                    CommandId.SHOW_YEAR,
                    CommandId.SHOW_LIST),
                List.of(CommandId.GO_TODAY, CommandId.GO_BACK, CommandId.GO_FORWARD),
                List.of(CommandId.BODY_PREVIEW, CommandId.FOLD_ALL, CommandId.UNFOLD_ALL),
                List.of(CommandId.TOGGLE_SIDEBAR, CommandId.TOGGLE_INSPECTOR)),
            menus.menu("menu.window", List.of(CommandId.MINIMIZE, CommandId.FULL_SCREEN)));
    // Ignored on systems without a system menu bar.
    bar.setUseSystemMenuBar(true);
    return bar;
  }

  @SafeVarargs
  private Menu menu(String key, List<CommandId>... sections) {
    Menu menu = new Menu(messages.text(key));
    for (List<CommandId> section : sections) {
      if (!menu.getItems().isEmpty()) {
        menu.getItems().add(new SeparatorMenuItem());
      }
      section.forEach(id -> menu.getItems().add(item(id)));
    }
    return menu;
  }

  private MenuItem item(CommandId id) {
    Command command = commands.get(id);
    MenuItem item = new MenuItem();
    item.textProperty().bind(command.titleProperty());
    command.shortcut().ifPresent(item::setAccelerator);
    item.disableProperty().bind(command.disabled());
    item.setOnAction(event -> command.run());
    return item;
  }

  /**
   * The commands of text fields. They have no accelerator here: the fields handle the keys of the
   * system themselves, and a second handler could paste twice.
   */
  private List<MenuItem> textItems(Scene scene) {
    return Stream.concat(
            Stream.of(new SeparatorMenuItem()),
            Stream.of(TextAction.values()).map(action -> textItem(action, scene)))
        .toList();
  }

  private MenuItem textItem(TextAction action, Scene scene) {
    MenuItem item = new MenuItem(messages.text(action.messageKey()));
    item.disableProperty()
        .bind(
            scene
                .focusOwnerProperty()
                .map(node -> !(node instanceof TextInputControl))
                .orElse(true));
    item.setOnAction(event ->
        Optional.ofNullable(scene.getFocusOwner())
            .filter(TextInputControl.class::isInstance)
            .map(TextInputControl.class::cast)
            .ifPresent(action::run));
    return item;
  }
}
