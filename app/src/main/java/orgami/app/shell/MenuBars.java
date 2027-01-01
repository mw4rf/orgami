package orgami.app.shell;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.platform.SystemMenu;

/** Makes the menu bar out of the registry of commands. */
final class MenuBars {
  /** The names of the menus are nearer to one another. */
  private static final PseudoClass CLOSE = PseudoClass.getPseudoClass("close");

  /** They are also smaller. */
  private static final PseudoClass SMALL = PseudoClass.getPseudoClass("small");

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
            List.of(CommandId.CAPTURE, CommandId.NEW_NOTE, CommandId.CHOOSE_WORKSPACE),
            List.of(CommandId.SAVE),
            FileActions.MAKING,
            FileActions.CHANGING,
            List.of(CommandId.REVEAL_FILE, CommandId.SHOW_TRASH, CommandId.SHOW_DELETED_NOTES),
            List.of(
                CommandId.SYNC,
                CommandId.SHOW_SYNC_LOG,
                CommandId.MARK_VERSION,
                CommandId.RESOLVE_CONFLICT,
                CommandId.CHECK_CONNECTION,
                CommandId.CREATE_REPOSITORY,
                CommandId.EXPORT_CALENDAR),
            List.of(
                CommandId.EXPORT_SETTINGS, CommandId.IMPORT_SETTINGS, CommandId.RESTORE_SETTINGS),
            List.of(CommandId.COPY_REPORT, CommandId.EXPORT_REPORT),
            List.of(CommandId.PREFERENCES),
            systemMenu.providesQuit()
                ? List.of(CommandId.CLOSE_WINDOW)
                : List.of(CommandId.CLOSE_WINDOW, CommandId.QUIT));
    Menu edit =
        menus.menu(
            "menu.edit",
            List.of(CommandId.UNDO, CommandId.REDO),
            List.of(CommandId.SEARCH, CommandId.SAVE_SEARCH, CommandId.PALETTE),
            List.of(
                CommandId.SEARCH_ALL,
                CommandId.SEARCH_AGENDA,
                CommandId.SEARCH_TASKS,
                CommandId.SEARCH_NOTES,
                CommandId.SEARCH_LINKS,
                CommandId.SEARCH_JOURNAL,
                CommandId.SEARCH_PAST),
            TagActions.ALL,
            List.of(CommandId.RENAME_KEYWORD));
    edit.getItems().addAll(2, menus.textItems(scene));
    return new MenuBar(
        file,
        edit,
        menus.menu(
            "menu.entry",
            List.of(CommandId.MARK_DONE, CommandId.MARK_DONE_STOP_REPEATING),
            List.of(
                CommandId.SCHEDULE,
                CommandId.DEADLINE,
                CommandId.REMOVE_SCHEDULED,
                CommandId.REMOVE_DEADLINE,
                CommandId.MOVE_OVERDUE_TO_TODAY,
                CommandId.CARRY_OVER_OPEN_TASKS),
            List.of(
                CommandId.SET_STATE,
                CommandId.SET_PRIORITY,
                CommandId.TAGS,
                CommandId.SET_PROPERTY,
                CommandId.TOGGLE_ORDERED),
            List.of(
                CommandId.ADD_NOTE,
                CommandId.CAPTURE_HERE,
                CommandId.OPEN_IN_EDITOR,
                CommandId.LINK_TO_NOTE,
                CommandId.LINK_TO_DAY_NOTE,
                CommandId.EDIT_DAY_PROPERTIES),
            List.of(CommandId.CLOCK_IN, CommandId.CLOCK_OUT, CommandId.CLOCK_CANCEL),
            StructureActions.FILING,
            StructureActions.PLACE,
            List.of(CommandId.RESTORE_ENTRY),
            StructureActions.REMOVAL,
            List.of(CommandId.SHOW_ENTRY_HISTORY)),
        menus.menu(
            "menu.format",
            List.of(
                CommandId.TOGGLE_ITEM,
                CommandId.MAKE_CHECKBOX,
                CommandId.TOGGLE_CHECKBOX,
                CommandId.TOGGLE_HEADING,
                CommandId.MAKE_TASK,
                CommandId.CYCLE_STATE),
            List.of(
                CommandId.INSERT_TIMESTAMP,
                CommandId.INSERT_TIME,
                CommandId.INSERT_DRAWER,
                CommandId.INSERT_PROPERTIES),
            List.of(CommandId.INSERT_LINK, CommandId.FOLLOW_LINK, CommandId.TOGGLE_IMAGES),
            List.of(
                CommandId.INSERT_ROW,
                CommandId.DELETE_ROW,
                CommandId.INSERT_COLUMN,
                CommandId.DELETE_COLUMN,
                CommandId.INSERT_RULE)),
        menus.menu(
            "menu.view",
            Tab.COMMANDS,
            List.of(
                CommandId.SHOW_DAY,
                CommandId.SHOW_THREE_DAYS,
                CommandId.SHOW_WEEK,
                CommandId.SHOW_MONTH,
                CommandId.SHOW_YEAR,
                CommandId.SHOW_LIST,
                CommandId.SHOW_DAY_NOTE,
                CommandId.SHOW_LAST_LIST,
                CommandId.GO_TO_NAME,
                CommandId.GO_TO_VIEW),
            List.of(
                CommandId.TOGGLE_CLOSED_ENTRIES,
                CommandId.TOGGLE_ENTRIES_COLUMN,
                CommandId.TOGGLE_SYSTEM_EVENTS,
                CommandId.CALENDARS,
                CommandId.REFRESH_CALENDARS,
                CommandId.SHOW_SYSTEM_REMINDERS,
                CommandId.CHECK_CALENDARS,
                CommandId.TOGGLE_JOURNAL_HOURS),
            List.of(CommandId.ZOOM_IN, CommandId.ZOOM_OUT, CommandId.RESET_ZOOM),
            List.of(CommandId.SHOW_REMINDERS),
            List.of(
                CommandId.SHOW_JOURNAL_DAY,
                CommandId.SHOW_JOURNAL_WEEK,
                CommandId.SHOW_JOURNAL_MONTH,
                CommandId.SHOW_JOURNAL_YEAR,
                CommandId.SHOW_JOURNAL_ALL),
            List.of(
                CommandId.GO_TODAY,
                CommandId.GO_TO_DATE,
                CommandId.SHOW_SMALL_MONTH,
                CommandId.GO_BACK,
                CommandId.GO_FORWARD,
                CommandId.PLACE_BACK,
                CommandId.PLACE_FORWARD),
            List.of(
                CommandId.OPEN_DAILY_NOTE,
                CommandId.ADD_TO_DAILY_NOTE,
                CommandId.OPEN_WEEKLY_NOTE,
                CommandId.OPEN_MONTHLY_NOTE,
                CommandId.OPEN_YEARLY_NOTE),
            List.of(CommandId.BODY_PREVIEW, CommandId.FOLD_ALL, CommandId.UNFOLD_ALL),
            List.of(CommandId.SHOW_LINK_MAP),
            List.of(
                CommandId.FILTER_OUTLINE,
                CommandId.FILTER_BY_KEYWORD,
                CommandId.FILTER_BY_TAG,
                CommandId.FILTER_BY_TEXT),
            List.of(CommandId.SHOW_DIAGNOSTICS, CommandId.SHOW_LAST_CHANGE, CommandId.SHOW_BACKUPS),
            List.of(
                CommandId.SHOW_HISTORY,
                CommandId.GO_TO_NAMED_VERSION,
                CommandId.SHOW_CHANGES,
                CommandId.SHOW_CHANGES_SINCE,
                CommandId.NEXT_CHANGE,
                CommandId.PREVIOUS_CHANGE,
                CommandId.TOGGLE_TEXT_AGE),
            List.of(CommandId.RESTORE_VERSION, CommandId.TAKE_BACK_PASSAGE),
            List.of(CommandId.PIN, CommandId.UNPIN, CommandId.MOVE_PIN_UP, CommandId.MOVE_PIN_DOWN),
            TagFilterActions.ALL,
            Stream.concat(
                    LayoutActions.ALL.stream(),
                    Stream.of(CommandId.TOGGLE_SIDEBAR, CommandId.TOGGLE_INSPECTOR))
                .toList()),
        menus.menu("menu.window", List.of(CommandId.MINIMIZE, CommandId.FULL_SCREEN)),
        menus.menu("menu.help", List.of(CommandId.COPY_DIAGNOSTICS), List.of(CommandId.ABOUT)));
  }

  /**
   * Has a menu bar in the window show the names whole: where they have no room as they are, they
   * are nearer to one another, and then smaller. Nothing is changed where they have it.
   *
   * @param width what the bar may take
   */
  static void fit(MenuBar bar, double width) {
    bar.pseudoClassStateChanged(CLOSE, false);
    bar.pseudoClassStateChanged(SMALL, false);
    for (PseudoClass next : List.of(CLOSE, SMALL)) {
      // The width is that of the style, which is else applied later.
      bar.applyCss();
      if (bar.prefWidth(-1) <= width) {
        return;
      }
      bar.pseudoClassStateChanged(next, true);
    }
  }

  @SafeVarargs
  private Menu menu(String key, List<CommandId>... sections) {
    Menu menu = new Menu(messages.text(key));
    List<List<CommandId>> all = new ArrayList<>();
    for (List<CommandId> section : sections) {
      all.add(section);
    }
    fill(menu, all);
    // An item that is only hidden could still be seen in the menu bar of the system.
    all.stream()
        .flatMap(List::stream)
        .filter(CommandId::isOptional)
        .forEach(id -> commands.get(id).present().addListener((_, _, _) -> fill(menu, all)));
    return menu;
  }

  private void fill(Menu menu, List<List<CommandId>> sections) {
    List<MenuItem> items = new ArrayList<>();
    for (List<CommandId> section : sections) {
      List<CommandId> present =
          section.stream().filter(id -> commands.get(id).present().get()).toList();
      if (!items.isEmpty() && !present.isEmpty()) {
        items.add(new SeparatorMenuItem());
      }
      for (CommandId id : present) {
        if (!LayoutActions.ALL.contains(id)) {
          items.add(item(id));
        } else if (id == LayoutActions.ALL.getFirst()) {
          items.add(layouts());
        }
      }
    }
    menu.getItems().setAll(items);
  }

  /** One of them is chosen: they are together, under a name that theirs need not repeat. */
  private Menu layouts() {
    Menu menu = new Menu(messages.text("menu.layout"));
    for (CommandId id : LayoutActions.ALL) {
      MenuItem item = item(id);
      item.textProperty().unbind();
      item.setText(messages.text("menu.layout." + id.action()));
      menu.getItems().add(item);
    }
    return menu;
  }

  private MenuItem item(CommandId id) {
    Command command = commands.get(id);
    MenuItem item = id.isSwitch() ? switchItem(command) : new MenuItem();
    item.textProperty().bind(command.titleProperty());
    command.shortcut().ifPresent(item::setAccelerator);
    item.disableProperty().bind(command.disabled());
    item.setOnAction(event -> command.run());
    return item;
  }

  /** A click changes the mark by itself; what the command has done decides. */
  private static MenuItem switchItem(Command command) {
    CheckMenuItem item = new CheckMenuItem();
    command.checked().subscribe(item::setSelected);
    item.selectedProperty().addListener((_, _, _) -> item.setSelected(command.checked().get()));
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
        .bind(scene.focusOwnerProperty().map(node -> !TextAction.apply(node)).orElse(true));
    item.setOnAction(event -> action.run(scene.getFocusOwner()));
    return item;
  }
}
